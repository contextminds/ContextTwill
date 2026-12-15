from __future__ import annotations

import json
import os
import threading
from enum import Enum
from typing import TYPE_CHECKING, Any, Literal, Optional, Protocol, cast
from urllib.parse import urlsplit

import boto3
from botocore.config import Config
from botocore.exceptions import ClientError

from cm.core import CmLogger, FileReader

if TYPE_CHECKING:
    from openai.types.responses import ResponseInputParam


class S3FileReader(FileReader):
    def __init__(self, s3_object_response, key: str):
        self._response = s3_object_response
        self._stream = self._response["Body"]
        self._key = key

    @property
    def file_name(self) -> str:
        return os.path.basename(self._key)

    def read(self, size: int) -> bytes:
        return self._stream.read(size)

    def close(self):
        self._stream.close()


class LlmModel(Enum):
    HAIKU = "haiku"
    SONNET = "sonnet"
    OPUS = "opus"
    GPT_SOL = "gpt_sol"
    GPT_LUNA = "gpt_luna"
    LITELLM_BASIC = "litellm_basic"
    LITELLM_PRO = "litellm_pro"
    MOCK = "mock"

    @property
    def is_openai(self) -> bool:
        return self in {LlmModel.GPT_SOL, LlmModel.GPT_LUNA}

    @property
    def is_litellm(self) -> bool:
        return self in {LlmModel.LITELLM_BASIC, LlmModel.LITELLM_PRO}

    def reasoning_effort(self, thinking: bool) -> Literal["high", "low", "none"]:
        if not (self.is_openai or self.is_litellm):
            raise ValueError("Reasoning effort requires a Responses model")
        if thinking:
            return "high"
        return "none" if self is LlmModel.GPT_LUNA else "low"

    @property
    def model_id(self) -> str:
        if self.is_litellm:
            configured = os.environ.get(f"{self.name}_MODEL_ID", "").strip()
            return configured or self.value.removeprefix("litellm_")
        if self is LlmModel.MOCK:
            raise ValueError("The MOCK model has no Bedrock model ID")
        env_name = f"BEDROCK_{self.name}_MODEL_ID"
        model_id = os.environ.get(env_name)
        if not model_id or not model_id.strip():
            raise ValueError(f"Missing required environment variable {env_name}")
        return model_id

    @property
    def thinking_mode(self) -> str:
        if self.is_openai or self.is_litellm:
            raise ValueError("Claude thinking modes do not apply to Responses models")
        if self is LlmModel.MOCK:
            return "none"
        env_name = f"BEDROCK_{self.name}_THINKING_MODE"
        default_mode = "extended" if self is LlmModel.HAIKU else "adaptive"
        mode = os.environ.get(env_name, default_mode).lower()
        if mode not in {"adaptive", "extended", "none"}:
            raise ValueError(f"{env_name} must be one of: adaptive, extended, none")
        return mode


class LlmOperation(Enum):
    KG_EXTRACTION = "kg_extraction"
    RELATION_EXTRACTION = "relation_extraction"
    CONTEXT_RELATION_EXTRACTION = "context_relation_extraction"
    LLM_MAPPING = "llm_mapping"
    STATUS_EXTRACTION = "status_extraction"
    ENTITY_SUMMARY_EXTRACTION = "entity_summary_extraction"
    DOCUMENT_SUMMARY_EXTRACTION = "document_summary_extraction"
    DOCUMENT_COMPRESSION = "document_compression"
    MERGE_AND_COMPRESSION = "merge_and_compression"


class LlmProvider(Protocol):
    def invoke_model(self, messages, max_tokens: int, model: LlmModel,
                     logger: Optional[CmLogger], thinking: bool,
                     operation: Optional[LlmOperation]) -> str:
        """Return answer text, which may be empty or whitespace-only."""
        ...


class BedrockLlmApi:
    def __init__(self, region_name: str, read_timeout: int = 900):
        self._runtime = boto3.client(
            service_name="bedrock-runtime",
            region_name=region_name,
            config=Config(read_timeout=read_timeout),
        )

    def invoke_model(self, messages, max_tokens: int, model: LlmModel,
                     logger: Optional[CmLogger], thinking: bool,
                     operation: Optional[LlmOperation]) -> str:
        model_id = model.model_id
        if logger:
            logger.info(
                "Invoking LLM model",
                model_id,
                f"operation={operation.value if operation else 'unspecified'}",
            )
        body = {
            "anthropic_version": "bedrock-2023-05-31",
            "messages": messages,
            "max_tokens": max_tokens,
        }
        thinking_mode = model.thinking_mode
        if thinking_mode == "adaptive":
            body["thinking"] = {"type": "adaptive"}
            body["output_config"] = {"effort": "medium" if thinking else "low"}
        elif thinking and thinking_mode == "extended":
            thinking_budget_tokens = min(4000, max_tokens - 1)
            if thinking_budget_tokens < 1024:
                raise ValueError("max_tokens must be greater than 1024 when extended thinking is enabled")
            body["thinking"] = {
                "type": "enabled",
                "budget_tokens": thinking_budget_tokens,
            }
        response = self._runtime.invoke_model(
            modelId=model_id,
            contentType="application/json",
            accept="application/json",
            body=json.dumps(body),
        )
        response_body = json.loads(response.get("body").read())
        if logger and response_body.get("usage"):
            logger.info("LLM token usage", json.dumps(response_body["usage"], ensure_ascii=False))
        if logger and response_body.get("stop_reason") == "max_tokens":
            logger.warning("LLM response reached max_tokens and may be truncated", str(max_tokens))
        return "".join(
            block.get("text", "")
            for block in response_body.get("content", [])
            if block.get("type") == "text"
        )

class ResponsesLlmApi:
    _label = "Responses"

    def _create_response(self, **request):
        return self._client.responses.create(**request)

    @staticmethod
    def _input(messages) -> list[dict[str, Any]]:
        if not isinstance(messages, (list, tuple)):
            raise ValueError("Responses messages must be a sequence of user messages")
        result: list[dict[str, Any]] = []
        for message in messages:
            if not isinstance(message, dict) or message.get("role") != "user":
                raise ValueError("Responses supports only user input messages")
            raw_content = message.get("content")
            content: list[dict[str, Any]] | tuple[dict[str, Any], ...]
            if isinstance(raw_content, str):
                content = [{"type": "text", "text": raw_content}]
            elif isinstance(raw_content, (list, tuple)):
                content = raw_content
            else:
                raise ValueError("Responses message content must be text or a block sequence")
            blocks: list[dict[str, str]] = []
            for block in content:
                if not isinstance(block, dict):
                    raise ValueError("Responses content blocks must be objects")
                if block.get("type") == "text" and isinstance(block.get("text"), str):
                    blocks.append({"type": "input_text", "text": block["text"]})
                elif block.get("type") == "document":
                    source = block.get("source")
                    if (not isinstance(source, dict) or source.get("type") != "base64"
                            or source.get("media_type") != "application/pdf"
                            or not isinstance(source.get("data"), str) or not source["data"]):
                        raise ValueError("Responses documents must contain base64 application/pdf data")
                    blocks.append({
                        "type": "input_file",
                        "filename": "document.pdf",
                        "file_data": f"data:application/pdf;base64,{source['data']}",
                    })
                else:
                    raise ValueError(f"Unsupported Responses content type: {block.get('type')!r}")
            result.append({"role": "user", "content": blocks})
        return result

    def invoke_model(self, messages, max_tokens: int, model: LlmModel,
                     logger: Optional[CmLogger], thinking: bool,
                     operation: Optional[LlmOperation]) -> str:
        if max_tokens <= 0:
            raise ValueError("max_tokens must be greater than zero")
        model_id = model.model_id
        model_input = self._input(messages)
        effort = model.reasoning_effort(thinking)
        if logger:
            logger.info(
                f"Invoking {self._label} model", model_id,
                f"operation={operation.value if operation else 'unspecified'}",
                f"reasoning_effort={effort}",
            )
        response = self._create_response(
            model=model_id, input=cast("ResponseInputParam", model_input),
            max_output_tokens=max_tokens, store=False, reasoning={"effort": effort},
        )
        if logger and response.usage is not None:
            logger.info("LLM token usage", json.dumps(response.usage.model_dump(mode="json", exclude_none=True)))
        status = response.status
        if status == "incomplete":
            reason = getattr(response.incomplete_details, "reason", None)
            if reason != "max_output_tokens":
                reason = "content_filter" if reason == "content_filter" else "unspecified reason"
                raise RuntimeError(f"{self._label} response incomplete: {reason}")
            if logger:
                logger.warning("LLM response reached max_output_tokens and may be truncated", str(max_tokens))
        elif status != "completed":
            known_status = status if status in ("failed", "cancelled", "in_progress", "queued", None) else "unknown"
            raise RuntimeError(f"{self._label} response failed (status={known_status})")
        return response.output_text


class OpenAIBedrock(ResponsesLlmApi):
    _label = "OpenAI Bedrock"

    def __init__(self, region_name: str, read_timeout: int = 900):
        from openai import DefaultHttpxClient, OpenAI
        from openai.providers import bedrock

        http_client = DefaultHttpxClient()
        # Hop-by-hop headers can be changed in transit and must not enter SigV4.
        http_client.headers.pop("connection", None)
        self._client = OpenAI(
            provider=bedrock(endpoint="runtime", region=region_name, api_key=None),
            timeout=float(read_timeout),
            http_client=http_client,
        )


class LiteLlmResponses(ResponsesLlmApi):
    _label = "LiteLLM Responses"

    def __init__(self, read_timeout: int = 900):
        from openai import DefaultHttpxClient, OpenAI

        base_url = os.environ.get("LITELLM_BASE_URL", "").strip()
        try:
            url = urlsplit(base_url)
            valid_url = (
                url.scheme in {"http", "https"} and bool(url.hostname)
                and url.username is None and url.password is None
                and url.path.removesuffix("/").endswith("/v1")
                and not any(char in base_url for char in "?#")
                and not any(char.isspace() for char in base_url)
            )
            _ = url.port
        except ValueError:
            valid_url = False
        if not valid_url:
            raise ValueError("Set LITELLM_BASE_URL to the gateway API base ending in /v1")
        api_key = os.environ.get("LITELLM_API_KEY", "").strip()
        if not api_key or any(ord(char) <= 32 or ord(char) >= 127 for char in api_key):
            raise ValueError("Set LITELLM_API_KEY to a valid gateway key")
        self._client = OpenAI(
            base_url=base_url, api_key=api_key, timeout=float(read_timeout), max_retries=0,
            http_client=DefaultHttpxClient(follow_redirects=False),
        )

    def _create_response(self, **request):
        from openai import APIStatusError, OpenAIError

        try:
            return super()._create_response(**request)
        except APIStatusError as error:
            raise RuntimeError(f"LiteLLM Responses request failed (HTTP {error.status_code})") from None
        except OpenAIError:
            raise RuntimeError("LiteLLM Responses transport failed") from None


class Aws:
    region_name: str
    llm_model: LlmModel

    def __init__(self, region_name: Optional[str] = None, llm_model: Optional[LlmModel] = None,
                 local_test=False, read_timeout=900, force_llm_mock: bool = False, s3_endpoint: Optional[str] = None,
                 s3_access_key_id: Optional[str] = None, s3_secret_access_key: Optional[str] = None):
        self.region_name = (
            region_name or os.environ.get("AWS_REGION") or os.environ.get("AWS_DEFAULT_REGION") or "eu-central-1"
        )
        family = os.environ.get("BEDROCK_MODEL_FAMILY", "").strip().lower()
        self.llm_model = llm_model or (LlmModel.LITELLM_BASIC if family == "litellm" else LlmModel.HAIKU)
        self._read_timeout = read_timeout
        self._force_llm_mock = force_llm_mock
        self._bedrock_provider: Optional[BedrockLlmApi] = None
        self._openai_provider: Optional[OpenAIBedrock] = None
        self._litellm_provider: Optional[LiteLlmResponses] = None
        from cm.llm_mock import MockLlmApi
        self._mock_provider: Optional[MockLlmApi] = None
        self._provider_lock = threading.Lock()
        s3_credentials = ({
            "aws_access_key_id": "test",
            "aws_secret_access_key": "test",
        } if local_test else {})
        if s3_access_key_id and s3_secret_access_key:
            s3_credentials = {
                "aws_access_key_id": s3_access_key_id,
                "aws_secret_access_key": s3_secret_access_key,
            }
        if local_test and not s3_endpoint:
            s3_endpoint = "http://127.0.0.1:4566"
        self._s3_client = boto3.client(
            "s3",
            region_name=("us-east-1" if local_test else self.region_name),
            endpoint_url=s3_endpoint,
            **s3_credentials,
        )

    def get_s3_object(self, key: str, bucket: str) -> Optional[FileReader]:
        try:
            response = self._s3_client.get_object(Bucket=bucket, Key=key)
            return S3FileReader(response, key)
        except ClientError as error:
            if error.response["Error"]["Code"] == "NoSuchKey":
                return None
            raise

    def _provider(self, model: LlmModel) -> LlmProvider:
        use_mock = self._force_llm_mock or model is LlmModel.MOCK
        with self._provider_lock:
            if use_mock:
                if self._mock_provider is None:
                    from cm.llm_mock import MockLlmApi
                    self._mock_provider = MockLlmApi()
                return self._mock_provider
            if model.is_openai:
                _ = model.model_id
                if self._openai_provider is None:
                    self._openai_provider = OpenAIBedrock(self.region_name, self._read_timeout)
                return self._openai_provider
            if model.is_litellm:
                if self._litellm_provider is None:
                    self._litellm_provider = LiteLlmResponses(self._read_timeout)
                return self._litellm_provider
            if self._bedrock_provider is None:
                self._bedrock_provider = BedrockLlmApi(self.region_name, self._read_timeout)
            return self._bedrock_provider

    def invoke_model(self, messages, max_tokens=10000, model: Optional[LlmModel] = None,
                     logger: Optional[CmLogger] = None, thinking: bool = False,
                     operation: Optional[LlmOperation] = None) -> str:
        effective_model = model if model else self.llm_model
        provider = self._provider(effective_model)
        if logger:
            from cm.llm_mock import MockLlmApi
            if isinstance(provider, MockLlmApi):
                provider_name = "mock"
            elif effective_model.is_litellm:
                provider_name = "litellm"
            elif effective_model.is_openai:
                provider_name = "openai-bedrock"
            else:
                provider_name = "claude-bedrock"
            logger.info(
                "LLM route selected", f"model={effective_model.value}",
                f"provider={provider_name}",
                f"operation={operation.value if operation else 'unspecified'}",
            )
        return provider.invoke_model(
            messages=messages, max_tokens=max_tokens, model=effective_model, logger=logger,
            thinking=thinking, operation=operation,
        )
