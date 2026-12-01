import heapq
import itertools
import math
import unicodedata
from dataclasses import dataclass, replace
from typing import Tuple, Dict, List, Set, Optional, Iterator, Iterable, TYPE_CHECKING

from cm.cm_data import CmDataService
from cm.core import get_list_item, opt_to_it, View
from cm.embeddings import BagOfEmbeddings, EmbeddingModel, Embedding, EmbeddingsPumper
from cm.models import KgEntity, KgId, KgIdUri, Kg, KgRelationType, KgEntityNeighbour, KgMappedResource, \
    KgMappedResourceScore
from cm.opensearch import CmOpenSearch, SearchFilter, Label

if TYPE_CHECKING:
    import numpy as np


class NeighboursIndex:
    _kg_entity_neighbours: Iterable[KgEntityNeighbour]
    _indices: Dict[KgRelationType, "np.ndarray"]

    def __init__(self, kg_entity_neighbours: Iterable[KgEntityNeighbour]):
        self._kg_entity_neighbours = kg_entity_neighbours
        self._indices = {}

    @property
    def kg_entity_neighbours(self) -> Iterable[KgEntityNeighbour]:
        return self._kg_entity_neighbours

    def snippets(self) -> Iterator[str]:
        for neighbour in self._kg_entity_neighbours:
            for label in neighbour.entity.name:
                yield label

    def fit_embeddings(self, bag_of_embeddings: BagOfEmbeddings):
        import numpy as np
        temp_indices: Dict[KgRelationType, List[np.ndarray]] = {}
        for neighbour in self._kg_entity_neighbours:
            embeddings_list = temp_indices.setdefault(neighbour.relation_type, [])
            for label in neighbour.entity.name:
                emb = bag_of_embeddings.get(label)
                if emb:
                    embeddings_list.append(emb.value)

        for relation_type, embeddings_list in temp_indices.items():
            if embeddings_list:
                embeddings_array = np.array(embeddings_list)
                self._indices[relation_type] = embeddings_array

    def find_best(self, emb: Embedding, distance: KgRelationType) -> float:
        import numpy as np
        max_score = 0.0
        for relation_type, embeddings_array in self._indices.items():
            # Calculate cosine similarities with all embeddings in the partition
            sims = np.dot(embeddings_array, emb.value)
            max_sim = float(np.max(sims))
            # The penalty is based on the difference in relation distance
            penalty = abs(distance.value - relation_type.value) * CONTEXT_DISTANCE_PENALTY
            score = max_sim - penalty
            if score > max_score:
                max_score = score

        return max_score


class GraphIndex:
    _graph_id: Optional[str]
    _entities: dict[KgId, KgEntity]
    _index: dict[KgId, set[KgId]]

    def __init__(self, kg: Kg, graph_id: Optional[str] = None):
        self._graph_id = graph_id
        self._entities = {entity.id: entity for entity in kg.entities}
        self._index = {}
        for relation in kg.relations:
            source_set = self._index.setdefault(relation.source.id, set())
            source_set.add(relation.target.id)
            target_set = self._index.setdefault(relation.target.id, set())
            target_set.add(relation.source.id)

    @property
    def graph_id(self) -> Optional[str]:
        return self._graph_id

    def resource(self, kg_id: KgId) -> Optional[KgEntity]:
        return self._entities.get(kg_id)

    def snippets(self) -> Iterator[str]:
        for entity in self.resources():
            for label in entity.name:
                yield label
            for note in entity.desc_texts():
                yield note

    def resources(self, ids: Optional[Iterable[KgId]] = None) -> Iterator[KgEntity]:
        is_empty = True
        if ids is not None:
            for _id in ids:
                is_empty = False
                entity = self.resource(_id)
                if entity:
                    yield entity
        if is_empty:
            for entity in self._entities.values():
                yield entity

    # def direct_resources(self, source: KgId) -> Iterator[KgEntity]:
    #     for entity_id in self._index.get(source, []):
    #         if entity_id != source:
    #             entity = self._entities.get(entity_id)
    #             if entity:
    #                 yield entity
    #
    # def two_hops_resources(self, source: KgId) -> Iterator[KgEntity]:
    #     used: Set[KgId] = {source}
    #     for one_hop_entity_id in self._index.get(source, []):
    #         used.add(one_hop_entity_id)
    #         for two_hop_entity_id in self._index.get(one_hop_entity_id, []):
    #             if two_hop_entity_id not in used:
    #                 used.add(two_hop_entity_id)
    #                 entity = self._entities.get(two_hop_entity_id)
    #                 if entity:
    #                     yield entity

    def neighbours(self, source: KgId) -> Iterator[KgEntityNeighbour]:
        main_entity = self.resource(source)
        if main_entity:
            direct_entity_ids: set[KgId] = self._index.get(source, set())
            used_two_hop_entities: Set[KgId] = set()
            for one_hop_entity_id in direct_entity_ids:
                if one_hop_entity_id != source:
                    one_hop_entity = self.resource(one_hop_entity_id)
                    if one_hop_entity:
                        yield KgEntityNeighbour(one_hop_entity, KgRelationType.DIRECT)
                for two_hop_entity_id in self._index.get(one_hop_entity_id, set()):
                    if two_hop_entity_id not in used_two_hop_entities and two_hop_entity_id not in direct_entity_ids and two_hop_entity_id != source:
                        used_two_hop_entities.add(two_hop_entity_id)
                        two_hop_entity = self.resource(two_hop_entity_id)
                        if two_hop_entity:
                            yield KgEntityNeighbour(two_hop_entity, KgRelationType.TWO_HOPS)
            for weak_entity in self._entities.values():
                if weak_entity.id not in used_two_hop_entities and weak_entity.id not in direct_entity_ids and weak_entity.id != source:
                    yield KgEntityNeighbour(weak_entity, KgRelationType.WEAK)


LABEL_NOTE_SCORE_PENALTY = 0.03
CONTEXT_DISTANCE_PENALTY = 0.03
MAX_MAPPING_CANDIDATES_FOR_RESOURCE = 25
MAX_MAPPED_RESOURCE_GRAPH_SIZE = 25
MIN_LABEL_SIMILARITY_LOWER_BOUND = 0.7
MIN_LABEL_SIMILARITY_UPPER_BOUND = 0.9
MIN_LABEL_SIMILARITY_MIDDLE_BOUND = 0.8
MIN_CONTEXT_SIMILARITY = 0.7


@dataclass(frozen=True)
class ScoreFilterThresholds:
    min_label_similarity_lower_bound: float
    min_label_similarity_middle_bound: float
    min_label_similarity_upper_bound: float
    filter_disabled: bool

    @classmethod
    def disabled(cls):
        return ScoreFilterThresholds(0.0, 0.0, 0.0, True)


def embedding_candidates_floor(score_filter: Optional[ScoreFilterThresholds]) -> float:
    """
    Similarity floor for the embedding candidate search.

    An embedding candidate's label similarity is the similarity that search found, and the score filter
    rejects every candidate below its lower bound, so the floor follows that bound: a higher floor would
    discard candidates the filter accepts, a lower one would fetch candidates it can never accept.
    Without an enabled filter, or with a bound that is not positive (the search then drops its minimum
    score altogether), the default lower bound applies.
    """
    if score_filter is None or score_filter.filter_disabled \
            or score_filter.min_label_similarity_lower_bound <= 0.0:
        return MIN_LABEL_SIMILARITY_LOWER_BOUND
    return score_filter.min_label_similarity_lower_bound


def normalized_label(label: str) -> str:
    """
    Approximates the labels index normalizer (trim, lowercase, ASCII folding) that the text candidate
    search matches against. Characters it does not fold only make two equal labels look different.
    """
    decomposed = unicodedata.normalize("NFKD", label.strip().lower())
    return "".join(ch for ch in decomposed if not unicodedata.combining(ch))


@dataclass(frozen=True)
class KgMappedResourceNormalScore(KgMappedResourceScore):
    relevance: int
    score: float


class MappedResource:
    relevance: int
    uri: KgIdUri
    entity: Optional[KgEntity]
    neighbours_index: Optional[NeighboursIndex]
    _label_search_score: float
    _max_label_to_label_similarity: float
    _max_label_to_note_similarity: float
    _max_notes_similarity: float
    _context_score: float

    def __init__(self, uri: KgIdUri, label_search_score: float = 0.0, label_relevance: int = 0,
                 max_label_to_label_similarity: float = 0.0):
        self.uri = uri
        self.neighbours_index = None
        self._label_search_score = label_search_score
        self._max_label_to_label_similarity = max_label_to_label_similarity
        self._max_label_to_note_similarity = 0.0
        self._max_notes_similarity = 0.0
        self._context_score = 0.0
        self.relevance = label_relevance
        self.entity = None

    def snippets(self) -> Iterator[str]:
        for label in self.entity.name:
            yield label
        for note in self.entity.desc_texts():
            yield note
        for neighbour_snippet in self.neighbours_index.snippets():
            yield neighbour_snippet

    @property
    def label_similarity(self) -> float:
        return max(self._max_label_to_label_similarity,
            self._max_label_to_note_similarity - LABEL_NOTE_SCORE_PENALTY)

    def filter_by_score(self, score_filter: Optional[ScoreFilterThresholds]) -> bool:
        if not score_filter:
            score_filter = ScoreFilterThresholds(
                MIN_LABEL_SIMILARITY_LOWER_BOUND,
                MIN_LABEL_SIMILARITY_MIDDLE_BOUND,
                MIN_LABEL_SIMILARITY_UPPER_BOUND,
                False
            )
        if score_filter.filter_disabled:
            return True
        label_similarity = self.label_similarity
        is_mapped = False
        if self._label_search_score > 0.0:
            is_mapped = label_similarity >= score_filter.min_label_similarity_lower_bound
        if not is_mapped and label_similarity >= score_filter.min_label_similarity_upper_bound:
            is_mapped = True
        if not is_mapped and label_similarity >= score_filter.min_label_similarity_middle_bound:
            is_mapped = self._max_notes_similarity >= score_filter.min_label_similarity_lower_bound or self._context_score >= score_filter.min_label_similarity_middle_bound
        if not is_mapped and label_similarity >= score_filter.min_label_similarity_lower_bound:
            is_mapped = self._max_notes_similarity >= score_filter.min_label_similarity_middle_bound or self._context_score >= score_filter.min_label_similarity_upper_bound
        return is_mapped

    @property
    def score(self) -> float:
        weight = 10
        score = max(self._max_label_to_label_similarity,
                    self._max_label_to_note_similarity - LABEL_NOTE_SCORE_PENALTY) * 10
        if self._max_notes_similarity > 0.0:
            score += self._max_notes_similarity * 8
            weight += 8
        if self._context_score > 0.0:
            score += self._context_score * 5
            weight += 5
        return score / weight

    def fit_label_score(self, source: KgEntity, bag_of_embeddings: BagOfEmbeddings):
        for source_label in source.name:
            source_label_emb = bag_of_embeddings.get(source_label)
            for mapped_label in self.entity.name:
                mapped_label_emb = bag_of_embeddings.get(mapped_label)
                self._max_label_to_label_similarity = max(self._max_label_to_label_similarity,
                                                          source_label_emb.similarity(mapped_label_emb))
            for mapped_note in self.entity.desc_texts():
                mapped_note_emb = bag_of_embeddings.get(mapped_note)
                self._max_label_to_note_similarity = max(self._max_label_to_note_similarity,
                                                         source_label_emb.similarity(mapped_note_emb))

    def fit_notes_score(self, source: KgEntity, bag_of_embeddings: BagOfEmbeddings):
        for source_note in source.desc_texts():
            source_note_emb = bag_of_embeddings.get(source_note)
            for text in itertools.chain(self.entity.name, self.entity.desc_texts()):
                text_emb = bag_of_embeddings.get(text)
                self._max_notes_similarity = max(self._max_notes_similarity, source_note_emb.similarity(text_emb))

    @staticmethod
    def _distance_penalty(d1: KgRelationType, d2: KgRelationType) -> float:
        return abs(d1.value - d2.value) * CONTEXT_DISTANCE_PENALTY

    @staticmethod
    def _weight(d: KgRelationType) -> int:
        match d:
            case KgRelationType.DIRECT:
                return 5
            case KgRelationType.TWO_HOPS:
                return 3
            case KgRelationType.WEAK:
                return 1

    def fit_context_score(self, source_id: KgId, source_graph: GraphIndex, bag_of_embeddings: BagOfEmbeddings):
        # print("Context Score for", source_graph.resource(source_id).name, self.uri)
        counter = 0
        weighted_sims: List[Tuple[float, int]] = []
        for neighbour in source_graph.neighbours(source_id):
            counter += 1
            source_context_entity_emb = bag_of_embeddings.get(neighbour.entity.name[0])
            source_context_entity_max_sim = 0.0
            weight = self._weight(neighbour.relation_type)
            # print("FOR", source_context_entity.name)
            for text in itertools.chain(self.entity.name, self.entity.desc_texts()):
                text_emb = bag_of_embeddings.get(text)
                # print("text", text, text_emb.similarity(source_context_entity_emb), source_distance.value * CONTEXT_DISTANCE_PENALTY)
                source_context_entity_max_sim = max(source_context_entity_max_sim,
                                                    source_context_entity_emb.similarity(text_emb) - (
                                                            neighbour.relation_type.value * CONTEXT_DISTANCE_PENALTY))
            source_context_entity_max_sim = max(
                source_context_entity_max_sim,
                self.neighbours_index.find_best(source_context_entity_emb, neighbour.relation_type)
            )
            # weighted_sum_score += source_context_entity_max_sim * weight
            # print(source_context_entity.name, source_context_entity_max_sim, weight)
            # weights += weight
            weighted_sims.append((source_context_entity_max_sim, weight))
        if counter:
            top_n = heapq.nlargest(math.ceil(counter * 0.5), weighted_sims, key=lambda x: x[0])
            # print(top_n)
            weighted_sum_score = 0.0
            weights = 0
            for sim, weight in top_n:
                weighted_sum_score += sim * weight
                weights += weight
            self._context_score = weighted_sum_score / weights


class KgMapper(EmbeddingsPumper):
    _source_graph: GraphIndex
    _resources: List[KgEntity]
    _search_filter: SearchFilter
    _data_service: CmDataService
    _mappings: List[List[MappedResource]]

    def __init__(self, source_graph: GraphIndex, resources_to_map: Iterable[KgId], search_filter: SearchFilter,
                 os: CmOpenSearch, data_service: CmDataService, embedding_model: EmbeddingModel,
                 bag_of_embeddings: BagOfEmbeddings):
        super().__init__(bag_of_embeddings, os, embedding_model)
        self._source_graph = source_graph
        self._resources = list(source_graph.resources(resources_to_map))
        self._search_filter = search_filter
        self._data_service = data_service
        self._mappings = [[] for _ in self._resources]
        self._exact_label_hits = [False for _ in self._resources]

    def fit_embeddings_with_source(self):
        def source_snippets():
            for entity in self._source_graph.resources():
                for name in entity.name:
                    yield name
            for entity in self._resources:
                for note in entity.desc_texts():
                    yield note

        self.fit_embeddings_with_snippets(source_snippets())

    def fit_candidates_with_similar_labels(self):
        _similar_labels = self._os.search_by_labels(
            [Label(x.name[0], get_list_item(x.stags, 0, "")) for x in self._resources],
            self._search_filter,
            MAX_MAPPING_CANDIDATES_FOR_RESOURCE,
            True
        )
        for i, resource_similar_labels in enumerate(_similar_labels):
            hits = [x for x in resource_similar_labels if self._source_graph.resource(KgIdUri(x.uri)) is None]
            self._mappings[i] = [MappedResource(uri=KgIdUri(x.uri), label_search_score=x.score,
                                                label_relevance=x.relevance)
                                 for x in hits]
            source_label = normalized_label(self._resources[i].name[0])
            self._exact_label_hits[i] = any(normalized_label(x.label) == source_label for x in hits)

    def fit_candidates_with_similar_embeddings(self, similarity_threshold: float = MIN_LABEL_SIMILARITY_LOWER_BOUND):
        """
        Adds embedding search candidates for every resource whose text search found no existing concept
        with exactly its label. A fuzzy text match can be a different concept with a near-identical name
        ("Project X2" for "Project X"); such names score high on label similarity, so only an exact label
        match is trusted to make the semantic search unnecessary. Text search candidates are kept, and an
        embedding hit already among them is not added twice.
        """
        for i, resource_mappings in enumerate(self._mappings):
            if self._exact_label_hits[i]:
                continue
            _similar_embs = self._os.search_entities_by_embedding(
                embeddings=[self.bag_of_embeddings.get(self._resources[i].name[0])],
                limit=100,
                not_graphs=list(opt_to_it(self._source_graph.graph_id)),
                similarity_threshold=similarity_threshold,
                search_filter=replace(self._search_filter, stags=frozenset([self._resources[i].stags[0]])),
                collapsing=True
            )
            known_uris = {x.uri.uri for x in resource_mappings}
            self._mappings[i] = resource_mappings + [
                MappedResource(uri=KgIdUri(x.resource_uri), max_label_to_label_similarity=x.similarity)
                for x in _similar_embs[:MAX_MAPPING_CANDIDATES_FOR_RESOURCE]
                if self._source_graph.resource(KgIdUri(x.resource_uri)) is None and x.resource_uri not in known_uris]

    def fit_graph_for_candidates(self):
        candidate_resources: Set[str] = set()
        for resource_mappings in self._mappings:
            for resource_mapping in resource_mappings:
                candidate_resources.add(resource_mapping.uri.uri)
        entities = self._data_service.describe_resources(
            candidate_resources,
            self._search_filter.user,
            self._search_filter.scopes,
            self._search_filter.permissions
        )
        boosting_resources = [x.id.id for x in self._source_graph.resources() if isinstance(x.id, KgIdUri)]
        resource_graphs: Dict[str, Tuple[KgEntity, NeighboursIndex]] = {}
        for entity in entities:
            if entity.name:
                resource_graph = self._data_service.related_resources(
                    entity,
                    boosting_resources,
                    self._search_filter.user,
                    MAX_MAPPED_RESOURCE_GRAPH_SIZE,
                    self._search_filter.scopes,
                    self._search_filter.permissions
                )
                resource_graphs[entity.id.id] = (entity, NeighboursIndex(resource_graph))
        for i, resource_mappings in enumerate(self._mappings):
            new_resource_mappings = []
            for resource_mapping in resource_mappings:
                gi = resource_graphs.get(resource_mapping.uri.uri)
                if gi:
                    resource_mapping.entity = gi[0]
                    resource_mapping.neighbours_index = gi[1]
                    new_resource_mappings.append(resource_mapping)
            self._mappings[i] = new_resource_mappings

    def fit_embeddings_with_candidate_graph_resources(self):
        def graph_snippets() -> Iterator[str]:
            used: set[str] = set()
            for _, resource_mappings in self.get_mapped_resource():
                for resource_mapping in resource_mappings:
                    for snippet in resource_mapping.snippets():
                        if snippet not in used:
                            used.add(snippet)
                            yield snippet

        self.fit_embeddings_with_snippets(graph_snippets())

    def fit_candidates_index_for_fast_knn(self):
        for _, resource_mappings in self.get_mapped_resource():
            for resource_mapping in resource_mappings:
                resource_mapping.neighbours_index.fit_embeddings(self.bag_of_embeddings)

    def fit_scores_for_candidates_resource(self):
        for main_resource, resource_mappings in self.get_mapped_resource():
            for resource_mapping in resource_mappings:
                resource_mapping.fit_label_score(main_resource, self.bag_of_embeddings)
                resource_mapping.fit_notes_score(main_resource, self.bag_of_embeddings)
                resource_mapping.fit_context_score(main_resource.id, self._source_graph, self.bag_of_embeddings)

    def fit_labels_for_candidates(self, resources: Iterable[MappedResource]):
        labels = self._os.search_by_uris(View.from_iterator(lambda: (x.uri.uri for x in resources if x.relevance == 0)))
        for resource in resources:
            label = labels.get(resource.uri.uri)
            if label:
                resource.relevance = label.relevance

    def get_mapped_resource(self) -> Iterator[Tuple[KgEntity, Iterator[MappedResource]]]:
        for i, resource_mappings in enumerate(self._mappings):
            main_resource = self._resources[i]
            yield main_resource, iter(resource_mappings)

    def get_mapped_resource_list(self) -> list[Tuple[KgEntity, list[MappedResource]]]:
        return [(ent, list(it)) for ent, it in self.get_mapped_resource()]

    def get_final_mappings(self, multi_mappings: bool, top_k: int, score_filter: Optional[ScoreFilterThresholds]) -> \
            dict[KgId, List[KgMappedResource]]:
        result: dict[str, list[Tuple[KgId, MappedResource, float]]] = {}
        for resource, mappings in self.get_mapped_resource():
            best_k = heapq.nlargest(
                top_k,
                View.from_iterator(lambda: ((mapped_resource, mapped_resource.score) for mapped_resource in mappings
                                            if mapped_resource.filter_by_score(score_filter))),
                key=lambda x: x[1]
            )
            for best, best_score in best_k:
                target_mappings = result.setdefault(best.uri.uri, [])
                if multi_mappings:
                    target_mappings.append((resource.id, best, best_score))
                elif not target_mappings or target_mappings[0][2] < best_score:
                    target_mappings.clear()
                    target_mappings.append((resource.id, best, best_score))
        self.fit_labels_for_candidates(View.from_iterator(
            lambda: (_target for _targets in result.values() for _, _target, _ in _targets)
        ))
        final_result: dict[KgId, list[KgMappedResource]] = {}
        for target_id, sources in result.items():
            for source_id, target, score in sources:
                fmr = KgMappedResource(
                    uri=target_id,
                    label=target.entity.name[0],
                    scores=(KgMappedResourceNormalScore(relevance=target.relevance, score=score),)
                )
                targets = final_result.setdefault(source_id, [])
                if fmr.label:
                    targets.append(fmr)
        return {source_id: sorted(targets, key=lambda x: x.scores[0].score, reverse=True)
                for source_id, targets in final_result.items()}

# class KgMapper:
#     _kg: Dict[KgId, Tuple[KgEntity, List[KgRelation]]] = {}
#     _mapping: Dict[KgId, str]
#
#     def __init__(self, os: CmOpenSearch, user: User, permissions: Permissions, scopes: FrozenSet[Scope], kg: Kg):
#         self.os = os
#         self.user = user
#         self.permissions = permissions
#         self.scopes = scopes
#         for entity in kg.entities:
#             self._kg[entity.id] = (entity, [])
#         for relation in kg.relations:
#             if relation.source.id in self._kg:
#                 self._kg[relation.source.id][1].append(relation)
#             if relation.target.id in self._kg:
#                 self._kg[relation.target.id][1].append(relation)
#
#     @property
#     def not_mapped_entities(self) -> List[KgEntity]:
#         return [entity[0] for entity in self._kg.values() if entity[0].id not in self._mapping]
#
#     def map_label(self) -> None:
#         entities = self.not_mapped_entities
#         if not entities:
#             return
#         mapped_labels = self.os.search_by_labels(
#             [Label(label, entity.type) for entity in entities for label in entity.name],
#             SearchFilter(self.user, self.permissions, self.scopes, frozenset()),
#             5
#         )
#         for i, entity in enumerate(entities):
#             mapped_labels_for_entity_with_same_score = [label for label in mapped_labels[i] if label.score == mapped_labels[i][0].score]
#             if len(mapped_labels_for_entity_with_same_score) == 1:
#                 self._mapping[entity.id] = mapped_labels_for_entity_with_same_score[0].uri
