from __future__ import annotations

import json
from abc import ABC, abstractmethod
from dataclasses import dataclass
from typing import TypeVar, Generic, Iterable, Callable, Tuple, TYPE_CHECKING

from cm.core import singleton, Option
from cm.kg_mapper import MappedResource, KgMappedResourceNormalScore
from cm.models import KgId, KgMappedResource, Kg, KgEntityMetadata, KgEntity, Timestamp

if TYPE_CHECKING:
    from cm.kg_mapper_llm import KgMappedResourceLlmScore

T = TypeVar('T')

JsValueLiteral = str | int | float | bool | None
JsValueObj = JsValueLiteral | list["JsValueObj"] | dict[str, "JsValueObj"]


class JsValue(ABC):
    @abstractmethod
    def to_obj(self) -> JsValueObj:
        pass

    def to_json_str(self) -> str:
        return json.dumps(self.to_obj(), ensure_ascii=False)


@dataclass(frozen=True)
class JsLiteral(JsValue):
    value: JsValueLiteral

    def to_obj(self) -> JsValueObj:
        return self.value


class JsArray(JsValue):
    value: Iterable[JsValue]

    def __init__(self, *args: JsValue):
        self.value = args

    def to_obj(self) -> JsValueObj:
        return [x.to_obj() for x in self.value]


class JsObject(JsValue):
    value: dict[str, JsValue]

    def __init__(self, *args: tuple[str, JsValue]):
        self.value = {x[0]: x[1] for x in args}

    def to_obj(self) -> JsValueObj:
        return {k: v.to_obj() for k, v in self.value.items()}


@dataclass(frozen=True)
class JsBoolean(JsValue):
    value: bool

    def to_obj(self) -> JsValueObj:
        return self.value


class JsonWriter(Generic[T], ABC):
    @abstractmethod
    def write(self, value: T) -> JsValue:
        pass


class CommonJsonWriter(Generic[T], JsonWriter[T]):
    _converter: Callable[[T], JsValue]

    def __init__(self, converter: Callable[[T], JsValue]):
        self._converter = converter

    def write(self, value: T) -> JsValue:
        return self._converter(value)


literalJsonWriter = CommonJsonWriter[JsValueLiteral](lambda x: JsLiteral(x))

class MappingsPreFilterJsonWriter(JsonWriter[list[Tuple[KgEntity, list[MappedResource]]]]):
    def write(self, value: list[Tuple[KgEntity, list[MappedResource]]]) -> JsValue:
        res_dict: dict[str, JsValue] = dict()
        for entity, mappings in value:
            key = entity.id.id
            name = entity.name[0]
            res_mappings = []
            for mapping in mappings:
                res_mappings.append(JsObject(
                    ("uri", JsLiteral(mapping.uri.uri)),
                    ("label", JsLiteral(Option(mapping.entity).map(lambda x: x.name[0]).get_or_else(lambda: ""))),
                    ("score", JsLiteral(mapping.score)),
                    ("relevance", JsLiteral(mapping.relevance)),
                    ("label_similarity", JsLiteral(mapping.label_similarity)),
                    ("label_search_score", JsLiteral(mapping._label_search_score)),
                    ("max_notes_similarity", JsLiteral(mapping._max_notes_similarity)),
                    ("context_score", JsLiteral(mapping._context_score))
                ))
            if res_mappings:
                res_dict[key] = JsObject(
                    ("label", JsLiteral(name)),
                    ("mappings", JsArray(*res_mappings))
                )
        return JsObject(*list(res_dict.items()))

class KgMappedResourceJsonWriter(JsonWriter[KgMappedResource]):
    _score_type: type["KgMappedResourceNormalScore"] | type["KgMappedResourceLlmScore"]

    def __init__(self, score_type: type["KgMappedResourceNormalScore"] | type["KgMappedResourceLlmScore"]):
        self._score_type = score_type

    def write(self, value: KgMappedResource) -> JsValue:
        return JsObject(
            ("uri", JsLiteral(value.uri)),
            ("label", JsLiteral(value.label)),
            ("score", JsLiteral(value.score(self._score_type, lambda y: y.score)))
        )


class MappingsJsonWriter(JsonWriter[dict[KgId, list[KgMappedResource]]]):
    _is_llm: bool

    def __init__(self, is_llm: bool):
        self._is_llm = is_llm

    def write(self, value: dict[KgId, list[KgMappedResource]]) -> JsValue:
        from cm.kg_mapper import KgMappedResourceNormalScore
        from cm.kg_mapper_llm import KgMappedResourceLlmScore
        writer = KgMappedResourceJsonWriter(KgMappedResourceLlmScore if self._is_llm else KgMappedResourceNormalScore)
        return JsObject(*[(k.id, JsArray(*[writer.write(x) for x in v])) for k, v in value.items()])


@singleton
class KgEntityMetadataJsonWriter(JsonWriter[KgEntityMetadata]):
    def write(self, value: KgEntityMetadata) -> JsValue:
        tuples: list[tuple[str, JsValue]] = []
        for k, v in value.items():
            raw_value = v.value
            if isinstance(raw_value, KgId):
                tuples.append((k, JsLiteral(raw_value.id)))
            elif isinstance(raw_value, (str, int, float, bool)):
                tuples.append((k, JsLiteral(raw_value)))
            elif isinstance(raw_value, Timestamp):
                tuples.append((k, JsLiteral(str(raw_value))))
        if tuples:
            return JsObject(*tuples)
        return JsLiteral(None)


@singleton
class KgJsonWriter(JsonWriter[Kg]):
    def write(self, value: Kg) -> JsValue:
        return JsObject(
            ("entities", JsArray(*[JsObject(
                ("id", JsLiteral(x.id.id)),
                ("name", JsArray(*[JsLiteral(y) for y in x.name])),
                ("stags", JsArray(*[JsLiteral(y) for y in x.stags])),
                ("tags", JsArray(*[JsLiteral(y) for y in x.tags])),
                ("desc", JsArray(*[JsLiteral(y) for y in x.desc_texts()])),
                ("metadata", KgEntityMetadataJsonWriter().write(x.metadata))
            ) for x in value.entities])),
            ("relations", JsArray(*[JsObject(
                ("source", JsLiteral(x.source.id.id)),
                ("target", JsLiteral(x.target.id.id)),
                ("name", JsLiteral(x.name))
            ) for x in value.relations]))
        )
