# LiteLLM Gateway Specification

## Purpose

Allows Twill assistant and document operations to use an operator-managed LiteLLM Gateway with a shared application credential and two logical model tiers.

## Requirements

### Requirement: The PHP scripts and twill-ml share the LiteLLM gateway connection

The PHP scripts in `twill-apache` and the ML service `twill-ml` SHALL send selected LiteLLM requests to the operator-configured `LITELLM_BASE_URL` using OpenAI-compatible `POST /v1/responses` and the shared `LITELLM_API_KEY` as a Bearer credential. The API base URL SHALL end in `/v1` with an optional trailing slash. Gateway calls SHALL send the selected tier's name from `LITELLM_BASIC_MODEL_ID` or `LITELLM_PRO_MODEL_ID` in `model`. Twill SHALL keep the credential out of client output, logs, and diagnostic payloads.

PHP SHALL read `litellm_base_url`, `litellm_api_key`, `litellm_basic_model_id`, and `litellm_pro_model_id` from its settings. The built-in tier names in `settings.php` SHALL be `basic` and `pro`, and an environment variable with the same name SHALL override the built-in setting. When a real invocation selects a tier whose effective name is empty or whitespace-only, PHP SHALL report a configuration error before making a gateway request.

`twill-ml` SHALL use `basic` and `pro` when the respective model name environment variables are unset, empty, or whitespace-only.

Gateway configuration SHALL be required only for a real invocation that selects LiteLLM. The LLM mock SHALL take precedence over initializing either remote client. Twill SHALL report missing or rejected gateway settings and rejected invocations through the calling operation's normal failure outcome. Twill SHALL NOT retry a failed invocation with a different provider or model. When the classifier of `m=auto` fails, the turn SHALL use the model of the information role.

#### Scenario: Shared credential serves both aliases
- **WHEN** PHP selects `litellm_basic` and `twill-ml` selects `litellm_pro`
- **THEN** each service calls the configured gateway with the shared Bearer key and sends the model name resolved from its own configuration

#### Scenario: PHP rejects an explicitly blank tier name
- **WHEN** a real PHP invocation selects `litellm_basic` and the process environment sets `LITELLM_BASIC_MODEL_ID` to an empty string
- **THEN** PHP reports a configuration error for `LITELLM_BASIC_MODEL_ID` before making a gateway request

#### Scenario: twill-ml uses the default tier name for a blank variable
- **WHEN** a real `twill-ml` invocation selects `litellm_basic` and `LITELLM_BASIC_MODEL_ID` is unset or blank
- **THEN** `twill-ml` sends `basic` as the model name

#### Scenario: Direct Bedrock and mock can run without gateway configuration
- **WHEN** LiteLLM credentials are absent and a request selects direct Bedrock or the mock
- **THEN** the request runs and no gateway client is initialized

#### Scenario: Gateway rejects an inference request
- **WHEN** LiteLLM refuses an explicitly selected model or its credential
- **THEN** the operation exposes its normal failure outcome with no credential disclosure and no inference through a different model

### Requirement: twill-ml selects LiteLLM models through its model options

`twill-ml` SHALL accept `litellm_basic` and `litellm_pro` case-insensitively in the `llm_model` and `llm_mapping_model` options. An omitted mapping model SHALL inherit the extraction selection when supplied. Otherwise `twill-ml` SHALL select `litellm_basic` when the configured family is `litellm`. An explicit choice, including a direct Bedrock or mock alias, SHALL take precedence over the configured default. For LiteLLM calls, `twill-ml` SHALL send `reasoning.effort` as `high` when the operation enables thinking and `low` otherwise. Document compression and merge SHALL send `low`.

#### Scenario: An operation selects extraction and mapping independently
- **WHEN** `twill-ml` receives `llm_model=litellm_pro` and `llm_mapping_model=litellm_basic`
- **THEN** extraction calls the configured pro model and mapping confirmation calls the configured basic model through LiteLLM

#### Scenario: An operation without a model option uses the configured family
- **WHEN** the configured family is `litellm` and the operation supplies neither model option
- **THEN** `twill-ml` sends the configured basic model name to the gateway

#### Scenario: Document operations send their own effort
- **WHEN** knowledge graph extraction enables thinking and document compression selects LiteLLM
- **THEN** extraction requests high effort and compression requests low effort

### Requirement: LiteLLM receives original PDF inputs

PHP and `twill-ml` SHALL send the original PDF bytes to LiteLLM in base64 Responses `input_file` parts, retaining document order and prompt association. In PHP, these parts SHALL also carry PDFs returned by Twill tools in the correlated `function_call_output`. Both services SHALL support text input. A gateway rejection SHALL lead to the normal failure outcome of the operation. The gateway operator SHALL supply any PDF-to-text conversion required by a text-only backing model.

#### Scenario: A document is delivered to the gateway as a PDF
- **WHEN** a LiteLLM invocation includes a PDF attachment
- **THEN** decoding the gateway request's `input_file` yields the original bytes

#### Scenario: A Twill tool returns a source PDF
- **WHEN** a LiteLLM assistant turn invokes a tool that returns a PDF
- **THEN** the next gateway request includes the original PDF associated with the same tool call ID

### Requirement: LiteLLM preserves the PHP assistant stream and tool loop

PHP SHALL translate LiteLLM Responses SSE into the lines described in `docs/contracts/llm-chat-streaming-protocol.md`. Twill SHALL execute completed function calls under the current workspace and tool permissions, return each result with the originating call ID, and continue through the same selected gateway alias with the same requested effort. LiteLLM requests SHALL use `store=false` and replay conversation items needed for continuation, including any opaque reasoning state returned in a replayable item. Twill SHALL preserve provider-supplied summaries when available. A failed or incomplete stream SHALL end with a typed error.

#### Scenario: A streamed tool call completes a turn
- **WHEN** the selected LiteLLM model emits a function call with streamed arguments
- **THEN** PHP executes the permitted tool once, submits the correlated result to the same alias, and streams the final answer in Twill NDJSON

#### Scenario: The model asks for user input
- **WHEN** the LiteLLM turn reaches Twill's `ask_user` tool
- **THEN** PHP emits the `interaction` line and ends the turn

### Requirement: An installation can select LiteLLM in local.env

The Compose installation SHALL accept `TWILL_BEDROCK_MODEL_FAMILY=litellm`, `TWILL_LITELLM_BASE_URL`, `TWILL_LITELLM_API_KEY`, and the optional `TWILL_LITELLM_BASIC_MODEL_ID` and `TWILL_LITELLM_PRO_MODEL_ID` in `local.env` and pass them to the `twill-apache` and `twill-ml` containers without the `TWILL_` prefix. An installation with LiteLLM SHALL start with its regular storage and service settings and without Bedrock credentials or model IDs. `local.env.example` SHALL have an empty field for the gateway key. The README SHALL identify LiteLLM as a supported option, recommend models with native PDF support, and state that a text-only model needs PDF-to-text conversion at the gateway.

#### Scenario: LiteLLM replaces direct Bedrock for default inference
- **WHEN** the operator selects `litellm` and supplies the gateway URL and key with the usual non-LLM inputs
- **THEN** Compose renders the configuration of `twill-apache` and `twill-ml` without Bedrock credentials or model IDs, and both services receive the gateway settings

#### Scenario: Direct Bedrock needs no LiteLLM settings
- **WHEN** an operator selects `claude` or `openai` and supplies the Bedrock credentials and model IDs
- **THEN** Compose passes them to both services, and Twill runs without LiteLLM settings
