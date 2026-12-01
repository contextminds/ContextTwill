from dataclasses import dataclass, replace

from cm.cm_data import CmDataService
from cm.embeddings import EmbeddingsPumper, BagOfEmbeddings, EmbeddingModel
from cm.models import Kg, KgEntity, KgIdUri
from cm.opensearch import SearchFilter, CmOpenSearch


@dataclass
class ContextEntity:
    score: float
    entity: KgEntity


class KgContextFetcher(EmbeddingsPumper):
    _kg: Kg
    _search_filter: SearchFilter
    _context: dict[str, ContextEntity]
    _data_service: CmDataService

    def __init__(self, kg: Kg, search_filter: SearchFilter, data_service: CmDataService,
                 bag_of_embeddings: BagOfEmbeddings, os: CmOpenSearch, embedding_model: EmbeddingModel):
        super().__init__(bag_of_embeddings, os, embedding_model)
        self._kg = kg
        self._search_filter = search_filter
        self._context = {}
        self._data_service = data_service

    @property
    def context_length(self):
        return len(self._context)

    def _kg_labels(self):
        return (label.strip() for entity in self._kg.entities for label in entity.name if label.strip())

    def fit_embeddings_from_source_kg(self):
        self.fit_embeddings_with_snippets(self._kg_labels())

    def fit_similar_entities_by_embeddings(self):
        mapped_resource: frozenset[str] = frozenset(entity.id.id for entity in self._kg.entities if isinstance(entity.id, KgIdUri))
        _similar_ents = self._os.search_entities_by_embedding(
            embeddings=[label_emb for label in self._kg_labels() if (label_emb := self.bag_of_embeddings.get(label))],
            limit=1000,
            not_graphs=[],
            similarity_threshold=0.5,
            search_filter=replace(self._search_filter, not_resource_uris=mapped_resource),
            collapsing=True,
            single_req_limit=100
        )
        for found_entity in _similar_ents:
            context_entity = ContextEntity(
                score=found_entity.rrf_score,
                entity=KgEntity(id=KgIdUri(found_entity.resource_uri), name=[], stags=[], tags=[], desc=[], metadata={})
            )
            self._context[found_entity.resource_uri] = context_entity

    def fit_top_k_context_entities(self, top_k: int):
        if len(self._context) <= top_k:
            return
        items = list(self._context.items())
        items.sort(key=lambda item: item[1].score, reverse=True)
        self._context = dict(items[:top_k])

    def fit_context_with_descriptions(self):
        entities = self._data_service.describe_resources(
            self._context.keys(),
            self._search_filter.user,
            self._search_filter.scopes,
            self._search_filter.permissions
        )
        for entity in entities:
            if entity.name:
                self._context[entity.id.id].entity = entity

    def get_context_as_list(self) -> list[KgEntity]:
        sorted_entities = sorted(self._context.values(), key=lambda entity: entity.score, reverse=True)
        return [entity.entity for entity in sorted_entities if entity.entity.name]