import json
from dataclasses import dataclass, replace
from typing import Optional, Self, Tuple, Callable, Unpack

from cm.common_extractor import CommonExtractor, CommonExtractorParameters
from cm.aws import LlmOperation
from cm.core import CmLogger, optional, template
from cm.json_formats import literalJsonWriter, JsValueObj
from cm.kg_mapper import KgMapper, MappedResource
from cm.models import KgId, KgEntity, KgRelationType, Kg, KgRelation, KgIdUri, KgMappedResource, KgMappedResourceScore
from cm.parser import LlmResultParser
from cm.prompt_files import prompt_file_path
from cm.task_manager import TaskFiller, PartialResult

KG_ENTITIES_RULE_NAME = "kg_entities"
CANDIDATE_ENTITIES_RULE_NAME = "candidate_entities"

@dataclass(frozen=True)
class KgMappedResourceLlmScore(KgMappedResourceScore):
    score: float


class KgMapperLlmParser(LlmResultParser[dict[KgId, dict[str, float]]]):
    def __init__(self, mapper: Callable[[int], Optional[KgId]], logger: CmLogger):
        self._entity_map: dict[KgId, dict[str, float]] = {}
        self._mapper = mapper
        self._logger = logger

    def parse_json_object(self, json_object: dict[str, JsValueObj]) -> Self:
        entity_id = optional(lambda: self._mapper(int(json_object.get("entity"))))
        candidates = json_object.get("candidates")

        mapped_resources: dict[str, float] = {}
        if isinstance(candidates, list):
            for candidate in candidates:
                if isinstance(candidate, dict):
                    candidate_id = optional(lambda: int(candidate.get("id")))
                    candidate_score = candidate.get("score")
                    if candidate_id and isinstance(candidate_score, (float, int)):
                        candidate_uri = self._mapper(candidate_id)
                        if isinstance(candidate_uri, KgIdUri):
                            mapped_resources[candidate_uri.uri] = float(candidate_score)

        if not entity_id or not mapped_resources:
            return self

        self._entity_map[entity_id] = mapped_resources
        return self

    @property
    def logger(self) -> CmLogger:
        return self._logger

    def build(self) -> Tuple[dict[KgId, dict[str, float]], int]:
        return self._entity_map, len(self._entity_map)


class KgMapperLlmParameters(CommonExtractorParameters):
    kg_mapper: KgMapper
    reasoning: bool
    task_filler: Optional[TaskFiller]


class KgMapperLlm(CommonExtractor):
    _kg_mapper: KgMapper
    _reasoning: bool
    _task_filler: Optional[TaskFiller]

    def __init__(self, **kwargs: Unpack[KgMapperLlmParameters]):
        super().__init__(**kwargs)
        self._task_filler = kwargs.get("task_filler")
        self._kg_mapper = kwargs.get("kg_mapper")
        self._reasoning = kwargs.get("reasoning")

    def _kg_entities_for_prompt(self, entities: list[KgEntity]):
        return self._entities_to_array(kg=entities, rule_name=KG_ENTITIES_RULE_NAME)

    def _kg_relations_for_prompt(self, relations: list[KgRelation]):
        return self._relations_to_array(relations=relations)

    def _candidates_for_prompt(self, candidates: list[MappedResource]):
        entities: list[KgEntity] = []
        additional_data: dict[KgId, dict[str, JsValueObj]] = {}
        for candidate in candidates:
            if candidate.entity:
                neighbours: set[str] = set()
                if candidate.neighbours_index:
                    for neighbour in candidate.neighbours_index.kg_entity_neighbours:
                        if neighbour.relation_type == KgRelationType.DIRECT:
                            for name in neighbour.entity.name:
                                neighbours.add(name)
                entities.append(KgEntity(
                    id=candidate.uri,
                    name=candidate.entity.name,
                    desc=candidate.entity.desc,
                    stags=candidate.entity.stags,
                    tags=[],
                    metadata={}
                ))
                if neighbours:
                    additional_data[candidate.uri] = {"related-concepts": list(neighbours)}
        return self._entities_to_json(
            kg=entities,
            rule_name=CANDIDATE_ENTITIES_RULE_NAME,
            additional_data=additional_data
        )

    def _create_prompt_for_llm(self, kg_json: str, candidates_json: str, mapping_json: str) -> str:
        return template(
            prompt_file_path(f"{self._name}.txt", self._prompts_folder),
            reasoning=self._reasoning,
            kg_json=kg_json,
            candidates_json=candidates_json,
            mapping_json=mapping_json,
            **self._additional_prompt_vars
        )

    @staticmethod
    def _merge_mappings(final_mappings: dict[KgId, list[KgMappedResource]],
                        llm_mappings: dict[KgId, dict[str, float]]) -> dict[KgId, list[KgMappedResource]]:
        merged_mappings: dict[KgId, list[KgMappedResource]] = {}
        for entity, mappings in final_mappings.items():
            mappings_with_llm: list[KgMappedResource] = []
            for mapping in mappings:
                llm_score = llm_mappings.get(entity, {}).get(mapping.uri)
                if llm_score is not None:
                    mappings_with_llm.append(
                        replace(mapping, scores=mapping.scores + (KgMappedResourceLlmScore(llm_score),)))
                else:
                    mappings_with_llm.append(mapping)
            merged_mappings[entity] = mappings_with_llm
        return merged_mappings

    def run_entity_linking(self, kg: Kg, final_mappings: dict[KgId, list[KgMappedResource]]) -> dict[
        KgId, list[KgMappedResource]]:
        self._id_counter = 0
        self._id_to_int_mapper = {}
        self._int_to_id_mapper = {}
        kg_relations = [relation for relation in kg.relations if
                        relation.source.id in final_mappings or relation.target.id in final_mappings]
        kg_used_ids = {y for x in kg_relations for y in [x.source.id, x.target.id]}
        kg_entities = [x for x in kg.entities if x.id in kg_used_ids or x.id in final_mappings]
        for entity in kg_entities:
            kg_used_ids.add(entity.id)
        if kg_entities:
            kg_json = json.dumps({
                "entities": self._kg_entities_for_prompt(kg_entities),
                "relations": self._kg_relations_for_prompt(kg_relations)
            }, ensure_ascii=False)
            mapped_uris = {y.uri for x in final_mappings.values() for y in x}
            candidates_list: list[MappedResource] = []
            used_candidate: set[str] = set()
            for entity, mappings in self._kg_mapper.get_mapped_resource():
                if entity.id in kg_used_ids:
                    for mapped_resource in mappings:
                        if mapped_resource.uri.uri in mapped_uris and mapped_resource.uri.uri not in used_candidate:
                            used_candidate.add(mapped_resource.uri.uri)
                            candidates_list.append(mapped_resource)
            if candidates_list:
                candidates_json = self._candidates_for_prompt(candidates_list)
                mapping_json = json.dumps([{
                    "entity": self._get_int_id(entity),
                    "candidates": [self._get_int_id(KgIdUri(candidate.uri)) for candidate in candidates]
                } for entity, candidates in final_mappings.items() if entity in kg_used_ids], ensure_ascii=False)
                prompt = self._create_prompt_for_llm(kg_json, candidates_json, mapping_json)
                if self._task_filler:
                    self._task_filler.enqueue_partial_result(
                        PartialResult.create("llmMappingPrompt", prompt, literalJsonWriter))
                self._logger.info("LLM Mapping started")
                # print(prompt)
                res = self._request_llm(prompt, LlmOperation.LLM_MAPPING)
                if self._task_filler:
                    self._task_filler.enqueue_partial_result(
                        PartialResult.create("llmMappingResponse", res, literalJsonWriter))
                # print(res)
                self._logger.info("LLM Mapping done")
                parsed_res = self._parse_result(res, KgMapperLlmParser(self._get_entity_id, self._logger))
                return self._merge_mappings(final_mappings, parsed_res)
        self._logger.warning("Empty mappings for LLM Mapping. This mapping process was skipped.")
        return {}
