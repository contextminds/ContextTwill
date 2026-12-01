import base64
import os
from typing import Optional, Any, Self, Tuple

from cm.aws import Aws, LlmModel, LlmOperation
from cm.core import FileReader, how_long, CmLogger, template, get_or_else
from cm.json_formats import literalJsonWriter, KgJsonWriter, JsValueObj
from cm.models import Kg, KgEntity, KgIdNumber, KgEntityMetadata, KgEntityMetadataRawValue, KgEntityMetadataValue, KgNote
from cm.parser import LlmResultParser, parse_llm_result
from cm.prompt_files import prompt_file_path
from cm.task_manager import TaskFiller, PartialResult


def bytes_to_base64(data: bytes | bytearray):
    return base64.b64encode(data).decode('utf-8')


def read_file(doc: FileReader, max_bytes: int) -> bytes:
    try:
        data = bytearray()
        chunk_size = 1_000_000  # 1MB

        while len(data) < max_bytes:
            read_size = min(chunk_size, max_bytes - len(data))
            chunk = doc.read(read_size)
            if not chunk:
                # EOF, we are good
                return data
            data.extend(chunk)

        # If we are here, len(data) == max_bytes.
        # We need to check if there is more data in the file.
        one_more_byte = doc.read(1)
        if one_more_byte:
            raise ValueError(f"File content is larger than max_bytes ({max_bytes})")

        return data
    finally:
        doc.close()


mime_types = {
    ".pdf": "application/pdf",
    ".txt": "text/plain",
    ".md": "text/markdown",
}

Topic = "topic"
Keyword = "keyword"
Question = "question"
Heading = "heading"
Article = "article"
Map = "map"
Bubble = "bubble"
StickyNote = "stickyNote"
ContentStyle = "contentStyle"
Task = "task"
Entity = "entity"
Event = "event"
Fact = "fact"
Problem = "problem"
Decision = "decision"
Claim = "claim"
Proposal = "proposal"
Section = "section"

stags_mappings: dict[str, str] = {
    "named entity": "entity"
}

reversed_stags_mappings = {v: k for k, v in stags_mappings.items()}

def extract_mimetype(file_name: str) -> str:
    """
    Extracts the MIME type from the file name based on its extension.

    Supported formats: pdf, txt, md.

    :param file_name: The name of the file.
    :return: The corresponding MIME type as a string.
    :raises ValueError: If the file extension is not supported.
    """
    _, ext = os.path.splitext(file_name)
    ext_lower = ext.lower()

    if ext_lower in mime_types:
        return mime_types[ext_lower]
    else:
        raise ValueError(f"Unsupported file type: '{ext}'. Supported types are: {list(mime_types.keys())}")


def parse_kg_entity_metadata_from_json(stag: str, metadata: dict[str, Any]) -> KgEntityMetadata:
    def parse_metadata_value(_v: Any) -> Optional[KgEntityMetadataRawValue]:
        if isinstance(_v, (str, bool, int, float)):
            return _v
        return None

    def parse_id(_v: Any) -> Optional[KgIdNumber]:
        if isinstance(_v, int) and not isinstance(_v, bool):
            return KgIdNumber(_v)
        return None

    final_metadata: KgEntityMetadata = {}
    id_keys: set[tuple[str, str]] = {
        ("answer", Question),
        ("resolvedBy", Question),
        ("assignedTo", Task)
    }
    for k, v in metadata.items():
        if (k, stag) in id_keys:
            _id = parse_id(v)
            if _id:
                final_metadata[k] = KgEntityMetadataValue.from_value(_id)
        else:
            _value = parse_metadata_value(v)
            if _value is not None and not (isinstance(_value, str) and not _value):
                final_metadata[k] = KgEntityMetadataValue.from_value(_value)
    return final_metadata


class KgExtractorParser(LlmResultParser[Kg]):
    def __init__(self, logger: CmLogger):
        self._entity_map: dict[int, KgEntity] = {}
        self._logger = logger

    def parse_json_object(self, json_object: dict[str, JsValueObj]) -> Self:
        if not isinstance(json_object, dict):
            self.logger.error(f"Line is not a valid JSON object: {json_object}")
            return self
        entity_id = KgIdNumber(int(json_object["id"]))
        entity_type = str(json_object.get("type") or "").strip()
        entity_stag = stags_mappings.get(entity_type, entity_type) if entity_type else Topic
        metadata = json_object.get("metadata")
        if not isinstance(metadata, dict):
            metadata = {}
        entity: KgEntity = KgEntity(
            id=entity_id,
            name=[str(json_object["label"])],
            stags=[entity_stag],
            tags=[],
            desc=[KgNote.from_text(str(json_object["desc"]))],
            metadata=parse_kg_entity_metadata_from_json(entity_stag, metadata)
        )
        self._entity_map[entity_id.number] = entity
        return self

    @property
    def logger(self) -> CmLogger:
        return self._logger

    def build(self) -> Tuple[Kg, int]:
        return Kg(list(self._entity_map.values()), []), len(self._entity_map)


def parse_kg_from_ndjson(ndjson_response: str, logger: CmLogger) -> Kg:
    return parse_llm_result(ndjson_response, KgExtractorParser(logger), True)


def get_user_prompt_text(language: str, additional_prompt_vars: dict[str, str],
                         prompts_folder: Optional[str] = None) -> str:
    instructions = template(prompt_file_path("kg-extraction.txt", prompts_folder), language=language,
                            **additional_prompt_vars)
    # if context_kg:
    #     return template(
    #         "prompts/kg-extraction-with-context.txt",
    #         kb=json.dumps(context_kg, ensure_ascii=False),
    #         instructions=instructions,
    #         **additional_prompt_vars
    #     )
    return instructions


def create_message_from_doc(doc: FileReader, max_bytes: int, logger: Optional[CmLogger]) -> dict[str, Any]:
    mimetype = extract_mimetype(doc.file_name)
    if mimetype in {"text/plain", "text/markdown"}:
        text_content = read_file(doc, max_bytes).decode("utf-8")
        return {"type": "text", "text": f"\n\nAttached document content:\n{text_content}"}
    elif mimetype == "application/pdf":
        base64data = how_long(lambda: bytes_to_base64(read_file(doc, max_bytes)), "Download and convert PDF to base64",
                              logger)
        return {
            "type": "document",
            "source": {
                "type": "base64",
                "media_type": mimetype,
                "data": base64data,
            },
        }
    else:
        raise ValueError(f"Unsupported format: {mimetype}")


def extract_kg_from_doc(doc: FileReader, max_bytes: int, max_tokens: int, aws: Aws,
                        task_filler: Optional[TaskFiller] = None,
                        llm_model: Optional[LlmModel] = None, llm_thinking: bool = False,
                        language: Optional[str] = None,
                        additional_prompt_vars: Optional[dict[str, str]] = None,
                        prompts_folder: Optional[str] = None) -> Kg:
    logger = CmLogger("KgExtractor", True)
    logger.info("Extracting knowledge graph from document started", doc.file_name)
    language_param = language if language else "the same language as the main language of the document text"
    prompt = get_user_prompt_text(language_param, get_or_else(additional_prompt_vars, lambda: {}), prompts_folder)
    messages = [
        {
            "role": "user",
            "content": [
                {
                    "type": "text",
                    "text": prompt,
                }
            ],
        }
    ]
    messages[0]["content"].append(create_message_from_doc(doc, max_bytes, logger))
    if task_filler:
        task_filler.enqueue_partial_result(
            PartialResult.create(f"kgExtractionPrompt", prompt, literalJsonWriter))
    response = how_long(
        lambda: aws.invoke_model(messages=messages, max_tokens=max_tokens, model=llm_model, logger=logger,
                                 thinking=llm_thinking, operation=LlmOperation.KG_EXTRACTION),
        "Extract knowledge graph with LLM", logger)
    if task_filler:
        task_filler.enqueue_partial_result(
            PartialResult.create(f"kgExtractionResponse", response, literalJsonWriter))
    kg = how_long(lambda: parse_kg_from_ndjson(response, logger), "Parse knowledge graph from NDJSON", logger)
    if task_filler:
        task_filler.enqueue_partial_result(
            PartialResult.create(f"kgExtractionParsedResult", kg, KgJsonWriter()))
    return kg
