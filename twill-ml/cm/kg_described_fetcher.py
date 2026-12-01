import itertools
from dataclasses import replace
from typing import Callable, TypedDict, Unpack, Optional

from cm.cm_data import CmDataService
from cm.core import MixinBase
from cm.models import Kg, KgIdUri, KgEntity, KgId, unique_kg_notes
from cm.opensearch import SearchFilter


class KgDescriberCache:
    def __init__(self):
        self.cache: dict[str, KgEntity] = {}

    def get(self, key: str) -> Optional[KgEntity]:
        return self.cache.get(key)

    def set(self, key: str, value: KgEntity) -> None:
        self.cache[key] = value


class KgDescriberParameters(TypedDict):
    kg: Kg
    search_filter: SearchFilter
    data_service: CmDataService
    kg_describer_cache: Optional[KgDescriberCache]


class KgDescriber(MixinBase):
    _kg: Kg
    _search_filter: SearchFilter
    _data_service: CmDataService
    _filters: list[Callable[[KgEntity], bool]]

    def __init__(self, **kwargs: Unpack[KgDescriberParameters]):
        super().__init__(**kwargs)
        self._kg = kwargs.get("kg")
        self._search_filter = kwargs.get("search_filter")
        self._data_service = kwargs.get("data_service")
        self._filters = []
        self._kg_describer_cache = kwargs.get("kg_describer_cache")

    def set_filter(self, *f: Callable[[KgEntity], bool]):
        self._filters = list(f)

    def described_entities_dict(self) -> dict[KgId, KgEntity]:
        resources: set[str] = {entity.id.id for entity in self._kg.entities if
                               isinstance(entity.id, KgIdUri) and all(f(entity) for f in self._filters)}
        if not resources:
            return {x.id: x for x in self._kg.entities}
        cached_entities: list[KgEntity] = []
        rest_entities: list[str] = []
        for resource in resources:
            if cached_entity := self._kg_describer_cache.get(resource):
                cached_entities.append(cached_entity)
            else:
                rest_entities.append(resource)
        entities = cached_entities
        if rest_entities:
            entities = self._data_service.describe_resources(
                rest_entities,
                self._search_filter.user,
                self._search_filter.scopes,
                self._search_filter.permissions
            ) + cached_entities
        entities_map = {entity.id: entity for entity in entities}
        enhanced_entities: dict[KgId, KgEntity] = {}
        for entity in self._kg.entities:
            described_entity = entities_map.get(entity.id)
            new_entity = entity
            if described_entity:
                new_entity = replace(
                    entity,
                    name=list(dict.fromkeys(itertools.chain(entity.name, described_entity.name))),
                    desc=unique_kg_notes(itertools.chain(entity.desc, described_entity.desc)),
                    metadata={**described_entity.metadata, **entity.metadata}
                )
            enhanced_entities[new_entity.id] = new_entity
        return enhanced_entities

    def described_entities(self) -> list[KgEntity]:
        return list(self.described_entities_dict().values())

    def described_kg(self) -> Kg:
        enhanced_entities = self.described_entities_dict()
        return Kg(
            entities=list(enhanced_entities.values()),
            relations=[replace(x, source=enhanced_entities[x.source.id], target=enhanced_entities[x.target.id]) for x in
                       self._kg.relations]
        )
