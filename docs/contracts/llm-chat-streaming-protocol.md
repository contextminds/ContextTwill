# Chat streaming protocol

The chat endpoint (`aws-claude-tools.php`) and the baseline retrieval endpoint
(`aws-claude-bedrock-kb.php`), both in `twill-apache/scripts/llm-api/tools/`,
stream **newline-delimited JSON** with `Content-Type: text/plain`: exactly
one JSON object per line. The `data` key carries the text the LLM answers with.
Other keys say what the LLM is doing, or ask the user to choose an answer. Requests and parameters are
described in [php-endpoints.yaml](../../twill-test/contracts/php-endpoints.yaml).

The baseline endpoint answers from an AWS Bedrock Knowledge Base instead of Twill's own knowledge base, so
that the two can be compared. It is off unless the instance configures the `bedrock_kb_*` settings.
It reuses the chat endpoint's envelope, authentication and model selection, so
every line shape below applies to it too, except that it never emits `toolData`
and additionally emits [the `retrieval` envelope](#the-retrieval-envelope).

## Model families and reasoning state

`BEDROCK_MODEL_FAMILY` accepts case-insensitive `claude` (absent/empty default),
`openai`, or `litellm`. `AWS_REGION` is the single direct Bedrock invocation region.

In an installation, set these values in `local.env` (see [LLM configuration](../../README.md#llm-configuration)). There
the names start with `TWILL_`, for example `TWILL_BEDROCK_MODEL_FAMILY`. `compose.yaml` passes them to the containers under the names used here.
In PHP, each environment variable overrides the setting with the same lowercase name in `twill-apache/scripts/settings.php`.

For direct Bedrock, use compatible IDs in `BEDROCK_HAIKU_MODEL_ID`, `BEDROCK_SONNET_MODEL_ID`,
`BEDROCK_OPUS_MODEL_ID`, `BEDROCK_GPT_SOL_MODEL_ID`, and
`BEDROCK_GPT_LUNA_MODEL_ID`. `settings.php` has IDs for Claude, but `compose.yaml` passes an empty value for every ID that
`local.env` doesn't set, and an empty value overrides them. So an installation must set the IDs of the family it uses.

For LiteLLM, set `LITELLM_BASE_URL` to the gateway API base ending in `/v1` and
provide `LITELLM_API_KEY` with access to the configured gateway models.
`LITELLM_BASIC_MODEL_ID` and `LITELLM_PRO_MODEL_ID` default to `basic`
and `pro`. A PHP request that selects a model alias with an
empty or whitespace-only effective ID produces a configuration error before
that model is invoked.

| Role | Claude family | OpenAI family | LiteLLM family |
| --- | --- | --- | --- |
| No `m` | Sonnet, thinking false | GPT_SOL, false / low effort | pro, false / low |
| Classifier | Haiku, false | GPT_LUNA, false / none | basic, false / low |
| `auto`: information | Sonnet, true | GPT_LUNA, false / none | basic, false / low |
| `auto`: deliverable | Opus, true | GPT_SOL, true / high | pro, true / high |
| Document-date inference | Haiku, false | GPT_LUNA, false / none | basic, false / low |

Explicit aliases `haiku`, `sonnet`, `opus`, `gpt_sol`, `gpt_luna`,
`litellm_basic`, and `litellm_pro` are case-insensitive and bypass classification.
The two LiteLLM selectors send their configured model name to the gateway.
`litellm:basic` and `litellm:pro` are accepted as other spellings of them.
An exact configured GPT ID selects Bedrock Responses. Other opaque Bedrock IDs
retain Converse pass-through. Syntax allows at most 200 characters from `A-Za-z0-9._:/-`.

Explicit alias thinking defaults are true for Sonnet, Opus, GPT_SOL and
`litellm_pro`, and false for Haiku, GPT_LUNA and `litellm_basic`. Explicit
raw IDs default false, including a configured GPT ID.
An explicit parseable `thinking` overrides those defaults. No-`m` and `auto`
ignore it. Claude true uses adaptive thinking (the `BEDROCK_*_THINKING_MODE` settings
apply only to document processing in `twill-ml`); GPT true uses high effort, false
uses Sol low or Luna none. Sol low still reasons. GPT receives no temperature or
Claude-specific fields. Chat omits temperature for Claude too. LiteLLM sends
`reasoning.effort` as `high` for true and `low` for false. The gateway can
translate the requested effort for the backing model.

Responses streams from Bedrock and LiteLLM are translated into the lines described below. Progress
continues without summaries. EOF without a successful terminal, malformed
events, failed or incomplete output ends with `error` after any partial text.
No automatic inference retry, answer-model fallback or budget increase occurs.
Hard output ceilings are 64,000 tokens per chat round, 32 for classification
and 64 for document dates, including GPT reasoning. Classifier failures/invalid
labels choose the active family's information role; configuration errors remain
errors. Date inference degrades to its normal null-date response.

PDF attachments and source-document tool results reach Responses as file
parts with original bytes. UTF-8 txt/md/csv/html retain complete text. Other
formats fail explicitly (correlated tool error or null date). Gateway operators
provide any PDF-to-text conversion required by a LiteLLM backing model.
Tool results retain `call_id`. Responses disables parallel tool calls and processes
all complete ordinary calls once in output order; `ask_user` ends the request
without later execution or model continuation.

Every Responses round sets `store=false` and replays ordered reasoning,
function-call, and assistant items followed by correlated outputs. Bedrock GPT
requests encrypted reasoning. LiteLLM replays opaque state when the gateway
supplies a replayable item.
There is no `previous_response_id` or cross-request opaque-state persistence.
Only available provider summaries reach `reasoning.text`; encrypted/hidden
reasoning never does. Debug projections elide files and opaque state while
retaining the original state internally for replay.

With `LLM_MOCK` on, the chat endpoint and the document-date endpoint check the request as usual and then answer with
made-up data, without reading the model configuration or calling a model.

## Line shapes

| Envelope | Meaning | Fields |
|---|---|---|
| `data` | Visible assistant text (stream verbatim into the transcript). | `data`: string chunk |
| `retrieval` | Baseline endpoint only (`aws-claude-bedrock-kb.php`). Two-phase record of the Knowledge Base lookup that grounds the turn. See [The `retrieval` envelope](#the-retrieval-envelope). | `id`, `phase`: `"started"` \| `"completed"`; `context`, `passageCount` (on `completed`); trace-only `query`/`knowledgeBaseId`/`topK`/`passages[]` |
| `model` | Effective Bedrock ID or LiteLLM alias for this round. | `model.id`: string |
| `status` | Coarse "what is the model doing" indicator for a status label. | `status.state`: `"thinking"` \| `"tool"` \| `"responding"` |
| `reasoning` | Claude reasoning text or an available Responses provider summary. | `reasoning.text`: string chunk |
| `toolData` | Per-tool lifecycle, correlated by `id`. | `id`, `name`, `phase`: `"started"` \| `"executing"` \| `"completed"`; `context`: string (only on `completed`) |
| `interaction` | A structured choice request (from the `ask_user` tool). **Ends the turn** — no more lines follow until the user replies. | see below |
| `error` | A failure occurred. **Ends the turn** — the message is human-readable. Emitted as valid JSON like every other line (see [Error envelope](#error-envelope)). | `error`: string message |
| `debug` | Server diagnostics, emitted **only** on `debug: true` requests (see [Debug mode](#debug-mode-assistant-turn-trace)). | free-shape object; consumers ignore it |

```jsonc
{"model": {"id": "eu.anthropic.claude-sonnet-4-6"}}
{"data": "Based on the Q3 figures, "}
{"status": {"state": "thinking"}}
{"reasoning": {"text": "The user wants the Q3 brief; pull open topics first."}}
{"status": {"state": "tool"}}
{"toolData": {"id": "tooluse_abc", "name": "knowledge_base_get_items", "phase": "started"}}
{"toolData": {"id": "tooluse_abc", "name": "knowledge_base_get_items", "phase": "executing"}}
{"toolData": {"id": "tooluse_abc", "name": "knowledge_base_get_items", "phase": "completed",
              "context": "7 items described."}}
{"status": {"state": "responding"}}
{"data": "here is the brief…"}
```

**`toolData.context` is a plain string** (e.g. `"6 items found."`), never an object; the frontend shows it directly as the human-readable activity label, falling back to `name` when it is absent.

Typical ordering within a turn: `thinking` (+ `reasoning`…) → `tool` (+ `toolData` started/executing/completed) → `responding` (+ `data`…). A turn that uses a tool recurses into a fresh model turn after `completed`. Each `status`/`reasoning`/first-`data` transition is emitted once per turn.

**This ordering is not guaranteed, and `thinking` may never arrive.** A turn can go straight to `tool`/`toolData` with no `thinking` line, and an `ask_user` turn has no `tool` step. Consumers must not wait for a `thinking` line before showing an activity indicator; start from a generic default and update from whichever `status`/`toolData` line actually arrives.

## Debug mode (assistant-turn-trace)

When the request sets `debug: true`, the stream additionally exposes what each
tool call asked and what it returned: the [Turn Trace](../glossary.md#turn-trace),
specified in the `assistant-turn-trace` spec. An evaluation client can use it to tell whether a wrong answer comes from
retrieval or from answering. The `debug` setting of the instance turns debug mode on for every request.
Without debug mode the stream contains none of this.

The trace extends the **existing `toolData` lines with additional keys** — no new
line types are introduced for the tool trace, so consumers that ignore unknown
keys are unaffected:

| Phase | Added key | Shape | Meaning |
|---|---|---|---|
| `executing` | `input` | object \| null | The tool's parsed input arguments, exactly as passed to the tool. On the wire this is the earliest lifecycle line at which the input exists — at `started` the arguments are still streaming from the model. `null` when the model supplied no arguments. |
| `completed` | `resultItemUris` | array of strings | URIs of the knowledge-base items in the tool result (every `uri` value found in the result payload, document order, deduplicated). Empty array when the result carries no items (e.g. `knowledge_base_get_document_text`, `get_current_datetime`). |
| `completed` | `skillPreview` | string | The first 300 characters of a successful `activate_skill` call's returned skill body (`mb_substr`, so a multibyte character is never split). Present **only** on a debug turn where `activate_skill` succeeded (a text result — an `activate_skill` failure returns a JSON `error` result and gets no preview); absent on every other tool and on a failed `activate_skill` call. There is never a `skillPreview: null` — the key's **absence** is itself the signal that no skill reframed the turn. |

The `started` line is unchanged even in debug mode. `context` on `completed`
keeps its existing meaning (human-readable activity label) and is unaffected by
`skillPreview` sitting alongside it.

### Correlation and model-selection diagnostics

Two `{"debug": {...}}` lines carry a documented shape rather than the free-shape
diagnostics described further below:

- **`requestId`** — `{"debug": {"requestId": "<12 hex characters>"}}`. Emitted
  once, as the very first line of a debug turn (before `modelSelection` and
  before the turn's first `status`/`toolData` line). The same id is prefixed
  onto every server-side log line this request writes, as `[<id>] ...` — including
  the `[<id> conversation N/M]` lines of the [conversation
  record](#server-side-conversation-record) below — so a stored Turn Trace can
  be joined back to the server log and two concurrent requests can be told
  apart.
- **`modelSelection`** — `{"debug": {"modelSelection": {"requested": ..., "resolved": ...,
  "mode": ..., "thinking": ...}}}`. Emitted once, after the model that will
  serve the turn has been resolved and before the answer model call. `requested` is
  the raw `m` value the request sent (`null` when `m` was absent); `resolved` is
  the Bedrock model ID or LiteLLM alias that serves the turn. The `mode` is one of
  `default` (no `m`) | `auto` (the classifier route) | `alias`
  (a configured logical selector) | `id` (an opaque Bedrock ID).
  `thinking` reports the selected boolean. See
  [php-endpoints.yaml](../../twill-test/contracts/php-endpoints.yaml)'s `m` and `thinking` parameters
  for how each mode is reached and what each defaults to. The fields `family`,
  `adapter`, `region` and `effort` describe the selection further. LiteLLM also reports
  `provider: litellm` and `reasoningMode: requested`. The effort is the value Twill
  sends to the gateway.

Debug turns may also emit other standalone `{"debug": {...}}` lines carrying
free-shape server diagnostics (e.g. sanitized `claudeApiParams` for Converse,
`responsesApiParams` for Responses, or the auto-router's classification prompt/result). Beyond the two
documented keys above, their content is unspecified and may change without
notice — consumers must tolerate and may ignore any debug key they do not
recognize. Every debug line is still exactly one valid JSON object per line;
`debug: true` never breaks the NDJSON framing.

**Evaluation clients can rely on the conversation in `claudeApiParams`.** The endpoint emits one `claudeApiParams` line per
Converse call of the tool-use loop, and the last one carries the whole conversation. Every `toolUse` / `toolResult` pair in its
`messages` records what the model was shown, which a later read of the graph can't reproduce.
So the shape of `messages`, of `toolUse` (`toolUseId`, `name`, `input`) and of `toolResult` (`toolUseId`, `content[]` with `json` or
`document` blocks), and one line per call, are part of this contract. Every other part of the line remains unspecified.

### Server-side conversation record

A debug request also writes the whole conversation to the server-side error
log — separate from, and in addition to, the `toolData`-line Turn Trace
streamed to the client. Exactly **one record per request** is written, at
whichever terminal point the turn's tool-use recursion reaches first (final
text, an `ask_user` hand-off, a mid-stream error, or a fatal) — not one record
per recursion round. Because the destination log backend truncates a single
message, the record is written as one or more `[<id> conversation N/M]`-prefixed
lines (split on a fixed byte threshold), so a lost part is visible as a gap
rather than a silent shortening. The record carries the full message history
built up over the turn plus the turn's final answer text; it is the same
sensitivity class as the request payload the endpoint already logs
server-side-only on error.

**On the baseline endpoint the record is more sensitive.** The retrieved passages are added, in full, to the last user
message before the model is called. Both the `claudeApiParams` debug line and this conversation record then contain text that the caller
never sent. When one Knowledge Base index serves several workspaces, that text can come from outside the
requesting workspace. Treat stored records and debug streams from this endpoint accordingly.

**Reading a record back out of the log.** Concatenate the `[<requestId> conversation N/M]` parts in order 1..M. The JSON
is pure ASCII, but Apache's error-log escaping doubles every backslash. Undo that with a single `\\` → `\` replacement before
parsing, for example `line.replace('\\\\', '\\')` in Python.

Within that record, tool content is logged at two different fidelities:

- Source files are elided in both request diagnostics and conversation records:
  Converse `document.source.bytes`, Responses `input_file.file_data`, document-valued
  function results and textual files adapted into `input_text`. Typed placeholders
  retain name/format and surrounding structure. Text-file provenance stays inside
  PHP and is never sent to the provider. Debugging neither consumes nor mutates
  inference streams or file bytes.
- GPT `reasoning.encrypted_content` is replaced by a typed encrypted-reasoning
  placeholder. Summaries and item/call IDs remain attributable; inference replay
  retains the original opaque state. Failed turns also record available partial
  output, arguments and summaries once.
- Every other tool result — `json` and `text` results, **skill bodies
  included** — is logged **verbatim**. A skill body is an instruction that
  reframed the turn, not source material the turn read, so it is kept in full
  even though the same bytes are truncated to `skillPreview`'s 300 characters
  on the streamed `toolData` line.

Example debug-enabled turn (the same turn as above, with the trace, and a
preceding `activate_skill` call that reframed the turn):

```jsonc
{"debug": {"requestId": "a1b2c3d4e5f6"}}
{"debug": {"modelSelection": {"requested": "sonnet", "resolved": "eu.anthropic.claude-sonnet-4-6",
                               "mode": "alias", "thinking": true}}}
{"debug": {"claudeApiParams": {"modelId": "eu.anthropic.claude-sonnet-4-6", "...": "..."}}}
{"status": {"state": "tool"}}
{"toolData": {"id": "tooluse_skl", "name": "activate_skill", "phase": "started"}}
{"toolData": {"id": "tooluse_skl", "name": "activate_skill", "phase": "executing",
              "input": {"skillName": "board-meeting-brief"}}}
{"toolData": {"id": "tooluse_skl", "name": "activate_skill", "phase": "completed",
              "context": "Returning skill content: # Board meeting brief (...)",
              "resultItemUris": [],
              "skillPreview": "# Board meeting brief\n\nAlways open with the agenda…"}}
{"status": {"state": "tool"}}
{"toolData": {"id": "tooluse_abc", "name": "knowledge_base_get_items", "phase": "started"}}
{"toolData": {"id": "tooluse_abc", "name": "knowledge_base_get_items", "phase": "executing",
              "input": {"itemDescriptions": ["cybersecurity posture objective"]}}}
{"toolData": {"id": "tooluse_abc", "name": "knowledge_base_get_items", "phase": "completed",
              "context": "2 items described.",
              "resultItemUris": [
                "http://rknown.com/data/RKnownObject/cD4zW/Cybersecurity%20posture%20objective",
                "http://rknown.com/data/RKnownObject/cD4zW/Incident%20response%20plan"
              ]}}
{"status": {"state": "responding"}}
{"data": "here is the brief…"}
```

Note `knowledge_base_get_items`'s `completed` line carries no `skillPreview`
key at all — the absence, not a `null` value, is what tells a consumer that
call did not activate a skill.

Attribution guidance for consumers: a fact's item counts as *behaviorally
reached* in a turn when any `completed` line's `resultItemUris` contains the
item's URI. Whether the model then used it is a separate (answer-stage)
question.

### Verifying a turn's configuration from the stream

The stream is the authority on how a turn actually ran; the request is not:

- **Tools.** Two request shapes silently arm the FULL tool catalog without an
  error — `toolsToUse: null` (the presence gate is `isset()`) and `tools: []`
  (that fallback's gate is `!empty()`). A genuine tools-free turn is requested
  with `toolsToUse: []` and, because an empty intersection omits Bedrock's
  Converse `toolConfig` or Responses `tools` entirely, emits **no `toolData` lines at all**. A consumer that
  needs a tools-free turn must therefore verify the *absence of `toolData`
  lines in the response* rather than trust its request shape; any `toolData`
  line on such a turn means the turn was contaminated.
- **Model.** The `modelSelection` debug diagnostic (documented above) is the
  authoritative selection. `resolved` names the Bedrock model ID or LiteLLM alias that served the
  turn and `mode`/`thinking` say how it got there — relevant whenever `m=auto`
  routing is in play, and for evaluation manifests. `claudeApiParams.modelId`
  or `responsesApiParams.model` carries the same ID in the sanitized native request.
- **System prompt.** `claudeApiParams.system` or `responsesApiParams.instructions`
  carries the framing actually sent to the model. The optional top-level `systemPrompt` request
  field replaces the workspace prompt
  when it is a non-empty string and silently falls back to the workspace
  prompt otherwise — and a first message with `role: system` is stripped and
  its content discarded — so the native diagnostic verifies which prompt framed the turn.
- **Attachments:** callers must send at most 5 files with 5 MB in total per turn. The endpoint doesn't check this (see
  `ClaudeToolsRequest.attachments` in php-endpoints.yaml).

## The `retrieval` envelope

Baseline endpoint only (`aws-claude-bedrock-kb.php`). This is the one addition it makes to the chat
endpoint's lines: the two-phase record of the Knowledge Base lookup
that grounds the turn. It appears exactly once per turn, for the last user
message only — prior conversation turns still frame the answer but are never
re-queried.

```jsonc
{"status": {"state": "retrieving"}}
{"retrieval": {"id": "ret_9f3ak0lp2b7c", "phase": "started"}}
{"retrieval": {"id": "ret_9f3ak0lp2b7c", "phase": "completed",
               "context": "2 passages retrieved.", "passageCount": 2}}
```

**Two phases, correlated by `id`.**

- `started` is written — and flushed to the client — **before** the Bedrock
  `Retrieve` call, which also commits the response to HTTP `200`. This is
  deliberate: it is what makes a retrieval that failed distinguishable from
  one that simply found nothing.
- `completed` follows a successful `Retrieve` call and always carries
  `context` (a human-readable string, e.g. `"2 passages retrieved."`) and
  `passageCount` (integer, `0` included).

**Always present on `completed`:** `id`, `phase`, `context`, `passageCount`.
These four appear whether or not the request set `debug: true`.

**Trace-only, on a `debug: true` request's `completed` line:** `query` (the
verbatim last user message — the retrieval query is never rewritten),
`knowledgeBaseId`, `topK`, `knowledgeBaseType`, `rerankingModelType`, and
`passages[]`.

`knowledgeBaseType` is `"VECTOR"` or `"MANAGED"` (the instance's
`bedrock_kb_type`), and `rerankingModelType` is read back from the `Retrieve`
request the route actually sent: `"NONE"` for a vector-store knowledge base,
and `"MANAGED"` for a managed one, which Bedrock queries with hybrid (keyword
and semantic) search and its service-default reranker. The route pins that
default instead of omitting the field, so a change AWS makes to it cannot
alter the baseline between runs unnoticed. The two types rank passages
differently, so `order` and `score` are only comparable between turns that
report the same pair of values.

Each passage carries:

| Field | Present | Meaning |
|---|---|---|
| `order` | always | 0-based, in the order Bedrock returned it. |
| `bucket`, `key` | when `location.s3Location.uri` or, failing that, `documentId` resolves to a well-formed `s3://bucket/key` URI | Split from that URI. A managed knowledge base reports `location.s3Location.uri` as an https URL and carries the `s3://bucket/key` identity in `documentId`, the same form the corpus listing's identifiers take; the https URL is never parsed, since its key may be percent-encoded. **Never a re-parseable URI** — a consumer maps bucket/key to its own Document identity itself. |
| `locationType` | when neither `location.s3Location.uri` nor `documentId` resolves to an `s3://bucket/key` URI (bucket/key both absent) | Either the Bedrock-reported location `type` string (e.g. `"S3"` when the location is nominally S3 but its URI is missing or keyless, as well as any genuinely non-S3 origin), **or, when the result carries no `location.type` at all (including when `location` is absent entirely), this route's own `"UNKNOWN"` sentinel** — not a value Bedrock itself returns, and not a member of the SDK's `RetrievalResultLocationType` enum; a consumer building a histogram of origin kinds must treat it as a distinct, route-invented bucket. Kept COUNTABLE rather than silently dropped either way, so a passage retrieved from a source that cannot be mapped by bucket/key stays visible in the trace as "reached but unresolvable" rather than disappearing from it. Do not assume `locationType !== "S3"`. |
| `score` | when Bedrock returns one | Raw, **not normalized** — comparable only within one query's own results. |
| `documentId` | when Bedrock returns one | Bedrock's own identifier for the source document. |
| `excerpt` | when the passage carries non-empty text | Bounded to `BM_KB_EXCERPT_CHARS` (default 300) characters — the wire-side excerpt, not the text the model saw. The model is grounded with the **full** passage text (see below); only the trace is bounded. |

On a non-debug (or `debug: false`) request, `completed` carries none of
`query`/`knowledgeBaseId`/`topK`/`passages` — including on a turn that
retrieved real, sensitive passage text. **A consumer scoring reachability
must request the trace** (`debug: true`); there is no other channel that
reports which passages a turn actually reached.

**Reading rules — this is what a consumer scores from:**

- **A `completed` line is the proof the turn ran armed.** The baseline's
  armed-ness rule is not "a `retrieval` line is present" — a failed retrieval
  still emits its `started` line — it is specifically a `completed` line.
- **`passageCount: 0` on a `completed` line is a *result*, not a failure.**
  Score it with an empty reachability signal; do not treat it as a refused or
  broken turn. Generation still proceeds normally on zero passages (the
  system prompt tells the model to say so).
- **A `started` line with no `completed` line is a failure.** Something
  failed between the two — the turn ends with a trailing `error` line (see
  [Error envelope](#error-envelope)) under the already-committed `200`,
  exactly like any other mid-stream failure on this endpoint family.
- **The endpoint never emits a `toolData` line.** It calls the model without any tools, so the model can't
  request one.
- **Passages carry object-store keys, never `rknown` URIs.** A consumer maps `bucket`/`key` to its
  own Document identity, with whatever index it keeps.

**Debug diagnostics on a generating turn.** When `generate` is not `false`,
a debug-enabled turn still emits `requestId`/`modelSelection`/`claudeApiParams`
in the chat route's own order (`requestId` → `modelSelection` →
`claudeApiParams`), and the classifier behind `m=auto` sees the **ungrounded**
question — never the retrieved passages — so the same question resolves to
the same model whether or not retrieval found anything. See [Correlation and
model-selection diagnostics](#correlation-and-model-selection-diagnostics)
above; nothing about that section changes on this route.

## Error envelope

```jsonc
{"error": "validationException: malformed request"}
```

Any failure — a bad or unauthenticated request, a Bedrock/model error mid-stream,
or an unexpected server fault — is reported as a single `error` line carrying a
human-readable message, and **ends the turn**. This is the only channel for error
text: it never arrives disguised as a `data` line.

The endpoint guarantees the body is **always** valid newline-delimited JSON. PHP
warnings/notices are logged server-side and never written into the stream, and an
otherwise-fatal error is still delivered as a trailing `error` line rather than a
truncated response or an HTML error page. (The request payload is likewise logged
server-side only — it is never included in the `error` line.)

**HTTP status.** A failure detected *before* streaming starts (e.g. a missing
`messages` param, or an unauthenticated request) sets a `4xx`/`5xx` status
alongside the `error` line. Once streaming has begun the status is already
committed to `200`, so a mid-stream failure stays `200` and is signalled solely by
the trailing `error` line. Treat any `error` line as a failed turn regardless of
status code.

## `interaction` (answer buttons)

```jsonc
{"interaction": {
  "id": "tooluse_xyz",          // the originating toolUseId (correlation/debug)
  "selection": "single",         // "single" (pick one) | "multiple" (pick any number)
  "prompt": "Which meeting should I prepare the brief for?",
  "options": [
    {"label": "Q3 Board Meeting", "value": "Q3 Board Meeting"},
    {"label": "Audit Committee",  "value": "Audit Committee"}
  ],
  "allowFreeText": true          // user may also type a free answer
}}
```

`ask_user` emits no `status:tool` or `toolData` lifecycle — only the prose `data`
(the question) and the terminal `interaction` line.

Render `options` as buttons. When the user picks one (or several, for
`selection: "multiple"`), send the option's `value` (join multiple values as your
UI sees fit) as an ordinary user message on the next request — there is **no**
tool-result round-trip. The model already streamed the `prompt` as `data` text, so
clients that don't know this line still show the question; they just miss the buttons.

## Interop mapping (MCP elicitation)

The shape maps onto the Model Context Protocol's `elicitation` request for future
non-owned clients: `selection: "single"` → JSON-Schema `enum`; `selection:
"multiple"` → array of `enum`; each option's `label`/`value` → `enumNames`/`enum`.

## Data text format

The text streamed through the `data` key uses markdown formats. The LLM is instructed to include links to internal KB items whenever possible or appropriate.

### Internal links to KB Items (Nodes)

These links are recognized by starting with `http://rknown.com/` and are item URIs usable in calls to `POST /api/resources` and similar.
The client should open item detail retrieved from `/api/resources` when the user clicks such link.
