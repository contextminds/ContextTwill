import os
import sys

sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), 'generated_grpc'))

from cm.task_manager import TaskManager, TaskType, TaskFiller, EmptyTaskFiller, SuccessfulResult, ErrorResult

import codecs
import ctypes
import gc
import signal
import threading
import time
import traceback
from concurrent.futures import ThreadPoolExecutor
from dataclasses import dataclass
from typing import Iterator, Optional, cast

import psutil
from google.protobuf.empty_pb2 import Empty

import grpc
from cm.aws import Aws
from cm.cm_data import CmDataService
from cm.core import CmLogger, get_or_else, View, required
from cm.document_compression import CompressionSourceNotFoundError, CompressionSourceTooLargeError, \
    InvalidCompressionSourceError, compress_s3_pdf, merge_texts_and_compress, split_utf8_chunks
from cm.embeddings import EmbeddingFetcher, EmbeddingModel, doc_to_embeddings
from cm.kg_mapper import ScoreFilterThresholds
from cm.opensearch import CmOpenSearch, EmbEntity, SearchedEmbEntity
from cm.options import MlOptions
from cm.proto_formats import ListEmbEntityPF, KgPF, KgIdPF, TaskInfoPF, epoch_seconds_to_protobuf_timestamp
from grpc import StatusCode
from models.utils_pb2 import Error
from services import ml_pb2_grpc
from services.ml_pb2 import DeleteFolderRequest, DeleteWorkspaceRequest, DocToGraphRequest, \
    MapResourcesRequest, MapResourcesReply, ResourceMapping, DocToGraphReply, DocToGraphStatusRequest, \
    DocToGraphStatusReply, UpdateResourceRequest, UpdateResourceReply, GetSimilarResourcesRequest, \
    GetSimilarResourcesReply, SimilarResource, DocToGraphResult, CompressDocumentRequest, CompressDocumentReply, \
    MergeTextsAndCompressRequest


def _boolean_environment_value(name: str, default: bool = False) -> bool:
    value = os.environ.get(name)
    if value is None:
        return default
    normalized = value.strip().casefold()
    if normalized in {"1", "true", "yes", "on"}:
        return True
    if normalized in {"0", "false", "no", "off", ""}:
        return False
    raise ValueError(
        f"Environment variable {name} must be one of: 1, true, yes, on, 0, false, no, off"
    )

OPENSEARCH_HOSTNAME = str(os.environ.get('OPENSEARCH_HOSTNAME', "localhost"))
MAIN_S3_BUCKET_NAME = str(os.environ.get('MAIN_S3_BUCKET_NAME', "twill-files"))
AWS_REGION = str(os.environ.get('AWS_REGION', "eu-central-1"))
MAX_FILE_BYTES = int(os.environ.get('MAX_FILE_BYTES', 15_000_000))
MAX_OUTPUT_TOKENS = int(os.environ.get('MAX_OUTPUT_TOKENS', 12_000))
API_PORT = int(os.environ.get('API_PORT', 9905))
MAX_WORKERS = int(os.environ.get('MAX_WORKERS', 32))
DATASERVICE_HOSTNAME = str(os.environ.get('DATASERVICE_HOSTNAME', "localhost"))
DATASERVICE_PORT = int(os.environ.get('DATASERVICE_PORT', 9903))
LOCAL_TEST = _boolean_environment_value('LOCAL_TEST', False)
LLM_MOCK = _boolean_environment_value("LLM_MOCK", False)
S3_ENDPOINT = os.environ.get('S3_ENDPOINT')
S3_ACCESS_KEY_ID = os.environ.get('S3_ACCESS_KEY_ID')
S3_SECRET_ACCESS_KEY = os.environ.get('S3_SECRET_ACCESS_KEY')
MEMORY_LIMIT_MB = int(os.getenv("MEMORY_LIMIT_MB", 1024))


@dataclass
class DocToKgTaskType(TaskType[DocToGraphResult]):
    pass


class MlServiceServicer(ml_pb2_grpc.MlServiceServicer):
    _opensearch: Optional[CmOpenSearch]
    _embedding_model: Optional[EmbeddingModel]
    _aws: Optional[Aws]
    _data_service: Optional[CmDataService]
    _task_manager: TaskManager

    def __init__(self):
        self._opensearch = None
        self._embedding_model = None
        self._aws = None
        self._data_service = None
        self._lock = threading.Lock()
        self._task_manager = TaskManager(16)

    @property
    def data_service(self):
        with self._lock:
            if not self._data_service:
                self._data_service = CmDataService(DATASERVICE_HOSTNAME, DATASERVICE_PORT)
            return cast(CmDataService, self._data_service)

    @property
    def opensearch(self) -> CmOpenSearch:
        with self._lock:
            if not self._opensearch:
                self._opensearch = CmOpenSearch.from_hostname(OPENSEARCH_HOSTNAME, MAX_WORKERS)
            return cast(CmOpenSearch, self._opensearch)

    @property
    def embedding_model(self) -> EmbeddingModel:
        with self._lock:
            if not self._embedding_model:
                self._embedding_model = EmbeddingModel("sentence-transformers/paraphrase-multilingual-MiniLM-L12-v2")
            return cast(EmbeddingModel, self._embedding_model)

    @property
    def aws(self) -> Aws:
        with self._lock:
            if self._aws is None:
                self._aws = Aws(
                    region_name=AWS_REGION, local_test=LOCAL_TEST, force_llm_mock=LLM_MOCK,
                    s3_endpoint=S3_ENDPOINT, s3_access_key_id=S3_ACCESS_KEY_ID,
                    s3_secret_access_key=S3_SECRET_ACCESS_KEY,
                )
            return cast(Aws, self._aws)

    def close(self):
        if self._opensearch:
            self.opensearch.close()
        self._task_manager.close()

    def DeleteFolder(self, request: DeleteFolderRequest, context):
        self.opensearch.delete_folder_from_embedding_entities(request.folderId, request.workspaceId)
        return Empty()

    def DeleteWorkspace(self, request: DeleteWorkspaceRequest, context):
        self.opensearch.delete_workspace_from_embedding_entities(request.workspaceId)
        return Empty()

    def UpdateResource(self, request_iterator: Iterator[UpdateResourceRequest], context: grpc.ServicerContext):
        try:
            buffer: list[UpdateResourceRequest] = []
            for request in request_iterator:
                buffer.append(request)
            embedding_fetcher = EmbeddingFetcher(self.opensearch, self.embedding_model)
            model = ListEmbEntityPF(embedding_fetcher).from_proto(buffer)
            self.opensearch.put_embedding_entities(
                View.from_iterator(lambda: (x for x in model if isinstance(x, EmbEntity))))
            self.opensearch.delete_embedding_entities_by_uris(
                View.from_iterator(lambda: (x for x in model if isinstance(x, str))))
            return UpdateResourceReply(ok=Empty())
        except Exception as e:
            traceback.print_exc()
            for _ in request_iterator:
                pass
            return UpdateResourceReply(error=Error(code=StatusCode.INTERNAL.value[0], msg=str(e)))

    def GetSimilarResources(self, request: GetSimilarResourcesRequest, context) -> GetSimilarResourcesReply:
        from cm.ml_ops import MlOps
        ml_ops = MlOps().with_search_filter(
            user=request.user,
            permissions=request.permissions,
            scopes=request.scopes,
            tags=request.tags,
            statuses=request.statuses,
            last_modified=request.lastModified,
        )
        embeddings = doc_to_embeddings(request.text, 100, 21, 0.15, self.embedding_model)
        result: list[SearchedEmbEntity] = []
        if embeddings:
            result = self.opensearch.search_entities_by_embedding(
                embeddings=embeddings,
                limit=request.limit,
                not_graphs=[],
                similarity_threshold=0.25,
                search_filter=ml_ops.req_search_filter,
                collapsing=False,
                include_snippet=True
            )
        return GetSimilarResourcesReply(resources=[SimilarResource(
            resource_uri=ent.resource_uri,
            snippet=ent.snippet,
            similarity=ent.similarity,
            rrf_score=ent.rrf_score
        ) for ent in result])

    def DocToGraph(self, request: DocToGraphRequest, context: grpc.ServicerContext):
        from cm.ml_ops import MlOps
        ml_ops = (MlOps().with_services(self.aws, self.opensearch, required(self.data_service, "data service"),
                                        self.embedding_model)
                  .with_options(request.options)
                  .with_search_filter(request.user, request.permissions, request.scopes))
        match request.WhichOneof("source"):
            case "s3_file":
                ml_ops = ml_ops.with_file_reader_builder(s3_file=request.s3_file)
            case "text":
                ml_ops = ml_ops.with_file_reader_builder(text=request.text)

        def doc_to_graph_task(task: TaskFiller[DocToGraphResult]) -> DocToGraphResult:
            # ------- ENABLED STEPS --------
            relation_extraction_with_context_on = bool(ml_ops.req_options.relation_extraction_with_context)
            relation_extraction_on = True if ml_ops.req_options.relation_extraction is None else bool(
                ml_ops.req_options.relation_extraction)
            status_extraction_on = bool(ml_ops.req_options.status_extraction)
            summary_extraction_on = bool(ml_ops.req_options.summary_extraction)
            doc_summary_extraction_on = bool(ml_ops.req_options.doc_summary_extraction)
            mapping_on = request.mapping
            llm_mapping_on = bool(ml_ops.req_options.mapping_llm)
            task.total_steps = 1.0 + (1.0 if relation_extraction_with_context_on else 0.0) + (
                1.0 if mapping_on else 0.0) + (1.0 if status_extraction_on else 0.0) + (
                                   1.0 if relation_extraction_on else 0.0) + (1.0 if summary_extraction_on else 0.0) + (
                                   1.0 if doc_summary_extraction_on else 0.0)
            # Basic extraction
            kg = ml_ops.extract_graph_from_text(task)
            # Relation extraction
            if relation_extraction_on:
                kg = ml_ops.extract_relations(task, kg)
            # SamaAs mappings
            if mapping_on:
                mappings = ml_ops.extract_same_as_mapping(
                    task,
                    kg,
                    score_filter=ml_ops.req_options.mapping_score_filter(0.7, 0.7,
                                                                         0.7) if llm_mapping_on else ml_ops.req_options.mapping_score_filter(),
                    top_k_candidates=(
                        get_or_else(ml_ops.req_options.mapping_topk, lambda: 3) if llm_mapping_on else get_or_else(
                            ml_ops.req_options.mapping_topk, lambda: 1)),
                    final_score_threshold=(get_or_else(ml_ops.req_options.mapping_score_filter_llm,
                                                       lambda: 0.9) if llm_mapping_on else 0.0)
                )
                kg = ml_ops.apply_mappings_to_kg(kg, mappings)
            # Relation extraction with context
            if relation_extraction_with_context_on:
                kg = ml_ops.extract_relations_with_context_from_kg(
                    task,
                    kg
                )
            # Status extraction
            if status_extraction_on:
                kg = ml_ops.extract_status_from_kg(task, kg)
            # Summary extraction
            if summary_extraction_on:
                kg = ml_ops.extract_summary_from_mapped_resources(task, kg)
            # Document summary extraction
            doc_summary = ""
            if doc_summary_extraction_on:
                doc_summary = ml_ops.extract_document_summary(task)
            return DocToGraphResult(kg=KgPF().to_proto(kg), summary=doc_summary)

        task_id = self._task_manager.submit_task(DocToKgTaskType(), doc_to_graph_task)
        return DocToGraphReply(taskId=task_id)

    def DocToGraphStatus(self, request: DocToGraphStatusRequest, context: grpc.ServicerContext):
        task_snapshot = self._task_manager.get_task_info(DocToKgTaskType(), request.taskId)
        if task_snapshot is None:
            context.abort(grpc.StatusCode.NOT_FOUND, "Task not found")
        else:
            match task_snapshot.result:
                case SuccessfulResult(timestamp=timestamp, data=data):
                    return DocToGraphStatusReply(
                        taskInfo=TaskInfoPF().to_proto(task_snapshot),
                        # TaskManager supplies Unix epoch seconds; the response now uses protobuf Timestamp.
                        finishedAt=epoch_seconds_to_protobuf_timestamp(timestamp),
                        result=data
                    )
                case ErrorResult(msg=msg):
                    context.abort(grpc.StatusCode.INTERNAL, msg)
                case _:
                    return DocToGraphStatusReply(
                        taskInfo=TaskInfoPF().to_proto(task_snapshot),
                        result=None
                    )

    def MapResources(self, request: MapResourcesRequest, context):
        from cm.ml_ops import MlOps
        kg_id_pf = KgIdPF()
        kg = KgPF().from_proto(request.kg)
        ml_ops = (MlOps()
                  .with_options(request.options)
                  .with_services(self.aws, self.opensearch, required(self.data_service, "data service"),
                                 self.embedding_model)
                  .with_search_filter(request.user, request.permissions, request.scopes))
        llm_mapping = bool(ml_ops.req_options.mapping_llm)
        score_filter = ScoreFilterThresholds.disabled()
        if ml_ops.req_options.mapping_strictly:
            score_filter = None
        elif llm_mapping:
            score_filter = ml_ops.req_options.mapping_score_filter(0.7, 0.7, 0.7)
        mappings = ml_ops.extract_same_as_mapping(
            task=EmptyTaskFiller(),
            kg=kg,
            graph_id=request.graphId if request.graphId else None,
            resources_to_map=[kg_id_pf.from_proto(x) for x in request.resources],
            score_filter=score_filter,
            top_k_candidates=get_or_else(ml_ops.req_options.mapping_topk, lambda: 5),
            multi_mapping=True,
            final_score_threshold=(
                get_or_else(ml_ops.req_options.mapping_score_filter_llm, lambda: 0.8) if llm_mapping else get_or_else(
                    ml_ops.req_options.mapping_score_filter_llm, lambda: 0.7)),
        )
        return MapResourcesReply(mappedResources=[
            ResourceMapping(sourceId=kg_id_pf.to_proto(source), targetUri=target.uri, targetLabel=target.label)
            for source, targets in mappings.items()
            for target in targets
        ])

    def CompressDocument(self, request: CompressDocumentRequest,
                         context: grpc.ServicerContext) -> Iterator[CompressDocumentReply]:
        try:
            if request.maxOutputTokens <= 0:
                raise InvalidCompressionSourceError("maxOutputTokens must be greater than zero")

            compressed_document = compress_s3_pdf(
                s3_file=request.s3_file,
                bucket=MAIN_S3_BUCKET_NAME,
                max_bytes=MAX_FILE_BYTES,
                max_output_tokens=request.maxOutputTokens,
                options=MlOptions(request.options),
                aws=self.aws,
            )
        except InvalidCompressionSourceError as error:
            context.abort(grpc.StatusCode.INVALID_ARGUMENT, str(error))
        except CompressionSourceNotFoundError as error:
            context.abort(grpc.StatusCode.NOT_FOUND, str(error))
        except CompressionSourceTooLargeError as error:
            context.abort(grpc.StatusCode.RESOURCE_EXHAUSTED, str(error))
        except Exception as error:
            traceback.print_exc()
            context.abort(grpc.StatusCode.INTERNAL, str(error))

        for chunk_bytes in split_utf8_chunks(compressed_document):
            yield CompressDocumentReply(chunk=chunk_bytes)

    def MergeTextsAndCompress(self, request_iterator: Iterator[MergeTextsAndCompressRequest],
                              context: grpc.ServicerContext) -> Iterator[CompressDocumentReply]:
        try:
            try:
                first_request = next(request_iterator)
            except StopIteration as error:
                raise InvalidCompressionSourceError("Merge stream must start with a header") from error

            if first_request.WhichOneof("type") != "header":
                raise InvalidCompressionSourceError("Merge stream must start with a header")

            header = first_request.header
            if header.maxOutputTokens <= 0:
                raise InvalidCompressionSourceError("maxOutputTokens must be greater than zero")

            parts: list[tuple[int, str]] = []
            current_document_index: Optional[int] = None
            current_chunks: list[str] = []
            decoder: Optional[codecs.IncrementalDecoder] = None

            def decode_chunk(chunk: bytes, document_index: int, final: bool = False) -> str:
                if decoder is None:
                    raise RuntimeError("UTF-8 decoder is not initialized")
                try:
                    return decoder.decode(chunk, final=final)
                except UnicodeDecodeError as error2:
                    raise InvalidCompressionSourceError(
                        f"Invalid UTF-8 data for documentIndex {document_index}"
                    ) from error2

            for request in request_iterator:
                request_type = request.WhichOneof("type")
                if request_type == "header":
                    raise InvalidCompressionSourceError("Merge stream must contain exactly one leading header")
                if request_type != "body":
                    raise InvalidCompressionSourceError("Merge stream message must contain a body")

                body = request.body
                if body.documentIndex < 0:
                    raise InvalidCompressionSourceError("documentIndex must not be negative")
                if current_document_index is not None and body.documentIndex < current_document_index:
                    raise InvalidCompressionSourceError("documentIndex values must be non-decreasing")

                if current_document_index is None:
                    current_document_index = body.documentIndex
                    decoder = codecs.getincrementaldecoder("utf-8")(errors="strict")
                elif body.documentIndex > current_document_index:
                    final_text = decode_chunk(b"", current_document_index, final=True)
                    if final_text:
                        current_chunks.append(final_text)
                    parts.append((current_document_index, "".join(current_chunks)))
                    current_document_index = body.documentIndex
                    current_chunks = []
                    decoder = codecs.getincrementaldecoder("utf-8")(errors="strict")

                decoded_text = decode_chunk(body.chunk, current_document_index)
                if decoded_text:
                    current_chunks.append(decoded_text)

            if current_document_index is not None:
                final_text = decode_chunk(b"", current_document_index, final=True)
                if final_text:
                    current_chunks.append(final_text)
                parts.append((current_document_index, "".join(current_chunks)))
            if not parts or not any(text.strip() for _, text in parts):
                raise InvalidCompressionSourceError("Merged source text must not be empty")

            merged_document = merge_texts_and_compress(
                parts=parts,
                max_output_tokens=header.maxOutputTokens,
                options=MlOptions(header.options),
                aws=self.aws,
            )
        except InvalidCompressionSourceError as error:
            context.abort(grpc.StatusCode.INVALID_ARGUMENT, str(error))
        except Exception as error:
            traceback.print_exc()
            context.abort(grpc.StatusCode.INTERNAL, str(error))

        for chunk_bytes in split_utf8_chunks(merged_document):
            yield CompressDocumentReply(chunk=chunk_bytes)


def serve():
    server = grpc.server(ThreadPoolExecutor(max_workers=MAX_WORKERS), maximum_concurrent_rpcs=128)
    servicer = MlServiceServicer()
    ml_pb2_grpc.add_MlServiceServicer_to_server(servicer, server)
    server.add_insecure_port(f"[::]:{API_PORT}")

    def signal_handler(signum, _):
        print(f"⚠️ Received signal {signum}. Initiating graceful shutdown...")
        # wait 5 seconds to finish all RPC requests and then stop the server
        server.stop(5)

    signal.signal(signal.SIGINT, signal_handler)
    signal.signal(signal.SIGTERM, signal_handler)

    server.start()
    print(f"Server started, listening on :{API_PORT}")
    server.wait_for_termination()
    servicer.close()
    print("✅ Server stopped and cleanup complete.")


def start_memory_monitor():
    logger = CmLogger("MemoryMonitor")

    try:
        libc = ctypes.CDLL("libc.so.6")
    except OSError:
        libc = None

    def memory_watchdog(threshold_mb, check_interval=5):
        """
        Hlídá paměť. Pokud překročí threshold_mb, spustí GC a malloc_trim.
        Pokud se nepodaří uvolnit dostatek paměti, pokusí se o to znovu až po nárůstu o další definovaný threshold.
        """
        process = psutil.Process(os.getpid())
        logger.info(f"Starting Memory Watchdog. Threshold: {threshold_mb} MB")
        i: int = -1

        last_cleanup_memory_level = 0
        in_cooldown = False
        MIN_FREED_MB = 3.0
        COOLDOWN_GROWTH_MB = 50.0
        current_mb = 0.0

        while True:
            try:
                mem_info = process.memory_info()
                actual_current_mb = mem_info.rss / 1024 / 1024
                i += 1
                if i % 6 == 0:
                    if abs(actual_current_mb - current_mb) >= 5.0:
                        i = 0
                        current_mb = actual_current_mb
                        logger.info(f"Current memory usage: {actual_current_mb:.2f} MB")
                    else:
                        i = -1

                trigger_cleanup = False
                if actual_current_mb > threshold_mb:
                    if not in_cooldown:
                        trigger_cleanup = True
                    elif actual_current_mb > last_cleanup_memory_level + COOLDOWN_GROWTH_MB:
                        # logger.info(f"Memory grew by more than {COOLDOWN_GROWTH_MB} MB during cooldown. Triggering cleanup.")
                        trigger_cleanup = True

                if trigger_cleanup:
                    logger.warning(
                        f"Memory spike detected! Using {actual_current_mb:.2f} MB (Threshold: {threshold_mb} MB). Triggering cleanup...")
                    gc_start = time.time()
                    gc.collect()
                    if libc:
                        libc.malloc_trim(0)
                    new_mem_info = process.memory_info()
                    new_mb = new_mem_info.rss / 1024 / 1024
                    freed = actual_current_mb - new_mb
                    logger.info(
                        f"Cleanup finished in {time.time() - gc_start:.2f}s. Freed: {freed:.2f} MB. Current: {new_mb:.2f} MB")

                    if freed < MIN_FREED_MB:
                        # if not in_cooldown:
                        #     logger.warning(f"Freed less than {MIN_FREED_MB} MB. Entering cooldown period.")
                        in_cooldown = True
                        last_cleanup_memory_level = new_mb
                    else:
                        # if in_cooldown:
                        #     logger.info(f"Freed more than {MIN_FREED_MB} MB. Exiting cooldown period.")
                        in_cooldown = False

                if actual_current_mb < threshold_mb and in_cooldown:
                    # logger.info("Memory is below threshold. Exiting cooldown period.")
                    in_cooldown = False

            except Exception as e:
                logger.error(f"Error in memory watchdog: {e}")
            time.sleep(check_interval)

    watchdog_thread = threading.Thread(
        target=memory_watchdog,
        args=(int(MEMORY_LIMIT_MB * 0.8),),
        daemon=True
    )
    watchdog_thread.start()


if __name__ == "__main__":
    start_memory_monitor()
    serve()
