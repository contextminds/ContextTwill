from dataclasses import dataclass, replace
from typing import Iterable, Optional, Callable, Any

from api import MAIN_S3_BUCKET_NAME, MAX_FILE_BYTES, MAX_OUTPUT_TOKENS
from cm.aws import Aws, LlmModel
from cm.cm_data import CmDataService
from cm.core import FileReader, TextFileReader, required, get_or_else, CmLogger, how_long
from cm.doc2kg import extract_kg_from_doc
from cm.document_summary_extraction import DocumentSummaryExtractor
from cm.embeddings import BagOfEmbeddings, EmbeddingModel
from cm.json_formats import MappingsJsonWriter, MappingsPreFilterJsonWriter
from cm.kg_context_fetcher import KgContextFetcher
from cm.kg_described_fetcher import KgDescriberCache
from cm.kg_mapper import GraphIndex, KgMapper, KgMappedResourceNormalScore, ScoreFilterThresholds, \
    embedding_candidates_floor
from cm.kg_mapper_llm import KgMapperLlm, KgMappedResourceLlmScore
from cm.models import Kg, KgId, KgMappedResource, KgEntity, KgIdUri
from cm.opensearch import SearchFilter, StatusFilter, CmOpenSearch
from cm.options import MlOptions
from cm.proto_formats import ScopePF, TagPF, TimestampFilterPF, UserPF, PermissionsPF
from cm.relations_extraction import RelationsExtractor
from cm.status_extraction import StatusExtractor
from cm.summary_extraction import SummaryExtractor
from cm.task_manager import TaskFiller, TaskLog, PartialResult
from models.data.concept_pb2 import TimestampFilter
from models.data.status_pb2 import GroupStatusFilter
from models.data.tag_pb2 import Tag
from models.permissions_pb2 import Permissions
from models.scope_pb2 import Scope
from models.user_pb2 import User


@dataclass(frozen=True)
class LlmMappingOptions:
    llm_model: Optional[LlmModel]
    llm_max_tokens: int
    reasoning: bool
    thinking: bool


import threading
import os

class CachedS3FileReaderBuilder:
    def __init__(self, s3_file: str, aws: Aws, bucket_name: str, max_bytes: int):
        self._s3_file = s3_file
        self._aws = aws
        self._bucket_name = bucket_name
        self._max_bytes = max_bytes
        self._cached_data = None
        self._lock = threading.Lock()

    def __call__(self) -> Optional[FileReader]:
        with self._lock:
            if self._cached_data is None:
                s3_reader = self._aws.get_s3_object(self._s3_file, self._bucket_name)
                if s3_reader is None:
                    return None
                try:
                    data = bytearray()
                    chunk_size = 1_000_000
                    while len(data) < self._max_bytes:
                        read_size = min(chunk_size, self._max_bytes - len(data))
                        chunk = s3_reader.read(read_size)
                        if not chunk:
                            break
                        data.extend(chunk)
                    if len(data) == self._max_bytes and s3_reader.read(1):
                        raise ValueError(f"File content is larger than max_bytes ({self._max_bytes})")
                    self._cached_data = bytes(data)
                finally:
                    s3_reader.close()
            from cm.core import BytesFileReader
            return BytesFileReader(os.path.basename(self._s3_file), self._cached_data)


@dataclass(frozen=True)
class MlOps:
    search_filter: Optional[SearchFilter] = None
    file_reader_builder: Optional[Callable[[], Optional[FileReader]]] = None
    aws: Optional[Aws] = None
    options: Optional[MlOptions] = None
    bag_of_embeddings = BagOfEmbeddings()
    os: Optional[CmOpenSearch] = None
    data_service: Optional[CmDataService] = None
    embedding_model: Optional[EmbeddingModel] = None
    kg_describer_cache = KgDescriberCache()

    @property
    def req_options(self):
        return required(self.options, "options")

    @property
    def req_aws(self):
        return required(self.aws, "aws")

    @property
    def req_file_reader_builder(self):
        return required(self.file_reader_builder, "file reader builder")

    @property
    def req_data_service(self):
        return required(self.data_service, "data service")

    @property
    def req_os(self):
        return required(self.os, "opensearch")

    @property
    def req_embedding_model(self):
        return required(self.embedding_model, "embedding model")

    @property
    def req_search_filter(self):
        return required(self.search_filter, "search filter")

    def with_options(self, options: str) -> "MlOps":
        return replace(self, options=MlOptions(options))

    def with_services(self, aws: Aws, _os: CmOpenSearch, data_service: CmDataService,
                      embedding_model: EmbeddingModel) -> "MlOps":
        return replace(self, aws=aws, os=_os, data_service=data_service, embedding_model=embedding_model)

    def with_file_reader_builder(self, s3_file: Optional[str] = None, text: Optional[str] = None) -> "MlOps":
        file_reader_builder = lambda: None
        if s3_file:
            file_reader_builder = CachedS3FileReaderBuilder(s3_file, self.req_aws, MAIN_S3_BUCKET_NAME, MAX_FILE_BYTES)
        elif text:
            file_reader_builder = lambda t=text: TextFileReader("text.txt", t)
        return replace(self, file_reader_builder=file_reader_builder)

    def with_search_filter(self, user: User, permissions: Permissions, scopes: Iterable[Scope],
                           tags: Iterable[Tag] = tuple(),
                           statuses: Iterable[GroupStatusFilter] = tuple(),
                           last_modified: Iterable[TimestampFilter] = tuple()) -> "MlOps":
        scope_pf = ScopePF()
        tag_pf = TagPF()
        timestamp_filter_pf = TimestampFilterPF()
        tags = [tag_pf.from_proto(tag) for tag in tags]
        search_filter = SearchFilter(
            user=UserPF().from_proto(user),
            permissions=PermissionsPF().from_proto(permissions),
            scopes=frozenset([scope_pf.from_proto(scope) for scope in scopes]),
            tags=frozenset((tag.value for tag in tags if not tag.is_stag)),
            stags=frozenset((tag.value for tag in tags if tag.is_stag)),
            statuses=frozenset(
                (StatusFilter(statusGroup.group, status.value, status.include) for statusGroup in statuses for status in
                 statusGroup.conditions)),
            last_modified=frozenset((timestamp_filter_pf.from_proto(timestamp) for timestamp in last_modified))
        )
        return replace(self, search_filter=search_filter)

    def extract_graph_from_text(self, task: TaskFiller[Any]) -> Kg:
        file_reader = required(required(self.file_reader_builder, "file reader builder")(), "file reader")
        task.enqueue_log(TaskLog.create("ExtractionStarted", "KG Extraction started"), delta_step=0.1)
        kg = extract_kg_from_doc(
            doc=file_reader,
            max_bytes=MAX_FILE_BYTES,
            max_tokens=get_or_else(self.req_options.llm_max_output_tokens, lambda: MAX_OUTPUT_TOKENS),
            aws=self.req_aws,
            task_filler=task,
            llm_model=self.req_options.llm_model,
            llm_thinking=bool(self.req_options.kg_extraction_thinking),
            language=self.req_options.language,
            additional_prompt_vars=self.req_options.additional_prompt_vars,
            prompts_folder=self.req_options.prompts_folder
        )
        task.enqueue_log(TaskLog.create("ExtractionFinished", "KG Extraction finished"), delta_step=0.9)
        return kg

    def extract_relations(self, task: TaskFiller[Any], kg: Kg) -> Kg:
        logger = CmLogger("KgRelationsExtraction", True)
        logger.info("KG relations extraction started")
        task.enqueue_log(TaskLog.create("KgRelationsExtractionStarted",
                                        "KG relations extraction started."),
                         delta_step=0.1)
        relations_extractor = RelationsExtractor(
            name="kg-relations-extraction",
            kg=kg,
            context=Kg(entities=[], relations=[]),
            file_reader_builder=self.req_file_reader_builder,
            max_bytes=MAX_FILE_BYTES,
            max_tokens=get_or_else(self.req_options.llm_max_output_tokens, lambda: MAX_OUTPUT_TOKENS),
            aws=self.req_aws,
            logger=logger,
            llm_model=self.req_options.llm_model,
            data_service=self.req_data_service,
            search_filter=self.req_search_filter,
            task_filler=task,
            thinking=bool(self.req_options.relation_extraction_thinking),
            kg_describer_cache=self.kg_describer_cache,
            language=self.req_options.language,
            additional_prompt_vars=self.req_options.additional_prompt_vars,
            prompts_folder=self.req_options.prompts_folder
        )
        kg2 = relations_extractor.run_relations_extraction_and_update_kg()
        task.enqueue_log(
            TaskLog.create(f"KgRelationsExtractionFinished",
                           f"KG relations extraction finished."),
            delta_step=0.9)
        return kg2

    def extract_same_as_mapping(self, task: TaskFiller[Any], kg: Kg, graph_id: Optional[str] = None,
                                resources_to_map: Optional[Iterable[KgId]] = None, top_k_candidates: int = 1,
                                multi_mapping: bool = False, final_score_threshold: float = 0.0,
                                score_filter: Optional[ScoreFilterThresholds] = None) -> dict[
        KgId, list[KgMappedResource]]:
        llm_mapping = bool(self.req_options.mapping_llm)
        llm_mapping_options: Optional[LlmMappingOptions] = None
        if llm_mapping:
            llm_mapping_options = LlmMappingOptions(
                llm_model=self.req_options.mapping_llm_model,
                llm_max_tokens=get_or_else(self.req_options.llm_max_output_tokens, lambda: MAX_OUTPUT_TOKENS),
                reasoning=bool(self.req_options.mapping_llm_reasoning),
                thinking=bool(self.req_options.mapping_llm_thinking)
            )
        logger = CmLogger("KgMapper", True)
        logger.info("Mapping resources started")
        step_coef = 1 if llm_mapping_options else 2
        task.enqueue_log(TaskLog.create("MappingStarted", "Mapping started."), delta_step=0.1 * step_coef)
        graph_index = GraphIndex(kg, graph_id=graph_id)
        mapper = KgMapper(
            graph_index,
            get_or_else(resources_to_map, lambda: []),
            self.req_search_filter,
            self.req_os,
            self.req_data_service,
            self.req_embedding_model,
            self.bag_of_embeddings
        )
        how_long(mapper.fit_embeddings_with_source, "fit embeddings for source graph", logger)
        task.enqueue_log(TaskLog.create("MappingEmbeddingsCreated", "Embeddings for source graph created."),
                         delta_step=0.1 * step_coef)
        how_long(mapper.fit_candidates_with_similar_labels, "fit candidates with similar labels", logger)
        embedding_floor = embedding_candidates_floor(score_filter)
        logger.info("Embedding candidates similarity floor", f"[{embedding_floor}]")
        how_long(lambda: mapper.fit_candidates_with_similar_embeddings(embedding_floor),
                 "fit candidates with similar embeddings", logger)
        task.enqueue_log(TaskLog.create("MappingCandidatesFound", "Candidates for mappings found."),
                         delta_step=0.1 * step_coef)
        how_long(mapper.fit_graph_for_candidates, "fit graphs for candidates", logger)
        task.enqueue_log(
            TaskLog.create("MappingCandidatesDescribed", "All candidates with their related concepts were described."),
            delta_step=0.1 * step_coef)
        how_long(mapper.fit_embeddings_with_candidate_graph_resources,
                 "fit embeddings for resources in candidate graphs", logger)
        how_long(mapper.fit_candidates_index_for_fast_knn, "fit candidates index for fast knn", logger)
        how_long(mapper.fit_scores_for_candidates_resource, "fit scores", logger)
        task.enqueue_partial_result(
            PartialResult.create("commonMappingPreFilterResult", mapper.get_mapped_resource_list(), MappingsPreFilterJsonWriter()))
        # With LLM confirmation, an existing concept is offered to every entity that has it among its best
        # candidates, and the LLM's scores decide which single entity keeps it. Choosing before the LLM by the
        # heuristic score can hand a concept to a merely related entity and withhold it from the equivalent one.
        decide_after_llm = llm_mapping_options is not None and not multi_mapping
        common_mappings = mapper.get_final_mappings(multi_mapping or decide_after_llm, top_k_candidates,
                                                    score_filter)
        task.enqueue_partial_result(
            PartialResult.create("commonMappingResult", common_mappings, MappingsJsonWriter(False)))
        task.enqueue_log(TaskLog.create("MappingFinished", "Mapping finished."), delta_step=0.1 * step_coef)
        if llm_mapping_options:
            task.enqueue_log(TaskLog.create("LlmMappingStarted", "LLM mapping started."))
            llm_mapper = KgMapperLlm(kg_mapper=mapper, aws=self.req_aws, max_tokens=llm_mapping_options.llm_max_tokens,
                                     llm_model=llm_mapping_options.llm_model, reasoning=llm_mapping_options.reasoning,
                                     thinking=llm_mapping_options.thinking, task_filler=task,
                                     logger=logger, file_reader_builder=(lambda: None), max_bytes=MAX_FILE_BYTES,
                                     language=None, additional_prompt_vars=self.req_options.additional_prompt_vars,
                                     prompts_folder=self.req_options.prompts_folder,
                                     name="kg-mapping")
            llm_mappings = how_long(lambda: llm_mapper.run_entity_linking(kg, common_mappings), "llm mappings", logger)
            task.enqueue_partial_result(
                PartialResult.create("llmMappingResult", llm_mappings, MappingsJsonWriter(True)))
            task.enqueue_log(TaskLog.create("LlmMappingFinished", "LLM mapping finished."), delta_step=0.5)
            for entity, entity_mappings in llm_mappings.items():
                h = [(score, mapped_resource.score(KgMappedResourceNormalScore, lambda x: x.score), mapped_resource)
                     for mapped_resource in entity_mappings
                     if (score := mapped_resource.score(KgMappedResourceLlmScore,
                                                        lambda x: x.score)) >= final_score_threshold]
                h.sort(key=lambda x: (x[0], x[1]), reverse=True)
                llm_mappings[entity] = [mapped_resource for _, _, mapped_resource in h]
            if decide_after_llm:
                llm_mappings = self.one_entity_per_concept(llm_mappings)
            return llm_mappings
        if final_score_threshold > 0.0:
            for entity, entity_mappings in common_mappings.items():
                h = [mapped_resource for mapped_resource in entity_mappings
                     if mapped_resource.score(KgMappedResourceNormalScore, lambda x: x.score) >= final_score_threshold]
                common_mappings[entity] = h
        return common_mappings

    @staticmethod
    def one_entity_per_concept(mappings: dict[KgId, list[KgMappedResource]]) -> dict[KgId, list[KgMappedResource]]:
        """
        Keeps each existing concept for one entity at most, and one concept per entity. Confirmed pairs are
        taken from the highest LLM score down (then the heuristic score), so an entity whose best concept went
        to another entity falls back to its next confirmed one.
        """
        ranked = sorted(
            ((mapped.score(KgMappedResourceLlmScore, lambda x: x.score),
              mapped.score(KgMappedResourceNormalScore, lambda x: x.score), entity, mapped)
             for entity, entity_mappings in mappings.items() for mapped in entity_mappings),
            key=lambda x: (x[0], x[1]), reverse=True)
        taken: set[str] = set()
        result: dict[KgId, list[KgMappedResource]] = {entity: [] for entity in mappings}
        for _, _, entity, mapped in ranked:
            if not result[entity] and mapped.uri not in taken:
                result[entity].append(mapped)
                taken.add(mapped.uri)
        return result

    @staticmethod
    def apply_mappings_to_kg(kg: Kg, mappings: dict[KgId, list[KgMappedResource]]) -> Kg:
        mapped_entities: dict[KgId, KgEntity] = {}
        for entity in kg.entities:
            entity_mappings = mappings.get(entity.id, [])
            if entity_mappings:
                mapped_entities[entity.id] = replace(entity, id=KgIdUri(entity_mappings[0].uri))
        return Kg(entities=[mapped_entities.get(entity.id, entity) for entity in kg.entities],
                  relations=[replace(r,
                                     source=mapped_entities.get(r.source.id, r.source),
                                     target=mapped_entities.get(r.target.id, r.target))
                             for r in kg.relations])

    def extract_relations_with_context_from_kg(self, task: TaskFiller[Any], kg: Kg) -> Kg:
        logger = CmLogger("KgRelationsExtractionWithContext", True)
        logger.info("KG relations extraction with context started")
        task.enqueue_log(TaskLog.create("KgRelationsExtractionWithContextStarted",
                                        "KG relations extraction with context started."),
                         delta_step=0.1)
        context_fetcher = KgContextFetcher(
            kg=kg,
            search_filter=self.req_search_filter,
            data_service=self.req_data_service,
            bag_of_embeddings=self.bag_of_embeddings,
            os=self.req_os,
            embedding_model=self.req_embedding_model
        )
        how_long(context_fetcher.fit_embeddings_from_source_kg, "fit embeddings from source KG", logger)
        task.enqueue_log(
            TaskLog.create("KgRelationsExtractionWithContextEmbeddingsCreated",
                           "Embeddings for extracted KG created."),
            delta_step=0.1)
        how_long(context_fetcher.fit_similar_entities_by_embeddings, "fit similar entities by embeddings", logger)
        task.enqueue_log(TaskLog.create("KgRelationsExtractionWithContextFoundContext",
                                        f"We found context for KG extraction. Number of entities: {context_fetcher.context_length}."),
                         delta_step=0.1)
        context_fetcher.fit_top_k_context_entities(100)
        how_long(context_fetcher.fit_context_with_descriptions, "fit context with descriptions", logger)
        context = context_fetcher.get_context_as_list()
        task.enqueue_log(
            TaskLog.create("KgRelationsExtractionWithContextDescribedContext", "Context has been described."),
            delta_step=0.2)
        logger.info(f"Relations extraction with context with size {len(context)}")
        if not context:
            task.enqueue_log(
                TaskLog.create(f"KgRelationsExtractionWithContextFinished",
                               f"No context has been found. Relations extraction with context skipped."),
                delta_step=0.5)
            return kg
        relations_extractor = RelationsExtractor(
            name="kg-relations-extraction",
            kg=kg,
            context=Kg(entities=context, relations=[]),
            file_reader_builder=self.req_file_reader_builder,
            max_bytes=MAX_FILE_BYTES,
            max_tokens=get_or_else(self.req_options.llm_max_output_tokens, lambda: MAX_OUTPUT_TOKENS),
            aws=self.req_aws,
            logger=logger,
            llm_model=self.req_options.llm_model,
            data_service=self.req_data_service,
            search_filter=self.req_search_filter,
            task_filler=task,
            thinking=bool(self.req_options.relation_extraction_with_context_thinking),
            kg_describer_cache=self.kg_describer_cache,
            language=self.req_options.language,
            additional_prompt_vars=self.req_options.additional_prompt_vars,
            prompts_folder=self.req_options.prompts_folder
        )
        kg2 = relations_extractor.run_relations_extraction_and_update_kg()
        task.enqueue_log(
            TaskLog.create(f"KgRelationsExtractionWithContextFinished",
                           f"New KG has been extracted regarding context."),
            delta_step=0.5)
        return kg2

    def extract_status_from_kg(self, task: TaskFiller[Any], kg: Kg):
        status_extractor = StatusExtractor(
            name="status-extraction",
            kg=kg,
            file_reader_builder=self.req_file_reader_builder,
            max_bytes=MAX_FILE_BYTES,
            max_tokens=get_or_else(self.req_options.llm_max_output_tokens, lambda: MAX_OUTPUT_TOKENS),
            aws=self.req_aws,
            logger=CmLogger("StatusExtraction", with_task_id=True),
            llm_model=self.req_options.llm_model,
            task_filler=task,
            data_service=self.req_data_service,
            search_filter=self.req_search_filter,
            reasoning=bool(self.req_options.status_extraction_reasoning),
            thinking=bool(self.req_options.status_extraction_thinking),
            kg_describer_cache=self.kg_describer_cache,
            language=None,
            additional_prompt_vars=self.req_options.additional_prompt_vars,
            prompts_folder=self.req_options.prompts_folder
        )
        task.enqueue_log(TaskLog.create("StatusExtractionStarted", "Status extraction started"),
                         delta_step=0.1)
        kg = status_extractor.run_status_extraction_and_update_kg()
        task.enqueue_log(TaskLog.create("StatusExtractionFinished", "Status extraction finished"),
                         delta_step=0.9)
        return kg

    def extract_summary_from_mapped_resources(self, task: TaskFiller[Any], kg: Kg) -> Kg:
        summary_extractor = SummaryExtractor(
            name="summary-extraction",
            kg=kg,
            max_tokens=get_or_else(self.req_options.llm_max_output_tokens, lambda: MAX_OUTPUT_TOKENS),
            aws=self.req_aws,
            logger=CmLogger("SummaryExtraction", with_task_id=True),
            llm_model=self.req_options.llm_model,
            task_filler=task,
            data_service=self.req_data_service,
            search_filter=self.req_search_filter,
            thinking=bool(self.req_options.summary_extraction_thinking),
            kg_describer_cache=self.kg_describer_cache,
            language=self.req_options.language,
            max_bytes=MAX_FILE_BYTES,
            file_reader_builder=(lambda: None),
            additional_prompt_vars=self.req_options.additional_prompt_vars,
            prompts_folder=self.req_options.prompts_folder
        )
        task.enqueue_log(TaskLog.create("SummaryExtractionStarted", "Summary extraction started"),
                         delta_step=0.1)
        kg = summary_extractor.run_summary_extraction_and_update_kg()
        task.enqueue_log(TaskLog.create("SummaryExtractionFinished", "Summary extraction finished"),
                         delta_step=0.9)
        return kg

    def extract_document_summary(self, task: TaskFiller[Any]) -> str:
        doc_summary_extractor = DocumentSummaryExtractor(
            name="doc-summary-extraction",
            max_tokens=get_or_else(self.req_options.llm_max_output_tokens, lambda: MAX_OUTPUT_TOKENS),
            aws=self.req_aws,
            logger=CmLogger("DocumentSummaryExtraction", with_task_id=True),
            llm_model=self.req_options.llm_model,
            task_filler=task,
            thinking=bool(self.req_options.doc_summary_extraction_thinking),
            language=self.req_options.language,
            max_bytes=MAX_FILE_BYTES,
            file_reader_builder=self.req_file_reader_builder,
            summary_length=get_or_else(self.req_options.doc_summary_extraction_length, lambda: 200),
            additional_prompt_vars=self.req_options.additional_prompt_vars,
            prompts_folder=self.req_options.prompts_folder
        )
        task.enqueue_log(TaskLog.create("DocSummaryExtractionStarted", "Document summary extraction started"),
                         delta_step=0.1)
        summary = doc_summary_extractor.run_document_summary_extraction()
        task.enqueue_log(TaskLog.create("DocSummaryExtractionFinished", "Document summary extraction finished"),
                         delta_step=0.9)
        return summary
