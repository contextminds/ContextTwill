from typing import Optional, Unpack, Self, Tuple, cast, TypedDict, NotRequired

from cm.common_extractor import CommonExtractor, CommonExtractorParameters
from cm.aws import LlmOperation
from cm.core import template, CmLogger, optional
from cm.json_formats import literalJsonWriter, JsValueObj
from cm.kg_described_fetcher import KgDescriber, KgDescriberParameters
from cm.models import Kg, KgId, KgEntity, KgIdMapper, KgIdUri, KgEntityMetadataValue
from cm.parser import LlmResultParser
from cm.prompt_files import prompt_file_path
from cm.task_manager import TaskFiller, PartialResult

SUMMARY_ENTITIES_RULE_NAME = "summary_entities"


class SummaryExtractorParameters(CommonExtractorParameters, KgDescriberParameters):
    task_filler: Optional[TaskFiller]

class SummaryResult(TypedDict):
    summary: str
    diff: NotRequired[str]

class SummaryExtractorParser(LlmResultParser[dict[KgId, SummaryResult]]):
    def __init__(self, mapper: KgIdMapper, logger: CmLogger):
        self._summary_map: dict[KgId, SummaryResult] = {}
        self._mapper = mapper
        self._logger = logger

    def parse_json_object(self, json_object: dict[str, JsValueObj]) -> Self:
        entity_id = optional(lambda: self._mapper._get_entity_id(int(json_object.get("id"))))
        summary = optional(lambda: str(json_object.get("summary")))
        diff = optional(lambda: str(json_object.get("diff")))
        if entity_id and summary:
            self._summary_map[entity_id] = {
                "summary": summary,
                **({"diff": diff} if diff else {}),
            }
        return self

    @property
    def logger(self) -> CmLogger:
        return self._logger

    def build(self) -> Tuple[dict[KgId, SummaryResult], int]:
        return self._summary_map, len(self._summary_map)


class SummaryExtractor(CommonExtractor, KgDescriber):
    _task_filler: Optional[TaskFiller]

    def __init__(self, **kwargs: Unpack[SummaryExtractorParameters]):
        super().__init__(**kwargs)
        self._task_filler = kwargs.get("task_filler")

    def _create_prompt(self, entities_json: str, language: str) -> str:
        return template(
            prompt_file_path(f"{self._name}.txt", self._prompts_folder),
            entities=entities_json,
            language=language,
            **self._additional_prompt_vars
        )

    def _create_json_from_entities(self, described_entities: list[KgEntity]) -> str:
        filtered_entities: list[KgEntity] = []
        current_summaries: dict[KgId, str] = {}
        for entity in described_entities:
            current_summary: list[str] = [
                cast(str, x.value)
                for x in (entity.metadata.get("summary"),)
                if x and isinstance(x.value, str) and x.value
            ]
            if (len(current_summary) + len(entity.desc)) < 2:
                continue
            if current_summary:
                current_summaries[entity.id] = current_summary[0]
            filtered_entities.append(entity)
        return self._entities_to_json(
            kg=filtered_entities,
            rule_name=SUMMARY_ENTITIES_RULE_NAME,
            additional_data={entity_id: {"currentSummary": summary} for entity_id, summary in current_summaries.items()}
        )

    def run_summary_extraction(self) -> dict[KgId, SummaryResult]:
        self._logger.info("Summary extraction preparation started")
        described_entities = self.described_entities()
        described_entities = [x for x in described_entities if isinstance(x.id, KgIdUri)]
        self._logger.info(f"Summary extraction preparation done, described entities: {len(described_entities)}")
        entities = self._create_json_from_entities(described_entities)
        if not entities:
            self._logger.info("No entities for summary extraction. Summary extraction skipping")
            return {}
        language_param = self._language if self._language else "the same language as the main language of the entity descriptions"
        prompt = self._create_prompt(entities, language_param)
        if self._task_filler:
            self._task_filler.enqueue_partial_result(
                PartialResult.create("summaryExtractionPrompt", prompt, literalJsonWriter))
        self._logger.info("Summary extraction started")
        res = self._request_llm(prompt, LlmOperation.ENTITY_SUMMARY_EXTRACTION)
        if self._task_filler:
            self._task_filler.enqueue_partial_result(
                PartialResult.create("summaryExtractionResponse", res, literalJsonWriter))
        self._logger.info("Summary extraction done")
        return self._parse_result(res, SummaryExtractorParser(self, self._logger))

    def run_summary_extraction_and_update_kg(self) -> Kg:
        summary_map = self.run_summary_extraction()
        if not summary_map:
            return self._kg
        for entity in self._kg.entities:
            summary = summary_map.get(entity.id)
            if summary:
                entity.metadata["summary"] = KgEntityMetadataValue.from_value(summary["summary"])
                diff = summary.get("diff")
                if diff:
                    entity.metadata["summaryDiff"] = KgEntityMetadataValue.from_value(diff)
        return self._kg
