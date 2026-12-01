from json import JSONDecodeError
from typing import Optional

from cm.aws import LlmModel
import json

from cm.core import Option, optional, get_or_else
from cm.kg_mapper import ScoreFilterThresholds, MIN_LABEL_SIMILARITY_LOWER_BOUND, MIN_LABEL_SIMILARITY_MIDDLE_BOUND, \
    MIN_LABEL_SIMILARITY_UPPER_BOUND


class MlOptions:
    llm_model: Optional[LlmModel]
    llm_max_output_tokens: Optional[int]
    kg_extraction_thinking: Optional[bool]
    relation_extraction: Optional[bool]
    relation_extraction_thinking: Optional[bool]
    relation_extraction_with_context: Optional[bool]
    relation_extraction_with_context_thinking: Optional[bool]
    status_extraction: Optional[bool]
    status_extraction_reasoning: Optional[bool]
    status_extraction_thinking: Optional[bool]
    summary_extraction: Optional[bool]
    summary_extraction_thinking: Optional[bool]
    doc_summary_extraction: Optional[bool]
    doc_summary_extraction_length: Optional[int]
    doc_summary_extraction_thinking: Optional[bool]
    mapping_strictly: Optional[bool]
    mapping_topk: Optional[int]
    mapping_llm: Optional[bool]
    mapping_llm_model: Optional[LlmModel]
    mapping_llm_reasoning: Optional[bool]
    mapping_llm_thinking: Optional[bool]
    mapping_score_filter_lb: Optional[float]
    mapping_score_filter_mb: Optional[float]
    mapping_score_filter_ub: Optional[float]
    mapping_score_filter_llm: Optional[float]
    language: Optional[str]
    prompts_folder: Optional[str]
    additional_prompt_vars: dict[str, str]

    def __init__(self, json_data: str):
        options_dict = dict()
        try:
            options_dict = json.loads(json_data)
        except JSONDecodeError:
            pass
        if not isinstance(options_dict, dict):
            options_dict = dict()
        llm_model_str = options_dict.get("llm_model")
        llm_mapping_model_str = options_dict.get("llm_mapping_model")
        self.mapping_strictly = Option(options_dict.get("mapping_strictly")).map(lambda x: optional(lambda: bool(x))).x
        self.mapping_llm = Option(options_dict.get("mapping_llm")).map(lambda x: optional(lambda: bool(x))).x
        self.mapping_llm_reasoning = Option(options_dict.get("mapping_llm_reasoning")).map(
            lambda x: optional(lambda: bool(x))).x
        self.mapping_topk = (Option(options_dict.get("mapping_topk"))
                             .map(lambda x: optional(lambda: int(x)))
                             .filter(lambda x: x > 0).x)
        self.mapping_llm_model = next((item for item in LlmModel if item.name.lower() == llm_mapping_model_str.lower()),
                                      None) if isinstance(llm_mapping_model_str, str) else None
        self.llm_model = next((item for item in LlmModel if item.name.lower() == llm_model_str.lower()),
                              None) if isinstance(llm_model_str, str) else None
        if self.mapping_llm_model is None:
            self.mapping_llm_model = self.llm_model
        self.status_extraction = Option(options_dict.get("status_extraction")).map(
            lambda x: optional(lambda: bool(x))).x
        self.status_extraction_reasoning = Option(options_dict.get("status_extraction_reasoning")).map(
            lambda x: optional(lambda: bool(x))).x
        self.status_extraction_thinking = Option(options_dict.get("status_extraction_thinking")).map(
            lambda x: optional(lambda: bool(x))).x
        self.kg_extraction_thinking = Option(options_dict.get("kg_extraction_thinking")).map(
            lambda x: optional(lambda: bool(x))).x
        self.mapping_llm_thinking = Option(options_dict.get("mapping_llm_thinking")).map(
            lambda x: optional(lambda: bool(x))).x
        self.llm_max_output_tokens = Option(options_dict.get("llm_max_output_tokens")).map(
            lambda x: optional(lambda: int(x))).filter(lambda x: x > 0).x
        self.relation_extraction = Option(options_dict.get("relation_extraction")).map(
            lambda x: optional(lambda: bool(x))).x
        self.relation_extraction_thinking = Option(
            options_dict.get("relation_extraction_thinking")).map(
            lambda x: optional(lambda: bool(x))).x
        self.relation_extraction_with_context = Option(options_dict.get("relation_extraction_with_context")).map(
            lambda x: optional(lambda: bool(x))).x
        self.relation_extraction_with_context_thinking = Option(
            options_dict.get("relation_extraction_with_context_thinking")).map(
            lambda x: optional(lambda: bool(x))).x
        self.summary_extraction = Option(options_dict.get("summary_extraction")).map(
            lambda x: optional(lambda: bool(x))).x
        self.summary_extraction_thinking = Option(
            options_dict.get("summary_extraction_thinking")).map(
            lambda x: optional(lambda: bool(x))).x
        self.doc_summary_extraction = Option(options_dict.get("doc_summary_extraction")).map(
            lambda x: optional(lambda: bool(x))).x
        self.doc_summary_extraction_length = (Option(options_dict.get("doc_summary_extraction_length"))
                                              .map(lambda x: optional(lambda: int(x)))
                                              .filter(lambda x: x > 0).x)
        self.doc_summary_extraction_thinking = Option(
            options_dict.get("doc_summary_extraction_thinking")).map(
            lambda x: optional(lambda: bool(x))).x
        self.language = Option(
            options_dict.get("language")).map(
            lambda x: optional(lambda: str(x))).x
        self.prompts_folder = Option(
            options_dict.get("prompts_folder")).map(
            lambda x: optional(lambda: str(x).strip())).filter(lambda x: bool(x)).x
        self.additional_prompt_vars = {}
        additional_prompt_vars = options_dict.get("additional_prompt_vars")
        if isinstance(additional_prompt_vars, dict):
            self.additional_prompt_vars = {
                key: str(value)
                for key, value in additional_prompt_vars.items()
                if isinstance(key, str)
            }
        self.mapping_score_filter_lb = (Option(options_dict.get("mapping_score_filter_lb"))
                                        .map(lambda x: optional(lambda: float(x))).x)
        self.mapping_score_filter_mb = (Option(options_dict.get("mapping_score_filter_mb"))
                                        .map(lambda x: optional(lambda: float(x))).x)
        self.mapping_score_filter_ub = (Option(options_dict.get("mapping_score_filter_ub"))
                                        .map(lambda x: optional(lambda: float(x))).x)
        self.mapping_score_filter_llm = (Option(options_dict.get("mapping_score_filter_llm"))
                                         .map(lambda x: optional(lambda: float(x))).x)

    def mapping_score_filter(self, dlb: Optional[float] = None, dmb: Optional[float] = None,
                             dub: Optional[float] = None) -> Optional[
        ScoreFilterThresholds]:
        return ScoreFilterThresholds(
            get_or_else(self.mapping_score_filter_lb,
                        lambda: get_or_else(dlb, lambda: MIN_LABEL_SIMILARITY_LOWER_BOUND)),
            get_or_else(self.mapping_score_filter_mb,
                        lambda: get_or_else(dmb, lambda: MIN_LABEL_SIMILARITY_MIDDLE_BOUND)),
            get_or_else(self.mapping_score_filter_ub,
                        lambda: get_or_else(dub, lambda: MIN_LABEL_SIMILARITY_UPPER_BOUND)),
            False
        )
