from typing import Optional, Tuple, Self, Unpack

from cm.common_extractor import CommonExtractorParameters, CommonExtractor
from cm.aws import LlmOperation
from cm.core import template, CmLogger
from cm.json_formats import literalJsonWriter, JsValueObj
from cm.kg_described_fetcher import KgDescriber, KgDescriberParameters
from cm.models import Kg, KgId, KgEntity, KgIdMapper, KgRelation, KgEntityMetadataValue
from cm.parser import LlmResultParser
from cm.prompt_files import prompt_file_path
from cm.task_manager import TaskFiller, PartialResult

EXTRACTED_ENTITIES_RULE_NAME = "described_extracted_entities"
CONTEXT_ENTITIES_RULE_NAME = "context_entities"

class RelationsExtractorParser(LlmResultParser[Kg]):
    def __init__(self, mapper: KgIdMapper, extracted_kg: Kg, context: Kg, logger: CmLogger):
        self._mapper = mapper
        self._logger = logger
        self._extracted_kg = extracted_kg
        self._extracted_entities_map = {x.id: x for x in extracted_kg.entities}
        self._context_entities_map = {x.id: KgEntity(
            id=x.id,
            name=([x.name[0]] if x.name else []),
            stags=([x.stags[0]] if x.stags else []),
            tags=[],
            desc=[],
            metadata={"additionalEntity": KgEntityMetadataValue.from_value("true")}
        ) for x in context.entities}
        self._existing_relations = {(x.source.id, x.target.id, x.name) for x in extracted_kg.relations}
        self._additional_entities: set[KgId] = set()
        self._additional_relations: list[KgRelation] = []

    def parse_json_object(self, json_object: dict[str, JsValueObj]) -> Self:
        source_id = self._mapper._get_entity_id(int(json_object["sourceId"]))
        target_id = self._mapper._get_entity_id(int(json_object["targetId"]))
        name = str(json_object["name"])
        if (source_id, target_id, name) not in self._existing_relations:
            source_entity = self._extracted_entities_map.get(source_id)
            target_entity = self._extracted_entities_map.get(target_id)
            if not source_entity:
                source_entity = self._context_entities_map.get(source_id)
                if source_entity:
                    self._additional_entities.add(source_id)
            if not target_entity:
                target_entity = self._context_entities_map.get(target_id)
                if target_entity:
                    self._additional_entities.add(target_id)
            if source_entity and target_entity:
                self._additional_relations.append(KgRelation(source_entity, target_entity, name))
        return self

    @property
    def logger(self) -> CmLogger:
        return self._logger

    def build(self) -> Tuple[Kg, int]:
        size = len(self._additional_relations)
        if not self._additional_relations:
            return self._extracted_kg, size
        return Kg(
            entities=self._extracted_kg.entities + [self._context_entities_map[x] for x in self._additional_entities],
            relations=self._extracted_kg.relations + self._additional_relations
        ), size


class RelationsExtractorParameters(CommonExtractorParameters, KgDescriberParameters):
    task_filler: Optional[TaskFiller]
    context: Kg


class RelationsExtractor(CommonExtractor, KgDescriber):
    _context: Kg
    _task_filler: Optional[TaskFiller]

    def __init__(self, **kwargs: Unpack[RelationsExtractorParameters]):
        super().__init__(**kwargs)
        self._task_filler = kwargs.get("task_filler")
        self._context = kwargs.get("context")

    def _create_prompt(self, context_json: str, kg_json: str, language: str) -> str:
        if context_json:
            return template(
                prompt_file_path(f"{self._name}-with-context.txt", self._prompts_folder),
                kg=context_json,
                extracted_entities=kg_json,
                language=language,
                **self._additional_prompt_vars
            )
        return template(
            prompt_file_path(f"{self._name}.txt", self._prompts_folder),
            extracted_entities=kg_json,
            language=language,
            **self._additional_prompt_vars
        )

    def _create_json_from_entities(self, entities: list[KgEntity], rule_name: str) -> str:
        return self._entities_to_json(
            kg=entities,
            rule_name=rule_name
        )

    def run_relations_extraction_and_update_kg(self) -> Kg:
        enhanced_extracted_kg = self.described_kg()
        extracted_kg_json = self._create_json_from_entities(enhanced_extracted_kg.entities, EXTRACTED_ENTITIES_RULE_NAME)
        if not extracted_kg_json:
            self._logger.info("No entities for relations extraction. Relations extraction skipping")
            return self._kg
        context_json = self._create_json_from_entities(self._context.entities, CONTEXT_ENTITIES_RULE_NAME)
        language_param = self.language_or_default()
        prompt = self._create_prompt(context_json, extracted_kg_json, language_param)
        with_context_str = "WithContext"
        if not context_json:
            with_context_str = "Basic"
        self._logger.info(f"Relations extraction {with_context_str} LLM started")
        if self._task_filler:
            self._task_filler.enqueue_partial_result(
                PartialResult.create(f"relationsExtraction{with_context_str}Prompt", prompt, literalJsonWriter))
        operation = (LlmOperation.CONTEXT_RELATION_EXTRACTION if context_json
                     else LlmOperation.RELATION_EXTRACTION)
        llm_response = self._request_llm(prompt, operation)
        if self._task_filler:
            self._task_filler.enqueue_partial_result(
                PartialResult.create(f"relationsExtraction{with_context_str}Response", llm_response, literalJsonWriter))
        self._logger.info(f"Relations extraction {with_context_str} LLM done")
        return self._parse_result(llm_response, RelationsExtractorParser(self, self._kg, self._context, self._logger))
