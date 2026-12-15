# Assistant Turn Trace Specification

## Purpose

Exposes what actually happened inside an assistant turn — the tools called, the results they returned, and any skill activated — so a disappointing answer can be diagnosed rather than guessed at. Tracing is confined to debug mode: a request asks for it with `debug`, or the instance turns it on for every request with its `debug` setting. An installation from `compose.yaml` has that setting off.

## Requirements

### Requirement: Debug mode exposes per-turn tool activity

When a chat request to the Bedrock chat endpoint (`/scripts/llm-api/tools/aws-claude-tools.php`) runs in debug mode, the stream's `toolData` lifecycle lines SHALL additionally carry: the tool's input arguments on the `executing` line (the earliest lifecycle line at which the input exists — the `started` line is emitted while the arguments are still streaming from the model), and the result item URIs (together with the human-readable context summary) on the `completed` line. This SHALL make it possible for a consumer to determine, for each tool call of the turn, what was asked and which knowledge-base items the call returned.

#### Scenario: Tool input visible on executing

- **WHEN** a debug-enabled turn's Agent calls a knowledge-base tool
- **THEN** the `toolData` line with phase `executing` carries the tool's input arguments

#### Scenario: Result URIs visible on completed

- **WHEN** the tool call completes in a debug-enabled turn
- **THEN** the `toolData` line with phase `completed` carries the URIs of the knowledge-base items in the tool result, alongside the context summary

### Requirement: The trace only appears in debug mode and keeps the stream format

The trace SHALL never appear in a turn without debug mode. It SHALL extend `toolData` lines with additional keys and put everything else on `debug` lines, so a client that ignores unknown keys can read a debug stream.

#### Scenario: Non-debug turn unaffected

- **WHEN** a request omits the `debug` option
- **THEN** the stream contains no tool inputs, result URIs or `debug` lines

#### Scenario: A client that doesn't know the trace

- **WHEN** a client that ignores unknown keys parses a debug-enabled stream
- **THEN** it reads the answer as in any other stream

### Requirement: The trace is documented in the API contract

The `debug` option's effect SHALL be specified in `twill-test/contracts/php-endpoints.yaml` and `docs/contracts/llm-chat-streaming-protocol.md`, including the field names and shapes of the added keys.

#### Scenario: Contract documents the trace shape

- **WHEN** an implementer reads the streaming-protocol contract
- **THEN** the debug-mode additions to `toolData` lines are fully specified, with field names and an example stream

### Requirement: Debug mode records the full conversation server-side

On a request with debug enabled, the endpoint SHALL write the complete conversation to the server's error log: user messages, assistant tool calls with their replayable reasoning metadata, tool results and final assistant text. Converse blocks and Responses items SHALL both be supported. The record SHALL be written once per request at termination (final text, interaction hand-off, stream error or fatal), not once per tool round. Without debug, no conversation record SHALL be written.

Opaque encrypted reasoning SHALL be represented by an explicitly typed placeholder rather than logged as a blob. Available reasoning summaries and item/call IDs SHALL remain attributable. The unmodified encrypted state used for subsequent model calls SHALL be kept separate from this sanitized diagnostic representation.

#### Scenario: One complete record per debug request
- **WHEN** a debug-enabled request completes after several tool rounds with any model family
- **THEN** exactly one conversation record carries the whole request history

#### Scenario: A failed turn still records what it saw
- **WHEN** a debug-enabled request ends in a stream or fatal error
- **THEN** its accumulated conversation is recorded once

#### Scenario: A non-debug request writes no conversation record
- **WHEN** debug is absent or false
- **THEN** no conversation record is written

#### Scenario: Encrypted reasoning is retained for replay but elided from diagnostics
- **WHEN** a GPT turn returns opaque encrypted reasoning
- **THEN** subsequent model calls receive it unchanged while debug diagnostics contain a typed placeholder

### Requirement: The conversation record carries full tool results and elides file contents

The recorded conversation SHALL retain textual and structured tool results in full, including activated skill instructions. Raw file content SHALL be elided from Converse documents, Responses input_file blocks, textual files adapted into input_text and document-valued function results, replacing bytes, streams or base64 data with typed placeholders while preserving names, formats and surrounding structure. Opaque encrypted reasoning SHALL likewise be elided. Elision SHALL apply to streamed raw-request diagnostics as well as server conversation records and SHALL NOT consume or mutate the bytes needed for inference.

#### Scenario: A tool result is recorded in full
- **WHEN** a knowledge-base tool returns structured items
- **THEN** the record contains the full structured tool payload

#### Scenario: Document bytes are elided
- **WHEN** the conversation contains an attached document or document-valued tool result with any model family
- **THEN** its file bytes are replaced by a typed placeholder and its surrounding structure remains

#### Scenario: An activated skill's text is recorded
- **WHEN** a skill is activated
- **THEN** its complete instruction text remains in the record rather than being mistaken for file content

#### Scenario: Debug serialization does not consume the file
- **WHEN** a document is backed by a stream
- **THEN** recording debug output leaves the model-visible document bytes unchanged

### Requirement: A debug turn is correlated between stream and server log

Each debug-enabled request SHALL be assigned a request correlation identifier, emitted on the stream as a debug diagnostic and carried on every log line that the chat endpoint itself writes, including each part of a conversation record split across multiple log writes. Log lines of the shared tool code don't carry it. A person with a stored transcript SHALL be able to find the request's conversation record, and records of concurrent requests SHALL be distinguishable from one another.

#### Scenario: A stored transcript locates its server log records

- **WHEN** an operator has a stored debug transcript and the server log for the same period
- **THEN** the correlation identifier in the transcript selects that request's conversation record and the endpoint's other log lines

#### Scenario: Concurrent requests do not interleave ambiguously

- **WHEN** two debug-enabled requests are served at the same time
- **THEN** each conversation record identifies which request it belongs to

### Requirement: A skill activation reports the skill text it returned

On a debug-enabled turn, the `completed` `toolData` line of a skill-activation tool call SHALL carry a preview of the skill file's contents — its first 300 characters — as a dedicated field, alongside the result item URIs and the human-readable context. The field SHALL be absent on non-debug turns and on tool calls that are not skill activations.

#### Scenario: The activated skill is identifiable from the stream

- **WHEN** a debug-enabled turn's Agent activates a skill
- **THEN** the `completed` line for that call carries the first 300 characters of the skill file that was returned

#### Scenario: Other tools are unaffected

- **WHEN** a debug-enabled turn calls a knowledge-base tool
- **THEN** that call's `completed` line carries no skill preview field

#### Scenario: A non-debug turn carries no preview

- **WHEN** a request omits `debug` and the Agent activates a skill
- **THEN** the stream carries no skill preview field

### Requirement: The added trace fields are documented in the streaming contract

The skill preview field, the request correlation diagnostic, and the fact that a debug request writes a server-side conversation record SHALL be specified in `docs/contracts/llm-chat-streaming-protocol.md`, with field names and shapes.

#### Scenario: The contract documents the additions

- **WHEN** an implementer reads the streaming-protocol contract's debug-mode section
- **THEN** the skill preview field, the correlation identifier, and the server-side conversation record are described with their names and shapes
