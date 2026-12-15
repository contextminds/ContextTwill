# PHP Bedrock Model Invocation Specification

## Purpose

Provides a consistent PHP contract for Claude and OpenAI models on AWS Bedrock, preserving document inputs, executable tools, reasoning continuity and the assistant's streaming protocol.

## Requirements

### Requirement: Invocation preserves the selected provider and AWS authentication

Real Claude requests SHALL use Bedrock Converse or ConverseStream and real GPT (`gpt_sol` and `gpt_luna`) requests SHALL use Bedrock Runtime Responses, all in `AWS_REGION` with the selected model ID. Authentication SHALL use the AWS SDK's default credential chain, which renews temporary credentials. No OpenAI-hosted endpoint or OpenAI API key SHALL be required. A provider, configuration or authentication failure SHALL NOT trigger another model or a mock fallback. The classifier of `m=auto` is the exception: when its call fails, the turn SHALL use the model of the information role.

#### Scenario: GPT uses Bedrock with renewable credentials
- **WHEN** a real GPT request is invoked
- **THEN** it targets the regional Bedrock Runtime Responses endpoint with AWS-authenticated access and the configured ID

#### Scenario: Provider error does not substitute an answer
- **WHEN** the selected remote provider rejects an answer-generation request
- **THEN** the endpoint reports its failure without invoking another model

### Requirement: Original PDF inputs reach the selected model

Both chat attachments and source documents returned by knowledge-base tools SHALL be delivered to the selected model. For GPT, supported PDFs SHALL be represented as native Responses file inputs containing the original PDF bytes, with no local PDF text extraction, page rendering, OCR or retrieval indexing. Message/block order, tool-call linkage and caller input data SHALL remain intact. Textual and structured tool outputs SHALL retain their meaning.

For GPT, Twill SHALL support PDF files and UTF-8 txt, md, csv and html files. Textual files SHALL retain their complete text content. Other file formats SHALL NOT be silently omitted or coerced to PDF. An unsupported initial attachment SHALL yield a typed chat error before invoking the model; an unsupported tool document SHALL yield an explicit error result correlated to that tool call. Claude SHALL receive documents as Converse document blocks.

#### Scenario: PDF attachment bytes are preserved
- **WHEN** a GPT chat request attaches a PDF downloaded from S3
- **THEN** the model receives exactly the original PDF bytes alongside the associated prompt

#### Scenario: A tool returns a PDF
- **WHEN** a GPT turn requests a knowledge-base source PDF
- **THEN** its correlated function result delivers that PDF as native file input before the model continues

#### Scenario: UTF-8 text document remains complete
- **WHEN** a supported UTF-8 text file is supplied to GPT
- **THEN** the model receives its complete text rather than a missing attachment or a filename alone

#### Scenario: Unsupported source document is explicit
- **WHEN** a tool returns a format unsupported by the selected GPT adapter
- **THEN** the matching tool result identifies the unsupported format without silently discarding it or invoking Claude

### Requirement: Tools preserve execution and interaction semantics

Both adapters SHALL expose the same permitted tool catalog and execute tools with the authenticated user's access to the workspace. GPT function arguments SHALL be accumulated and validated before execution, results SHALL match the originating call ID, and every completed ordinary tool call SHALL receive one result before continuation. A call with malformed arguments or an unknown tool SHALL get an error result, and nothing SHALL be executed.

The `ask_user` interaction SHALL end the request without model continuation or synthetic user approval. In GPT mode, parallel tool calls SHALL be disabled; completed calls returned despite that request setting SHALL be processed in output order. At `ask_user`, later calls SHALL NOT execute. A tools-free request SHALL omit model tools and emit no `toolData` lines.

#### Scenario: A knowledge-base tool runs in the same workspace
- **WHEN** a GPT tool call completes its argument stream
- **THEN** execution uses the same tool name, arguments, authentication and case-sensitive workspace as Claude

#### Scenario: All ordinary calls receive correlated results
- **WHEN** one response contains multiple complete ordinary tool calls
- **THEN** they execute in output order with matching result IDs and no silent loss

#### Scenario: User interaction ends the turn
- **WHEN** `ask_user` is reached
- **THEN** the interaction envelope is emitted once, later calls do not execute and no follow-up model request is issued

#### Scenario: No tools means no tool activity
- **WHEN** the request's allowed-tool intersection is empty
- **THEN** no tools are sent and no `toolData` events are emitted

### Requirement: Reasoning state survives tool continuation

For GPT, the ordered replayable output items needed for continuation SHALL be retained, including reasoning items with unmodified encrypted content, function calls and assistant messages, before appending correlated function results. Requests SHALL explicitly use `store=false`; continuation SHALL replay history without `previous_response_id`. The adapter SHALL NOT reduce history to `output_text` or substitute a visible reasoning summary for encrypted reasoning state. Replay state SHALL remain within the current HTTP request. It SHALL NOT be stored for later requests or passed to a model of another family.

#### Scenario: Tool continuation keeps reasoning
- **WHEN** GPT returns reasoning and a function call before receiving the tool result
- **THEN** the next request contains the complete ordered replayable items and unchanged encrypted state

#### Scenario: Stateless continuation uses no stored response
- **WHEN** a GPT tool round continues
- **THEN** the request again sets `store=false` and supplies history without `previous_response_id`

### Requirement: Provider streams preserve the PHP NDJSON contract

The GPT adapter SHALL parse incremental SSE without relying on HTTP read boundaries, and translate events into the `data`, `model`, `status`, `reasoning`, `toolData`, `interaction` and `error` lines described in `docs/contracts/llm-chat-streaming-protocol.md`. UTF-8 text SHALL remain valid across split reads. Tool phases, debug-only fields and the request ID SHALL mean the same as for Claude.

Visible GPT reasoning SHALL consist only of provider-supplied summaries when available; opaque encrypted content SHALL NOT be rendered. Missing reasoning summaries SHALL NOT block status updates, tool execution or answer output. Provider failed/incomplete responses and transport or parser failures SHALL end with a typed error rather than being presented as a completed answer. Caller output-token ceilings SHALL remain hard limits; reasoning tokens SHALL NOT cause an automatic budget increase or retry.

#### Scenario: SSE is split across reads
- **WHEN** a UTF-8 text delta or tool event spans HTTP chunks
- **THEN** exactly the correct complete events are emitted with valid NDJSON framing

#### Scenario: Reasoning summary is available
- **WHEN** GPT supplies a textual reasoning summary
- **THEN** its text is emitted in a `reasoning` line and encrypted content stays internal

#### Scenario: A stream fails after partial text
- **WHEN** the provider reports failure or incompleteness after emitting answer text
- **THEN** the partial text remains delivered and a typed error terminates the response without a fallback model

### Requirement: Mocking prevents remote configuration and clients

After authentication and the validation of the request, `LLM_MOCK` SHALL take precedence over real-model configuration, credential resolution and client construction for both families. Model IDs SHALL NOT be required to produce a mocked chat turn or mocked document date. An invalid value of `LLM_MOCK` SHALL be reported as an error.

#### Scenario: The GPT family works offline with the mock
- **WHEN** `LLM_MOCK` is enabled, `openai` is selected and the GPT model IDs are absent
- **THEN** chat and date inference return their mocked results without constructing remote clients or resolving AWS credentials
