import base64
import hashlib
import re
from dataclasses import dataclass, asdict, replace
from enum import Enum
from functools import cached_property
from typing import List, Optional, Iterable, Tuple, Any

from opensearchpy import OpenSearch, RequestError

from cm.core import optional, CmLogger, is_empty, reciprocal_rank_fusion
from cm.embeddings import Embedding
from cm.models import User, Permissions, Scope, PublicScope, UserScope, WorkspaceScope, Role, Snippet, FolderScope


@dataclass(frozen=True)
class EmbEntity:
    snippet: str
    embedding: list[float]
    resource_uri: str
    graphs: list[str]
    owners: list[str]
    viewers: list[str]
    workspaces: list[str]
    folders: list[str]
    private: bool
    tags: list[str]
    stags: list[str]
    statuses: list[str]
    created_at: int  # Unix epoch milliseconds required by the OpenSearch epoch_millis mapping.
    last_modified: int  # Unix epoch milliseconds required by the OpenSearch epoch_millis mapping.

    @cached_property
    def id(self) -> str:
        return hashlib.sha256(f"{self.resource_uri}/{self.snippet}".encode()).hexdigest()

    @cached_property
    def snippet_obj(self) -> Snippet:
        return Snippet(text=self.snippet)


@dataclass(frozen=True)
class SearchedEmbEntity:
    embedding: List[float]
    resource_uri: str
    similarity: float
    rrf_score: float
    snippet: str


@dataclass(frozen=True)
class SearchedLabel:
    uri: str
    label: str
    score: float
    relevance: int


@dataclass(frozen=True)
class StatusFilter:
    group: str
    value: str
    include: bool


class TimestampFilterComparisonType(Enum):
    GT = 1
    LT = 2


@dataclass(frozen=True)
class TimestampFilter:
    timestamp: int  # Unix epoch milliseconds required by the OpenSearch epoch_millis mapping.
    comparison_type: TimestampFilterComparisonType


@dataclass(frozen=True)
class SearchFilter:
    user: User
    permissions: Permissions
    scopes: frozenset[Scope]
    tags: frozenset[str] = frozenset()
    stags: frozenset[str] = frozenset()
    statuses: frozenset[StatusFilter] = frozenset()
    last_modified: frozenset[TimestampFilter] = frozenset()
    not_resource_uris: frozenset[str] = frozenset()

    def workspaces(self) -> List[str]:
        return [
            scope.workspace_id
            for scope in self.scopes
            if isinstance(scope, WorkspaceScope)
               and (ws_id := scope.workspace_id)
               and (ws_perm := self.permissions.workspaces.get(ws_id))
               and ws_perm.role.value >= Role.ADMIN.value
        ]

    def folders(self) -> List[str]:
        _folders: set[str] = set()
        for scope in self.scopes:
            if isinstance(scope, WorkspaceScope) \
                    and (ws_id := scope.workspace_id) \
                    and (ws_folders := optional(lambda: self.permissions.workspaces.get(ws_id).folders.keys())) \
                    and ws_folders:
                for folder in ws_folders:
                    _folders.add(folder)
        return list(_folders)

    def folders_with_workspace(self) -> list[FolderScope]:
        _folders: list[FolderScope] = []
        for scope in self.scopes:
            if isinstance(scope, FolderScope):
                workspace = self.permissions.workspaces.get(scope.workspace_id)
                if workspace:
                    if workspace.role.value >= Role.ADMIN.value or scope.folder_id in workspace.folders:
                        _folders.append(scope)
        return _folders


@dataclass(frozen=True)
class Label:
    label: str
    stag: str


class OpenSearchWriteError(Exception):
    """A write request returned HTTP 200 but OpenSearch rejected some of its documents."""


def _raise_on_write_failures(operation: str, response: dict) -> None:
    """Raise if a `_bulk` or `*_by_query` response reports rejected documents.

    OpenSearch answers these requests with HTTP 200 even when every document
    fails (for example on a read-only index after the disk flood-stage
    watermark), so the client library does not raise on its own.
    """
    if response.get("errors"):
        failures = [
            item_result.get("error")
            for item in response.get("items", [])
            for item_result in item.values()
            if item_result.get("error")
        ]
    else:
        failures = response.get("failures") or []
    if not failures:
        return
    message = f"OpenSearch {operation}: {len(failures)} document(s) rejected, first: {failures[0]}"
    CmLogger("CmOpenSearch").error("[OpenSearch write failure]", f"[{message}]")
    raise OpenSearchWriteError(message)


class CmOpenSearch:
    client: OpenSearch

    def __init__(self, client: OpenSearch):
        self.client = client

    @classmethod
    def from_hostname(cls, host: str, connection_pool_maxsize: int):
        os = OpenSearch(
            hosts=[{'host': host, 'port': 9200}],
            http_compress=True,  # enables gzip compression for request bodies
            use_ssl=False,
            verify_certs=False,
            ssl_assert_hostname=False,
            ssl_show_warn=False,
            pool_maxsize=connection_pool_maxsize
        )
        return cls(os)

    def close(self):
        self.client.close()

    def get_embeddings_by_snippets(self, snippets: Iterable[Snippet]) -> Iterable[Tuple[Snippet, Embedding]]:
        if not snippets:
            return []

        snippet_hashes = {s.hash: s for s in snippets}

        query = {
            "query": {
                "terms": {
                    "snippet_hash": list(snippet_hashes.keys())
                }
            },
            "collapse": {
                "field": "snippet_hash"
            },
            "_source": ["embedding", "snippet_hash"],
            "size": len(snippet_hashes)
        }

        try:
            response = self.client.search(
                index="resource_embeddings",
                body=query
            )
        except RequestError as e:
            CmLogger("CmOpenSearch").error("[OpenSearch request error]", f"[{e.status_code}]", f"[{e.error}]",
                                           f"[{e.info}]", f"[{query}]")
            raise e
        except Exception as e:
            CmLogger("CmOpenSearch").error("[Response parsing error]", f"[{e.__class__.__name__}: {e}]", f"[{query}]")
            raise e

        result: List[Tuple[Snippet, Embedding]] = []
        for hit in response['hits']['hits']:
            snippet_hash: str = hit['_source']['snippet_hash']
            emb: list[float] = hit['_source']['embedding']
            result.append((snippet_hashes[snippet_hash], Embedding.from_list(emb)))

        return result

    def search_entities_by_embedding(self, embeddings: List[Embedding], limit: int, not_graphs: Iterable[str],
                                     similarity_threshold: float, search_filter: SearchFilter, collapsing: bool,
                                     include_snippet: bool = False, single_req_limit: int = 0) -> \
            List[SearchedEmbEntity]:
        if not embeddings:
            return []

        filter_arr = []
        workspaces = search_filter.workspaces()
        folders = search_filter.folders()
        if PublicScope() in search_filter.scopes: filter_arr.append({"term": {"private": False}})
        if UserScope() in search_filter.scopes:
            filter_arr.append({"term": {"owners": search_filter.user.id}})
            filter_arr.append({"term": {"viewers": search_filter.user.email}})
        if workspaces: filter_arr.append({"terms": {"workspaces": workspaces}})
        if folders: filter_arr.append({"terms": {"folders": folders}})
        for folder in search_filter.folders_with_workspace():
            filter_arr.append({"bool": {"filter": [
                {"term": {"workspaces": folder.workspace_id}},
                {"term": {"folders": folder.folder_id}}
            ]}})

        if not filter_arr:
            return []

        included_statuses = [f"{s.group}:{s.value}" for s in search_filter.statuses if s.include]
        excluded_statuses = [f"{s.group}:{s.value}" for s in search_filter.statuses if not s.include]
        if single_req_limit <= 0:
            single_req_limit = limit

        last_modified_queries = []
        for lm in search_filter.last_modified:
            if lm.comparison_type == TimestampFilterComparisonType.GT:
                last_modified_queries.append({"range": {"last_modified": {"gt": lm.timestamp}}})
            elif lm.comparison_type == TimestampFilterComparisonType.LT:
                last_modified_queries.append({"range": {"last_modified": {"lt": lm.timestamp}}})

        bool_filter = {
            "should": filter_arr,
            "filter": [
                *([{"terms": {"stags": list(search_filter.stags)}}] if search_filter.stags else []),
                *([{"terms": {"tags": list(search_filter.tags)}}] if search_filter.tags else []),
                *([{"terms": {"statuses": included_statuses}}] if included_statuses else []),
            ],
            "minimum_should_match": 1
        }

        must_conditions = [*last_modified_queries]
        must_not_conditions = []
        if not_graphs:
            must_not_conditions.append({"terms": {"graphs": list(not_graphs)}})
        if excluded_statuses:
            must_not_conditions.append({"terms": {"statuses": excluded_statuses}})
        if search_filter.not_resource_uris:
            must_not_conditions.append({"terms": {"resource_uri": list(search_filter.not_resource_uris)}})

        if must_not_conditions:
            bool_filter["must_not"] = must_not_conditions
        if must_conditions:
            bool_filter["must"] = must_conditions

        source_fields = ["resource_uri", "embedding"]
        if include_snippet:
            source_fields.append("snippet")

        results_per_query: List[List[SearchedEmbEntity]] = []
        uri_to_entity_map: dict[str, SearchedEmbEntity] = {}

        batch_size = 20
        for i in range(0, len(embeddings), batch_size):
            batch_embeddings = embeddings[i:i + batch_size]
            msearch_body = []
            for embedding in batch_embeddings:
                query: dict[str, Any] = {
                    "size": single_req_limit,
                    "_source": source_fields,
                    "query": {
                        "knn": {
                            "embedding": {
                                "vector": embedding.to_list(),
                                "k": single_req_limit,
                                "filter": {
                                    "bool": bool_filter
                                }
                            }
                        }
                    }
                }

                if collapsing:
                    query["collapse"] = {
                        "field": "resource_uri"
                    }

                if similarity_threshold > 0:
                    query[
                        "min_score"] = similarity_threshold + 1  # I need +1 because opensearch increases score +1 for inner product

                msearch_body.append({"index": "resource_embeddings"})
                msearch_body.append(query)

            try:
                # print(msearch_body)
                response = self.client.msearch(body=msearch_body)
            except RequestError as e:
                CmLogger("CmOpenSearch").error("[OpenSearch request error]", f"[{e.status_code}]", f"[{e.error}]",
                                               f"[{e.info}]", f"[{msearch_body}]")
                raise e
            except Exception as e:
                CmLogger("CmOpenSearch").error("[Response parsing error]", f"[{e.__class__.__name__}: {e}]",
                                               f"[{msearch_body}]")
                raise e

            responses = response.get('responses', [])
            for response_item in responses:
                current_query_results = []
                if 'hits' in response_item and 'hits' in response_item['hits']:
                    for hit in response_item['hits']['hits']:
                        entity = SearchedEmbEntity(
                            resource_uri=hit['_source']['resource_uri'],
                            embedding=hit['_source']['embedding'],
                            similarity=hit['_score'] - 1,
                            # I need -1 because opensearch increases score +1 for inner product
                            rrf_score=0.0,
                            snippet=base64.b64decode(
                                hit['_source']['snippet']).decode() if include_snippet and 'snippet' in
                                                                       hit['_source'] else ""
                        )
                        current_query_results.append(entity)

                        if entity.resource_uri in uri_to_entity_map:
                            if entity.similarity > uri_to_entity_map[entity.resource_uri].similarity:
                                uri_to_entity_map[entity.resource_uri] = entity
                        else:
                            uri_to_entity_map[entity.resource_uri] = entity
                results_per_query.append(current_query_results)

        rrf_input = [[e.resource_uri for e in res] for res in results_per_query]
        rrf_output = reciprocal_rank_fusion(rrf_input)

        final_results = []
        for uri, score in rrf_output:
            if len(final_results) >= limit:
                break
            if uri in uri_to_entity_map:
                entity = uri_to_entity_map[uri]
                final_results.append(replace(entity, rrf_score=score))

        return final_results

    def delete_embedding_entities_by_uris(self, uris: Iterable[str]):
        if not uris:
            return

        query = {
            "query": {
                "terms": {
                    "resource_uri": list(uris)
                }
            }
        }

        try:
            response = self.client.delete_by_query(
                index="resource_embeddings",
                body=query,
                wait_for_completion=True,
                conflicts="proceed"
            )
        except RequestError as e:
            CmLogger("CmOpenSearch").error("[OpenSearch request error]", f"[{e.status_code}]", f"[{e.error}]",
                                           f"[{e.info}]", f"[{query}]")
            raise e
        _raise_on_write_failures("delete_by_query on resource_embeddings", response)

    def delete_folder_from_embedding_entities(self, folder: str, workspace: str):
        query = {
            "query": {
                "bool": {
                    "filter": [
                        {"term": {"folders": folder}},
                        {"term": {"workspaces": workspace}}
                    ]
                }
            },
            "script": {
                "source": "ctx._source.folders.removeAll(params.folders)",
                "lang": "painless",
                "params": {
                    "folders": [folder]
                }
            }
        }

        try:
            response = self.client.update_by_query(
                index="resource_embeddings",
                body=query,
                wait_for_completion=True,
                conflicts="proceed"
            )
        except RequestError as e:
            CmLogger("CmOpenSearch").error("[OpenSearch request error]", f"[{e.status_code}]", f"[{e.error}]",
                                           f"[{e.info}]", f"[{query}]")
            raise e
        _raise_on_write_failures("update_by_query removing a folder", response)

    def delete_workspace_from_embedding_entities(self, workspace: str):
        if not workspace:
            return

        query = {
            "query": {
                "term": {
                    "workspaces": workspace
                }
            },
            "script": {
                "source": "ctx._source.workspaces.removeAll(params.workspaces)",
                "lang": "painless",
                "params": {
                    "workspaces": [workspace]
                }
            }
        }

        try:
            response = self.client.update_by_query(
                index="resource_embeddings",
                body=query,
                wait_for_completion=True,
                conflicts="proceed"
            )
        except RequestError as e:
            CmLogger("CmOpenSearch").error("[OpenSearch request error]", f"[{e.status_code}]", f"[{e.error}]",
                                           f"[{e.info}]", f"[{query}]")
            raise e
        _raise_on_write_failures("update_by_query removing a workspace", response)

    def put_embedding_entities(self, emb_entities: Iterable[EmbEntity]) -> None:
        if not emb_entities:
            return
        bulk_body = []
        for emb_entity in emb_entities:
            bulk_body.append({
                'index': {
                    '_index': 'resource_embeddings',
                    '_id': emb_entity.id
                }
            })
            dict_emb_entity = asdict(emb_entity)
            dict_emb_entity["snippet"] = base64.b64encode(emb_entity.snippet.encode()).decode()
            dict_emb_entity["snippet_hash"] = emb_entity.snippet_obj.hash
            bulk_body.append(dict_emb_entity)

        try:
            response = self.client.bulk(body=bulk_body)
        except RequestError as e:
            CmLogger("CmOpenSearch").error("[OpenSearch request error]", f"[{e.status_code}]", f"[{e.error}]",
                                           f"[{e.info}]", f"[{bulk_body}]")
            raise e
        _raise_on_write_failures("bulk index into resource_embeddings", response)

    # def delete_embedding_entities_by_graph(self, graph_id: str = None, resource_uris: Optional[List[str]] = None) -> None:
    #     if not graph_id and not resource_uris:
    #         return
    #
    #     must_clauses = []
    #     if graph_id:
    #         must_clauses.append({"term": {"graph_id": graph_id}})
    #     if resource_uris:
    #         must_clauses.append({"terms": {"resource_uri": resource_uris}})
    #
    #     query = {
    #         "query": {
    #             "bool": {
    #                 "must": must_clauses
    #             }
    #         }
    #     }
    #
    #     try:
    #         self.client.delete_by_query(
    #             index="resource_embeddings",
    #             body=query,
    #             wait_for_completion=True,  # important for performance
    #             conflicts="proceed"
    #         )
    #     except RequestError as e:
    #         CmLogger("CmOpenSearch").error("[OpenSearch request error]", f"[{e.status_code}]", f"[{e.error}]",
    #                                        f"[{e.info}]", f"[{query}]")
    #         raise e

    @staticmethod
    def _parse_label_main(label_main: Any) -> Optional[str]:
        label_to_parse = None
        if isinstance(label_main, list):
            if not label_main:
                return None
            label_to_parse = label_main[0]
        elif isinstance(label_main, str):
            label_to_parse = label_main
        else:
            return None

        if not isinstance(label_to_parse, str):
            return None

        match = re.match(r'\"(.*)\"(?:@(.+))?', label_to_parse)
        if match:
            return match.group(1)

        return None

    def search_by_uris(self, uris: Iterable[str]) -> dict[str, SearchedLabel]:
        if not uris:
            return {}

        query = {
            "query": {
                "terms": {
                    "uri": list(uris)
                }
            },
            "_source": ["uri", "labelMain", "relevance"],
            "size": len(list(uris))
        }

        try:
            response = self.client.search(
                index="labels",
                body=query
            )
        except RequestError as e:
            CmLogger("CmOpenSearch").error("[OpenSearch request error]", f"[{e.status_code}]", f"[{e.error}]",
                                           f"[{e.info}]", f"[{query}]")
            raise e
        except Exception as e:
            CmLogger("CmOpenSearch").error("[Response parsing error]", f"[{e.__class__.__name__}: {e}]", f"[{query}]")
            raise e

        result: dict[str, SearchedLabel] = {}
        for hit in response['hits']['hits']:
            source = hit['_source']
            uri = source.get('uri')
            parsed_label = self._parse_label_main(source.get('labelMain'))
            if uri and parsed_label is not None:
                result[uri] = SearchedLabel(
                    uri=uri,
                    label=parsed_label,
                    score=hit['_score'],
                    relevance=source.get('relevance')
                )
        return result

    def search_by_labels(self, labels_to_search: Iterable[Label], search_filter: SearchFilter, limit: int,
                         fuzzy: bool = True) -> Iterable[Iterable[SearchedLabel]]:
        """
        Performs a multi-search query on OpenSearch for a list of labels.
        For each input label, it searches the 'labelWords' field with fuzziness.
        The search is performed against the 'labels' index.

        Args:
            labels_to_search: A list of label strings to search for.
            fuzzy: A boolean indicating whether to use fuzzy matching. Defaults to True.

        Returns:
            A list of lists of SearchedLabel objects. The outer list corresponds
            to the input labels_to_search, and each inner list contains up to 5
            SearchedLabel objects for the respective input label, sorted by score.
            The order of inner lists matches the order of input labels.
            :param limit:
            :param search_filter:
            :param fuzzy:
            :param labels_to_search:
        """
        (_is_empty, labels_to_search) = is_empty(labels_to_search)
        if _is_empty:
            return []
        msearch_body = []
        for label_item in labels_to_search:
            msearch_body.append({"index": "labels"})
            filter_arr = []
            workspaces = search_filter.workspaces()
            folders = search_filter.folders()
            if PublicScope() in search_filter.scopes: filter_arr.append({"term": {"private": False}})
            if UserScope() in search_filter.scopes:
                filter_arr.append({"term": {"owners": search_filter.user.id}})
                filter_arr.append({"term": {"viewers": search_filter.user.email}})
            if workspaces: filter_arr.append({"terms": {"workspaces": workspaces}})
            if folders: filter_arr.append({"terms": {"folders": folders}})
            for folder in search_filter.folders_with_workspace():
                filter_arr.append({"bool": {"filter": [
                    {"term": {"workspaces": folder.workspace_id}},
                    {"term": {"folders": folder.folder_id}}
                ]}})

            if not filter_arr:
                return []

            msearch_body.append({
                "size": limit,
                "_source": ["labelMain", "uri", "relevance"],
                "query": {
                    "bool": {
                        "must": {
                            "match": {
                                "labelExact": {
                                    "query": label_item.label,
                                    **({"fuzziness": "AUTO"} if fuzzy else {}),
                                    "operator": "AND"
                                }
                            }
                        },
                        "filter": {
                            "bool": {
                                "should": filter_arr,
                                "filter": [
                                    {"terms": {"stags": [label_item.stag]}},
                                    *([{"terms": {"tags": list(search_filter.tags)}}] if search_filter.tags else [])
                                ],
                                "minimum_should_match": 1
                            }
                        }
                    }

                }
            })

        results_per_label: List[List[SearchedLabel]] = []

        responses = []
        try:
            response = self.client.msearch(body=msearch_body)
            responses = response.get('responses', [])
            for response_item in responses:
                current_label_results: List[SearchedLabel] = []
                if 'hits' in response_item and 'hits' in response_item['hits']:
                    for hit in response_item['hits']['hits']:
                        uri = hit['_source'].get('uri')
                        relevance = int(hit['_source'].get('relevance'))
                        parsed_label = self._parse_label_main(hit['_source'].get('labelMain'))
                        if parsed_label is not None and uri is not None:
                            current_label_results.append(
                                SearchedLabel(
                                    uri=uri,
                                    label=parsed_label,
                                    score=hit['_score'],
                                    relevance=relevance
                                )
                            )
                results_per_label.append(current_label_results)
        except RequestError as e:
            CmLogger("CmOpenSearch").error("[OpenSearch request error]", f"[{e.status_code}]", f"[{e.error}]",
                                           f"[{e.info}]", f"[{msearch_body}]")
            raise e
        except Exception as e:
            CmLogger("CmOpenSearch").error("[Response parsing error]", f"[{e.__class__.__name__}: {e}]",
                                           f"[{responses}]", f"[{msearch_body}]")
            raise e
        return results_per_label
