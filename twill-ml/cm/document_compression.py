import os
from typing import Any, Iterator, Sequence

from cm.aws import Aws, LlmModel, LlmOperation
from cm.core import CmLogger, FileReader, template
from cm.doc2kg import bytes_to_base64, read_file
from cm.options import MlOptions
from cm.prompt_files import prompt_file_path


PDF_MIME_TYPE = "application/pdf"
DEFAULT_CHUNK_MAX_BYTES = 500_000


class InvalidCompressionSourceError(ValueError):
    pass


class CompressionSourceNotFoundError(FileNotFoundError):
    pass


class CompressionSourceTooLargeError(ValueError):
    pass


def _validate_pdf_key(s3_file: str) -> None:
    if not s3_file.strip():
        raise InvalidCompressionSourceError("s3_file must not be empty")
    if os.path.splitext(s3_file)[1].lower() != ".pdf":
        raise InvalidCompressionSourceError("s3_file must reference a PDF document")


def _read_pdf(doc: FileReader, max_bytes: int) -> bytes:
    try:
        return read_file(doc, max_bytes)
    except ValueError as error:
        raise CompressionSourceTooLargeError(str(error)) from error


def _compression_settings(options: MlOptions, max_output_tokens: int, aws: Aws) -> tuple[Any, int]:
    if max_output_tokens <= 0:
        raise ValueError("maxOutputTokens must be greater than zero")

    llm_model = options.llm_model or aws.llm_model
    if llm_model.is_openai or llm_model.is_litellm:
        target_ratio = 0.8 if llm_model is LlmModel.GPT_SOL else 0.9
    else:
        target_ratio = 0.8 if llm_model.thinking_mode == "adaptive" else 0.9
    return llm_model, max(1, int(max_output_tokens * target_ratio))


def _create_prompt(file_name: str, options: MlOptions, max_output_tokens: int, target_output_tokens: int,
                   default_language: str) -> str:
    language = options.language or default_language
    prompt_variables: dict[str, Any] = {
        **options.additional_prompt_vars,
        "language": language,
        "target_output_tokens": target_output_tokens,
        "max_output_tokens": max_output_tokens,
    }
    return template(
        prompt_file_path(file_name, options.prompts_folder),
        **prompt_variables,
    )


def _frame_document_parts(parts: Sequence[tuple[int, str]]) -> str:
    return "\n\n".join(
        f"--- START DOCUMENT PART {document_index} ---\n"
        f"{text}\n"
        f"--- END DOCUMENT PART {document_index} ---"
        for document_index, text in parts
    )


def compress_s3_pdf(s3_file: str, bucket: str, max_bytes: int, max_output_tokens: int,
                    options: MlOptions, aws: Aws) -> str:
    _validate_pdf_key(s3_file)
    if max_output_tokens <= 0:
        raise ValueError("maxOutputTokens must be greater than zero")

    doc = aws.get_s3_object(s3_file, bucket)
    if doc is None:
        raise CompressionSourceNotFoundError(f"S3 object not found: {s3_file}")

    logger = CmLogger("DocumentCompressor", True)
    logger.info("Document compression started", s3_file)
    pdf_data = _read_pdf(doc, max_bytes)
    if not pdf_data:
        raise InvalidCompressionSourceError("PDF document must not be empty")
    llm_model, target_output_tokens = _compression_settings(options, max_output_tokens, aws)
    if llm_model.is_openai or llm_model.is_litellm:
        thinking_mode = llm_model.reasoning_effort(False)
    else:
        thinking_mode = llm_model.thinking_mode
    logger.info(
        "Document compression token budget",
        f"thinking_mode={thinking_mode}",
        f"target_output_tokens={target_output_tokens}",
        f"max_output_tokens={max_output_tokens}",
    )
    prompt = _create_prompt(
        "compress.txt",
        options,
        max_output_tokens,
        target_output_tokens,
        "the same language as the main language of the document text",
    )
    messages = [
        {
            "role": "user",
            "content": [
                {
                    "type": "document",
                    "source": {
                        "type": "base64",
                        "media_type": PDF_MIME_TYPE,
                        "data": bytes_to_base64(pdf_data),
                    },
                },
                {
                    "type": "text",
                    "text": prompt,
                },
            ],
        }
    ]
    result = aws.invoke_model(
        messages=messages,
        max_tokens=max_output_tokens,
        model=llm_model,
        logger=logger,
        thinking=False,
        operation=LlmOperation.DOCUMENT_COMPRESSION,
    )
    logger.info("Document compression finished", s3_file)
    return result


def merge_texts_and_compress(parts: Sequence[tuple[int, str]], max_output_tokens: int,
                             options: MlOptions, aws: Aws) -> str:
    if max_output_tokens <= 0:
        raise InvalidCompressionSourceError("maxOutputTokens must be greater than zero")
    if not parts or not any(text.strip() for _, text in parts):
        raise InvalidCompressionSourceError("Merged source text must not be empty")

    logger = CmLogger("TextMergeCompressor", True)
    logger.info("Text merge and compression started", f"parts={len(parts)}")
    llm_model, target_output_tokens = _compression_settings(options, max_output_tokens, aws)
    if llm_model.is_openai or llm_model.is_litellm:
        thinking_mode = llm_model.reasoning_effort(False)
    else:
        thinking_mode = llm_model.thinking_mode
    logger.info(
        "Text merge and compression token budget",
        f"thinking_mode={thinking_mode}",
        f"target_output_tokens={target_output_tokens}",
        f"max_output_tokens={max_output_tokens}",
    )
    source = _frame_document_parts(parts)
    prompt = _create_prompt(
        "merge-and-compress.txt",
        options,
        max_output_tokens,
        target_output_tokens,
        "the same language as the main language represented by the source parts",
    )
    messages = [
        {
            "role": "user",
            "content": [
                {
                    "type": "text",
                    "text": source,
                },
                {
                    "type": "text",
                    "text": prompt,
                },
            ],
        }
    ]
    result = aws.invoke_model(
        messages=messages,
        max_tokens=max_output_tokens,
        model=llm_model,
        logger=logger,
        thinking=False,
        operation=LlmOperation.MERGE_AND_COMPRESSION,
    )
    logger.info("Text merge and compression finished", f"parts={len(parts)}")
    return result


def split_utf8_chunks(text: str, max_bytes: int = DEFAULT_CHUNK_MAX_BYTES) -> Iterator[bytes]:
    if max_bytes <= 0:
        raise ValueError("max_bytes must be greater than zero")

    character_block_size = max(1, max_bytes // 4)
    chunk = bytearray()
    for offset in range(0, len(text), character_block_size):
        encoded_block = text[offset:offset + character_block_size].encode("utf-8")
        if len(encoded_block) > max_bytes:
            raise ValueError("max_bytes is too small for the next UTF-8 character")

        if chunk and len(chunk) + len(encoded_block) > max_bytes:
            yield bytes(chunk)
            chunk.clear()
        chunk.extend(encoded_block)

    if chunk:
        yield bytes(chunk)
