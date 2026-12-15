# Baseline Retrieval Endpoint Specification

## Purpose

An optional endpoint that answers a question from passages retrieved out of an Amazon Bedrock Knowledge Base instead of Twill's knowledge graph. It's a plain retrieval baseline for comparing answer quality with the assistant. It reports what each turn retrieved, and a second endpoint lists the documents the index can retrieve. Both are off unless an operator configures and enables them. `compose.yaml` doesn't pass their settings (`BEDROCK_KB_*`), so they're off in a standard installation.

## Requirements

### Requirement: A question is answered from retrieved passages

`/scripts/llm-api/tools/aws-claude-bedrock-kb.php` SHALL answer a question from passages retrieved out of a Bedrock Knowledge Base, without calling any knowledge-graph tool, and SHALL require the same signed-in user as the chat route. The answer SHALL stream in the format of the chat route, and authentication and model selection SHALL work the same way, so that a client for one route can read the other.

#### Scenario: A question is answered from the retrieval index

- **GIVEN** a configured knowledge base holding the same documents as the workspace
- **WHEN** a signed-in caller sends a question to the baseline route
- **THEN** the response streams an answer in the chat route's envelope, grounded in passages retrieved from that knowledge base, and no knowledge-graph tool is called

#### Scenario: An unauthenticated request is refused

- **WHEN** a request without a valid token reaches either baseline route
- **THEN** it is refused with the same typed error the chat route gives an unauthenticated caller, and no retrieval and no model call is made

### Requirement: The routes are off until enabled, and answer only for workspaces they are enabled for

Both routes SHALL remain unavailable until the instance explicitly enables them, and SHALL answer only for a workspace the instance has named as permitted. A request from a signed-in caller for any other workspace SHALL be refused, and a refusal SHALL NOT disclose what the knowledge base contains.

The index holds documents of the whole instance, and being signed in doesn't say which of them a user may read. The list of permitted workspaces is therefore the access control.

#### Scenario: Not enabled

- **WHEN** a signed-in caller reaches either route on an instance that has not enabled them
- **THEN** the request is refused, and no retrieval is performed and no document is named

#### Scenario: A workspace the routes are not enabled for

- **GIVEN** an instance that has enabled the routes for one workspace
- **WHEN** a signed-in caller requests an answer for a different workspace
- **THEN** the request is refused, and the response reveals nothing about what the knowledge base holds

### Requirement: The turn records what it retrieved, as its own kind of evidence

A turn SHALL report its retrieval on documented `retrieval` lines. The report SHALL carry a human-readable summary and the number of passages returned on every turn, and SHALL additionally carry the query that was issued and, for each passage, its identity, its position in the returned order and its retrieval score whenever the turn's trace was requested.

A traced turn is one that the caller requests with `debug`, or any turn when the instance's debug setting is on, as on the chat route.

A client that wants to know which documents a turn reached SHALL request the trace. An untraced turn says that it retrieved and not what, which doesn't mean that it found nothing.

#### Scenario: A traced turn reports its query and its passages

- **WHEN** a caller requests the turn's trace and the route retrieves passages
- **THEN** the response carries the query that was issued and, per passage, its identity, its position in the returned order and its score

#### Scenario: An untraced turn still reports that it retrieved

- **WHEN** the turn's trace is not requested
- **THEN** the response still reports that a retrieval happened and how many passages it returned, and omits the query and the per-passage detail

#### Scenario: The query issued is the question asked

- **WHEN** the route retrieves for a turn
- **THEN** the query it reports is the caller's own last message, unrewritten, and exactly one retrieval is performed for the turn

### Requirement: Retrieved passages are identified by object store key, not by knowledge-graph URI

Each reported passage SHALL be identified by the object store bucket and key of the document it came from, and SHALL NOT be identified by a knowledge-graph item URI. A passage whose origin is not an object store location SHALL be reported with its origin's kind named and no key, so that a consumer can count it as unresolved rather than lose it silently.

#### Scenario: A passage from an object store document

- **WHEN** the route reports a passage retrieved from a document held in the object store
- **THEN** the report names that document's bucket and key, and carries no knowledge-graph item URI

#### Scenario: A passage from another kind of origin

- **WHEN** the route reports a passage whose origin is not an object store location
- **THEN** the report names the kind of origin it had and carries no key, rather than omitting the passage or inventing a key for it

### Requirement: An empty retrieval is a result; an absent retrieval is a failure

A retrieval that returned no passages SHALL be reported as a completed retrieval carrying no passages, and the turn SHALL go on to answer. A retrieval that could not be performed SHALL NOT be reported as a completed retrieval, and SHALL end the turn as a failure.

#### Scenario: Nothing matched the query

- **WHEN** a retrieval completes and returns no passages
- **THEN** the response reports a completed retrieval with zero passages, and the turn still produces an answer

#### Scenario: The retrieval itself failed

- **WHEN** the retrieval cannot be performed
- **THEN** the response reports no completed retrieval and the turn ends with a typed failure

### Requirement: The route never reports a tool channel it does not have

The baseline route SHALL NOT emit any tool-call lifecycle report, under any circumstances, and SHALL refuse a request that asks it to configure tools rather than accepting the field and disregarding it.

#### Scenario: No tool lifecycle is reported

- **WHEN** any turn is served by the baseline route, traced or untraced, with or without passages
- **THEN** the response contains no tool-call lifecycle report of any kind

#### Scenario: A request that configures tools is refused

- **WHEN** a request to the baseline route carries a tool configuration or attachments
- **THEN** it is refused with a typed error before any retrieval or model call, rather than being served with the field disregarded

### Requirement: The model and the framing that served the turn are readable from the response

A turn SHALL expose, on request of the turn's trace, the model that actually served it and the system framing it actually ran under, through the same diagnostic as the chat route. The route SHALL frame its turns with its own retrieval-oriented system prompt by default, and SHALL accept a caller-supplied prompt that replaces it on the same terms the chat route accepts one.

#### Scenario: Model and framing are readable from a traced turn

- **WHEN** a caller requests the turn's trace
- **THEN** the response carries the model that served the turn and the system framing it ran under, in the same diagnostic the chat route uses

#### Scenario: The default framing is the route's own

- **WHEN** a turn is served with no caller-supplied system prompt
- **THEN** it is framed by the route's own retrieval-oriented prompt rather than by the workspace's tool-calling assistant persona

### Requirement: The retrieval index can be probed without generating an answer

A caller SHALL be able to request a turn that performs the retrieval, reports it, and ends without calling a model.

The request field `generate: false` asks for this. It shows whether a question has an answer in the indexed documents, with the same query and parameters as a turn that answers.

#### Scenario: A retrieval-only turn

- **WHEN** a caller asks for a turn without generation
- **THEN** the response reports the retrieval exactly as an answering turn would and ends without any model call, answer text or model diagnostic

### Requirement: The instance states which documents its retrieval index can retrieve

`/scripts/llm-api/tools/aws-claude-bedrock-kb-corpus.php` SHALL report the set of documents the knowledge base can retrieve, each identified by the object store key that identifies it in a retrieved passage, together with its indexing state where the index reports one. The report SHALL name which source it was derived from, and SHALL carry the outcome of the most recent ingestion beside it.

A client can thus check that the index holds the documents it expects, without cloud credentials of its own.

#### Scenario: The retrievable set is reported

- **WHEN** a signed-in caller asks the instance what its knowledge base can retrieve
- **THEN** the response lists each document by the object store key a retrieved passage would carry, states each document's indexing state where the index reports one, names the source the listing came from, and reports the most recent ingestion's outcome

#### Scenario: A document present but not indexed

- **WHEN** a document has been supplied to the knowledge base but its indexing did not succeed
- **THEN** the listing reports it with its unsuccessful state rather than reporting it as retrievable

### Requirement: A listing that cannot be completed is refused rather than truncated

The corpus listing SHALL be page-able to completion by the caller, and SHALL fail with a typed error when it cannot be completed. It SHALL NOT return a partial set that presents itself as the whole one.

#### Scenario: A corpus larger than one page

- **WHEN** the knowledge base holds more documents than one response carries
- **THEN** the response carries a continuation handle, and following it to exhaustion yields every document exactly once

#### Scenario: The listing breaks partway

- **WHEN** the listing cannot be completed
- **THEN** it fails with a typed error rather than returning the documents gathered so far as though they were all of them

### Requirement: An unconfigured index refuses both routes plainly

Where no knowledge base is configured for the instance, both routes SHALL refuse with a typed error naming the missing configuration, and SHALL NOT fall back to any other answering path or to any other index.

#### Scenario: No knowledge base configured

- **WHEN** a request reaches either route on an instance with no knowledge base configured
- **THEN** it is refused with a typed error naming the missing configuration, and no answer is produced from any other source

### Requirement: Failures are reported in the chat route's envelope and never break its framing

Every failure of either route SHALL be reported as a typed error in the same envelope the chat route uses, and the response body SHALL remain parseable in that envelope under every failure, including one that would otherwise be fatal. A failure detected before a response has begun SHALL also set a failing status; once a streamed response has begun, the failure SHALL be reported in the body. Neither route SHALL include the request payload in an error it returns.

#### Scenario: A failure before the response begins

- **WHEN** a request is refused before any part of a response has been produced
- **THEN** the response carries a failing status and a single typed error, and the request payload is not echoed back

#### Scenario: A failure partway through a streamed answer

- **WHEN** a failure occurs after answer text has begun streaming
- **THEN** the stream ends with a typed error in the same envelope, and the body remains parseable as a whole

### Requirement: Retrieved document text is exposed only on a traced turn

Retrieved passage text SHALL appear in a response only on a traced turn. On the retrieval report it SHALL appear only as a bounded excerpt that never splits a character. On a traced generating turn, the model diagnostic SHALL carry the retrieved passages in full, because it reports the messages the model was actually sent and the passages ground the last of them. The corpus listing SHALL NOT carry document text at all.

The excerpt only keeps the report readable. It doesn't keep passage text from the caller, because the model diagnostic carries it in full. Who may run a turn is decided by the list of permitted workspaces.

#### Scenario: Passage text on a traced turn

- **WHEN** a caller requests the turn's trace
- **THEN** each reported passage carries a bounded excerpt of its text, cut without splitting a character

#### Scenario: A traced generating turn discloses the grounding in full

- **WHEN** the trace is requested on a turn that generates an answer
- **THEN** the model diagnostic carries the retrieved passages in full, as the model received them, while the retrieval report still carries only excerpts

#### Scenario: No passage text otherwise

- **WHEN** the turn's trace is not requested, or a caller asks the instance what its knowledge base can retrieve
- **THEN** no document text appears in the response

### Requirement: Both routes are documented in the API contract

Both routes SHALL be documented in `twill-test/contracts/php-endpoints.yaml`, and the retrieval report in `docs/contracts/llm-chat-streaming-protocol.md`, including which of its parts appear only on a traced turn.

#### Scenario: Contract carries both routes

- **WHEN** an implementer reads `php-endpoints.yaml`
- **THEN** it has an entry for the answering route and an entry for the corpus listing route, each with its request shape, its responses and its failure cases

#### Scenario: Contract carries the retrieval report

- **WHEN** an implementer reads the streaming protocol contract
- **THEN** it describes the retrieval report and says which of its parts appear only on a traced turn
