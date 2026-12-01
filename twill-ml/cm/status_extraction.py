from dataclasses import replace
from typing import Optional, Self, Tuple, Unpack

from cm.common_extractor import CommonExtractor, CommonExtractorParameters, EntityPromptRule
from cm.aws import LlmOperation
from cm.core import template, CmLogger, optional, get_optional
from cm.json_formats import literalJsonWriter, JsValueObj
from cm.kg_described_fetcher import KgDescriber, KgDescriberParameters
from cm.models import Kg, KgId, KgEntity, KgIdMapper, KgIdUri, KgEntityMetadataValue
from cm.parser import LlmResultParser
from cm.prompt_files import prompt_file_path
from cm.task_manager import TaskFiller, PartialResult

ENTITIES_RULE_NAME = "entities"
StatusExtractionUpdate = dict[str, str]

def _parse_optional_bool(value: JsValueObj) -> Optional[bool]:
    if isinstance(value, bool):
        return value
    if isinstance(value, str):
        match value.strip().lower():
            case "true":
                return True
            case "false":
                return False
    return None


class StatusExtractorParser(LlmResultParser[dict[KgId, StatusExtractionUpdate]]):
    def __init__(self, mapper: KgIdMapper, logger: CmLogger, rules: EntityPromptRule):
        self._mapper = mapper
        self._logger = logger
        self._status_map: dict[KgId, StatusExtractionUpdate] = {}
        self._null_counter = 0
        metadata_keys = rules.get("includeMetadata", [])
        if not isinstance(metadata_keys, list):
            metadata_keys = []
        self._metadata_keys: set[str] = set(metadata_keys)

    def parse_json_object(self, json_object: dict[str, JsValueObj]) -> Self:
        entity_id = optional(lambda: self._mapper._get_entity_id(int(json_object.get("id"))))
        if not entity_id:
            return self

        update: StatusExtractionUpdate = {}
        for key in json_object.keys():
            if key in self._metadata_keys:
                update[key] = str(json_object[key])
        if update:
            reasoning = str(json_object.get("reasoning", ""))
            if reasoning:
                update["reasoning"] = reasoning
            self._status_map[entity_id] = update
        else:
            self._null_counter += 1
        return self

    @property
    def logger(self) -> CmLogger:
        return self._logger

    def build(self) -> Tuple[dict[KgId, StatusExtractionUpdate], int]:
        return self._status_map, (len(self._status_map) + self._null_counter)


class StatusExtractorParameters(CommonExtractorParameters, KgDescriberParameters):
    task_filler: Optional[TaskFiller]
    reasoning: bool


class StatusExtractor(CommonExtractor, KgDescriber):
    _task_filler: Optional[TaskFiller]
    _reasoning: bool

    def __init__(self, **kwargs: Unpack[StatusExtractorParameters]):
        super().__init__(**kwargs)
        self._task_filler = kwargs.get("task_filler")
        self._reasoning = kwargs.get("reasoning")

    def _create_prompt(self, entities_json: str, relations_json: str) -> str:
        return template(
            prompt_file_path(f"{self._name}.txt", self._prompts_folder),
            entities=entities_json,
            relations=relations_json,
            reasoning=self._reasoning,
            language=self.language_or_default(),
            **self._additional_prompt_vars
        )

    def _described_entities(self) -> dict[KgId, KgEntity]:
        self.set_filter(self._get_kg_filter_by_schema(ENTITIES_RULE_NAME))
        entities = self.described_entities()
        return {entity.id: entity for entity in entities if entity.name}

    def _create_json_from_entities(self, described_entities: dict[KgId, KgEntity]) -> str:
        filtered_entities: list[KgEntity] = []
        additional_data: dict[KgId, dict[str, JsValueObj]] = {}
        for entity in self._kg.entities:
            described_entity = described_entities.get(entity.id)
            new_description = get_optional(optional(lambda: entity.desc[0].text, ""))
            additional_data[entity.id] = {"new-description": new_description}
            if described_entity:
                labels = set(entity.name)
                labels.update(described_entity.name)
                new_entity = replace(entity, name=list(labels), metadata=described_entity.metadata,
                                     desc=described_entity.desc)
                filtered_entities.append(new_entity)
            else:
                filtered_entities.append(replace(entity, desc=[]))
        return self._entities_to_json(
            kg=filtered_entities,
            rule_name=ENTITIES_RULE_NAME,
            additional_data=additional_data
        )

    def _run_status_extraction(self) -> dict[KgId, StatusExtractionUpdate]:
        self._logger.info("Status extraction preparation started")
        described_entities = self._described_entities()
        self._logger.info(f"Status extraction preparation done, described entities: {len(described_entities)}")
        entities = self._create_json_from_entities(described_entities)
        if not entities:
            self._logger.info("No entities for status extraction. Status extraction skipping")
            return {}
        important_relations = [rel for rel in self._kg.relations if isinstance(rel.source.id, KgIdUri) or isinstance(rel.target.id, KgIdUri)]
        prompt = self._create_prompt(entities, self._relations_to_json(relations=important_relations, include_labels=True))
        if self._task_filler:
            self._task_filler.enqueue_partial_result(
                PartialResult.create("statusExtractionPrompt", prompt, literalJsonWriter))
        self._logger.info("Status extraction started")
        res = self._request_llm(prompt, LlmOperation.STATUS_EXTRACTION)
        if self._task_filler:
            self._task_filler.enqueue_partial_result(
                PartialResult.create("statusExtractionResponse", res, literalJsonWriter))
        self._logger.info("Status extraction done")
        return self._parse_result(res, StatusExtractorParser(self, self._logger, self._prompt_rule(ENTITIES_RULE_NAME)))

    def run_status_extraction_and_update_kg(self) -> Kg:
        status_map = self._run_status_extraction()
        if not status_map:
            return self._kg
        for entity in self._kg.entities:
            update = status_map.get(entity.id)
            if update:
                for key in update.keys():
                    if key == "reasoning":
                        entity.metadata["statusChangedReason"] = KgEntityMetadataValue.from_value(str(update[key]))
                    else:
                        entity.metadata[key] = KgEntityMetadataValue.from_value(update[key])
        return self._kg
