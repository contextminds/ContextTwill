from typing import Optional, Self, Tuple, Unpack

from cm.common_extractor import CommonExtractor, CommonExtractorParameters
from cm.aws import LlmOperation
from cm.core import CmLogger, template
from cm.json_formats import JsValueObj, literalJsonWriter
from cm.parser import LlmResultParser
from cm.prompt_files import prompt_file_path
from cm.task_manager import PartialResult, TaskFiller


class DocumentSummaryExtractorParameters(CommonExtractorParameters):
    task_filler: Optional[TaskFiller]
    summary_length: int


class DocumentSummaryExtractorParser(LlmResultParser[str]):
    def __init__(self, logger: CmLogger):
        self._logger = logger
        self._summary = ""

    def parse_json_object(self, json_object: dict[str, JsValueObj]) -> Self:
        summary = json_object.get("summary")
        if isinstance(summary, str) and summary:
            self._summary = summary
        return self

    @property
    def logger(self) -> CmLogger:
        return self._logger

    def build(self) -> Tuple[str, int]:
        return self._summary, 1 if self._summary else 0


class DocumentSummaryExtractor(CommonExtractor):
    _task_filler: Optional[TaskFiller]
    _summary_length: int

    def __init__(self, **kwargs: Unpack[DocumentSummaryExtractorParameters]):
        super().__init__(**kwargs)
        self._task_filler = kwargs.get("task_filler")
        self._summary_length = kwargs.get("summary_length")

    def _create_prompt(self, language: str) -> str:
        return template(
            prompt_file_path(f"{self._name}.txt", self._prompts_folder),
            length=self._summary_length,
            language=language,
            **self._additional_prompt_vars
        )

    def run_document_summary_extraction(self) -> str:
        prompt = self._create_prompt(self.language_or_default())
        if self._task_filler:
            self._task_filler.enqueue_partial_result(
                PartialResult.create("docSummaryExtractionPrompt", prompt, literalJsonWriter))
        self._logger.info("Document summary extraction started")
        response = self._request_llm(prompt, LlmOperation.DOCUMENT_SUMMARY_EXTRACTION)
        if self._task_filler:
            self._task_filler.enqueue_partial_result(
                PartialResult.create("docSummaryExtractionResponse", response, literalJsonWriter))
        self._logger.info("Document summary extraction done")
        summary = self._parse_result(response, DocumentSummaryExtractorParser(self._logger), False)
        return summary.strip()
