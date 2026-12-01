import json
from typing import TypedDict, Unpack, Optional, Callable, NotRequired, Literal, cast

from cm.aws import Aws, LlmModel, LlmOperation
from cm.core import CmLogger, FileReader
from cm.doc2kg import create_message_from_doc
from cm.json_formats import JsValueObj
from cm.models import KgEntity, KgIdMapper, KgId, KgRelation, KgEntityMetadataValue, Timestamp, KgNote
from cm.parser import parse_llm_result, LlmResultParser
from cm.prompt_files import prompt_file_path


class CommonExtractorParameters(TypedDict):
    aws: Aws
    max_tokens: int
    logger: CmLogger
    llm_model: Optional[LlmModel]
    thinking: bool
    language: Optional[str]
    file_reader_builder: Callable[[], Optional[FileReader]]
    max_bytes: int
    additional_prompt_vars: dict[str, str]
    prompts_folder: NotRequired[Optional[str]]
    name: str

class EntitiesToArrayParameters(TypedDict):
    kg: list[KgEntity]
    rule_name: str
    additional_data: NotRequired[dict[KgId, dict[str, JsValueObj]]]

class RelationsToArrayParameters(TypedDict):
    relations: list[KgRelation]
    include_labels: NotRequired[bool]

EntityPromptFilterBy = Literal["tag", "stag", "metadata"]
EntityPromptInclude = bool | list[str]

class EntityPromptFilter(TypedDict):
    by: EntityPromptFilterBy
    oneOf: NotRequired[list[str]]
    noneOf: NotRequired[list[str]]

class EntityPromptRule(TypedDict):
    name: str
    includeTags: NotRequired[EntityPromptInclude]
    includeStags: NotRequired[EntityPromptInclude]
    includeDesc: NotRequired[bool]
    includeDescMetadata: NotRequired[bool]
    includeDescTimestamp: NotRequired[bool]
    includeMetadata: NotRequired[EntityPromptInclude]
    includeMetadataTimestamp: NotRequired[bool]
    excludedTags: NotRequired[list[str]]
    excludedStags: NotRequired[list[str]]
    excludedMetadata: NotRequired[list[str]]
    filter: NotRequired[list[EntityPromptFilter]]

class PromptSchema(TypedDict):
    entities: list[EntityPromptRule]


def _metadata_value_for_prompt(metadata_value: KgEntityMetadataValue, include_timestamp: bool) -> tuple[bool, JsValueObj]:
    value = metadata_value.value
    if isinstance(value, KgId):
        return False, None
    if isinstance(value, str) and not value:
        return False, None
    if isinstance(value, Timestamp):
        prompt_value: JsValueObj = str(value)
    else:
        prompt_value = value
    if include_timestamp and metadata_value.timestamp:
        return True, {
            "value": prompt_value,
            "timestamp": str(metadata_value.timestamp)
        }
    return True, prompt_value


def _note_value_for_prompt(note: KgNote, include_metadata: bool, include_timestamp: bool) -> JsValueObj:
    note_timestamp = note.timestamp if note.timestamp.timestamp != 0 else None
    if (include_metadata and note.metadata) or (include_timestamp and note_timestamp):
        result: dict[str, JsValueObj] = {"text": note.text}
        if include_metadata and note.metadata:
            result["metadata"] = note.metadata
        if include_timestamp and note_timestamp:
            result["timestamp"] = str(note_timestamp)
        return result
    return note.text


class CommonExtractor(KgIdMapper):
    _aws: Aws
    _llm_model: Optional[LlmModel]
    _max_tokens: int
    _logger: CmLogger
    _thinking: bool
    _language: Optional[str]
    _file_reader_builder: Callable[[], Optional[FileReader]]
    _max_bytes: int
    _additional_prompt_vars: dict[str, str]
    _prompts_folder: Optional[str]
    _name: str
    _schema: PromptSchema

    def __init__(self, **kwargs: Unpack[CommonExtractorParameters]):
        super().__init__(**kwargs)
        self._aws = kwargs.get("aws")
        self._logger = kwargs.get("logger")
        self._max_tokens = kwargs.get("max_tokens")
        self._llm_model = kwargs.get("llm_model")
        self._thinking = kwargs.get("thinking")
        self._language = kwargs.get("language")
        self._file_reader_builder = kwargs.get("file_reader_builder")
        self._max_bytes = kwargs.get("max_bytes")
        self._additional_prompt_vars = kwargs.get("additional_prompt_vars")
        self._prompts_folder = kwargs.get("prompts_folder")
        self._name = kwargs.get("name")
        with open(prompt_file_path(f"{self._name}-schema.json", self._prompts_folder), "r", encoding="utf-8") as f:
            self._schema: PromptSchema = json.load(f)

    def language_or_default(self):
        return self._language if self._language else "the same language as the main language of the document text"

    def _prompt_rule(self, rule_name: str) -> EntityPromptRule:
        entities = self._schema.get("entities")
        if not isinstance(entities, list):
            raise ValueError(f"Entities prompt schema does not contain an 'entities' list.")
        for rule in entities:
            if isinstance(rule, dict) and rule.get("name") == rule_name:
                return EntityPromptRule(**rule)
        raise ValueError(f"Entities prompt schema does not contain rule '{rule_name}'.")

    @staticmethod
    def _included_values(values: list[str], include: EntityPromptInclude, excluded: list[str]) -> list[str]:
        excluded_set = set(excluded)
        if include is False:
            return []
        if include is True:
            return [value for value in values if value not in excluded_set]
        include_set = set(cast(list[str], include))
        return [value for value in values if value in include_set and value not in excluded_set]

    @staticmethod
    def _filter_values(entity: KgEntity, filter_by: EntityPromptFilterBy) -> set[str]:
        match filter_by:
            case "tag":
                return set(entity.tags)
            case "stag":
                return set(entity.stags)
            case "metadata":
                return set(entity.metadata.keys())

    @classmethod
    def _matches_entity_prompt_filter(cls, entity: KgEntity, rule_filter: EntityPromptFilter) -> bool:
        values = cls._filter_values(entity, rule_filter["by"])
        if one_of := rule_filter.get("oneOf"):
            if not values.intersection(one_of):
                return False
        if none_of := rule_filter.get("noneOf"):
            if values.intersection(none_of):
                return False
        return True

    @classmethod
    def _matches_entity_prompt_rule(cls, entity: KgEntity, rule: EntityPromptRule) -> bool:
        return all(cls._matches_entity_prompt_filter(entity, rule_filter) for rule_filter in rule.get("filter", []))

    def _get_kg_filter_by_schema(self, rule_name: str) -> Callable[[KgEntity], bool]:
        rule = self._prompt_rule(rule_name)
        return lambda entity: self._matches_entity_prompt_rule(entity, rule)

    def _entities_to_array(self, **kwargs: Unpack[EntitiesToArrayParameters]) -> list[dict[str, JsValueObj]]:
        kg = kwargs.get("kg")
        if not kg:
            return []
        rule = self._prompt_rule(kwargs["rule_name"])
        additional_data = kwargs.get("additional_data")
        json_entities: list[dict[str, JsValueObj]] = []
        for entity in kg:
            if not self._matches_entity_prompt_rule(entity, rule):
                continue
            entity_additional_data: dict[str, JsValueObj] = (
                x if additional_data and (x := additional_data.get(entity.id)) else {})
            prompt_tags = self._included_values(entity.tags, rule.get("includeTags", False),
                                                rule.get("excludedTags", []))
            prompt_stags = self._included_values(entity.mapped_stags(), rule.get("includeStags", False),
                                                 rule.get("excludedStags", []))
            prompt_metadata_keys = self._included_values(list(entity.metadata.keys()), rule.get("includeMetadata", False),
                                                         rule.get("excludedMetadata", []))
            prompt_metadata: dict[str, JsValueObj] = {}
            for key in prompt_metadata_keys:
                include_value, value = _metadata_value_for_prompt(
                    entity.metadata[key],
                    rule.get("includeMetadataTimestamp", False)
                )
                if include_value:
                    prompt_metadata[key] = value
            # TODO pro omezeni delky description:
            # [textwrap.shorten(desc, width=500, placeholder="...") for desc in
            #  entity.desc_texts()]
            prompt_desc = [
                _note_value_for_prompt(
                    note,
                    rule.get("includeDescMetadata", False),
                    rule.get("includeDescTimestamp", False)
                )
                for note in entity.desc
                if note.text
            ]
            json_entity = {
                "id": self._get_int_id(entity.id),
                "label": entity.name,
                **({"description": prompt_desc} if rule.get("includeDesc", False) and prompt_desc else {}),
                **({"tags": prompt_tags} if prompt_tags else {}),
                **({"type": prompt_stags} if prompt_stags else {}),
                **prompt_metadata,
                **entity_additional_data
            }
            json_entities.append(json_entity)
        return json_entities

    def _entities_to_json(self, **kwargs: Unpack[EntitiesToArrayParameters]) -> str:
        x = self._entities_to_array(**kwargs)
        if not x:
            return ""
        return json.dumps(x, ensure_ascii=False)

    def _relations_to_array(self, **kwargs: Unpack[RelationsToArrayParameters]) -> list[dict[str, JsValueObj]]:
        relations = kwargs.get("relations")
        include_labels = kwargs.get("include_labels", False)
        if not relations:
            return []
        json_relations: list[dict[str, JsValueObj]] = []
        for relation in relations:
            json_relation = {
                "sourceId": self._get_int_id(relation.source.id),
                "targetId": self._get_int_id(relation.target.id),
                **({"sourceLabel": relation.source.name[0]} if include_labels else {}),
                **({"targetLabel": relation.target.name[0]} if include_labels else {}),
                "relationLabel": (relation.name if relation.name else "")
            }
            json_relations.append(json_relation)
        return json_relations

    def _relations_to_json(self, **kwargs: Unpack[RelationsToArrayParameters]) -> str:
        x = self._relations_to_array(**kwargs)
        if not x:
            return ""
        return json.dumps(x, ensure_ascii=False)

    def _request_llm(self, prompt: str, operation: LlmOperation) -> str:
        messages = [
            {
                "role": "user",
                "content": [],
            }
        ]
        doc = self._file_reader_builder()
        if doc is not None:
            messages[0]["content"].append(create_message_from_doc(doc, self._max_bytes, self._logger))
        messages[0]["content"].append({
            "type": "text",
            "text": prompt,
        })
        return self._aws.invoke_model(messages=messages, max_tokens=self._max_tokens, model=self._llm_model,
                                      logger=self._logger, thinking=self._thinking, operation=operation)

    def _parse_result[T](self, ndjson_response: str, parser: LlmResultParser[T], ndjson: bool = True) -> T:
        return parse_llm_result(ndjson_response, parser, ndjson)
