# AI Assistant Specification

## Purpose

The AI assistant: a chat over the workspace knowledge base that answers in progressively rendered, formatted text with inline links to the items it used, offers predefined tasks, asks explicit confirmation before writing to the knowledge base, supports file attachments, and stores/browses past sessions.

## Requirements

### Requirement: Ask a question and get a traceable, formatted answer

A workspace member SHALL be able to open the assistant page, type a question about the workspace, and read a well-formatted answer that appears progressively as it is produced. While the answer is still being produced, a short activity indicator SHALL tell the member the assistant is working (and, when known, what it is doing). Every knowledge-base item the answer mentions SHALL be an inline link; the member SHALL be able to open one and inspect that item beside the conversation without losing their place. When the knowledge base has no answer, the assistant SHALL say so plainly rather than inventing one.

- **FR-001**: The workspace environment MUST provide a dedicated AI assistant page, reachable from the main navigation, with a conversation thread and a message input.
- **FR-002**: The assistant MUST answer natural-language questions and tasks about the current workspace knowledge base, scoped to the content the member can access in the active workspace.
- **FR-003**: The assistant's answers MUST be rendered with structured formatting (headings, lists, tables, emphasis).
- **FR-004**: The answer MUST render progressively as it is produced. A formatting element that has not fully arrived MUST NOT be rendered until it is complete, for example a link or a table row cut off mid-arrival.
- **FR-005**: While an answer is being produced, the system MUST display a progress indicator — a generic "Thinking..." state, or a brief description of the current activity when the assistant reports one — so the member understands why they are waiting.
- **FR-006**: The member MUST be able to continue browsing item details in the sidebar while an answer is still being produced.
- **FR-006a**: While an answer is being produced, the message input MUST be disabled and a stop control MUST be offered that cancels the in-progress answer. The member MUST NOT be able to send a second message while a turn is running. The input MUST be re-enabled as soon as the turn ends — whether it ended by completion, by error, by the member stopping it, or by the assistant asking a question (FR-012b).
- **FR-007**: Every reference to a knowledge-base item in an answer MUST be rendered as an inline link, and activating it MUST open that item's detail in a sidebar beside the conversation without leaving the chat.
- **FR-008**: Every answer MUST remain traceable to the node notes it rests on: the member MUST always be able to open and inspect those source node notes.
- **FR-009**: The assistant MUST NOT present invented content as fact; when the knowledge base contains no answer, the system MUST render that no-answer response and any expressed uncertainty faithfully, together with source links, rather than hiding or smoothing them.
- **FR-018**: The member MUST be able to copy the content of a finished assistant message. The copy is the message's Markdown source.
- **FR-024a**: The assistant's answer MUST come back in the language the member wrote in. The frontend MUST NOT send a locale with the request and MUST NOT add language instructions to the member's message. A predefined task carries its language in its own localized prompt. The interface around the conversation (input, controls, status labels, errors) uses the member's interface language.

#### Scenario: Question answered progressively

- **GIVEN** the member is on the assistant page with a message input
- **WHEN** they submit a natural-language question
- **THEN** the answer appears in the conversation and renders progressively as it is produced

#### Scenario: Progress indicator while answering

- **GIVEN** an answer is still being produced
- **WHEN** the member looks at the conversation
- **THEN** a progress indicator is shown (for example "Thinking...", or a brief description of the current activity when the assistant reports one) so the member understands why they are waiting

#### Scenario: Partial formatting held back

- **GIVEN** an answer contains a partial formatting element as it is being produced (for example a link or a table row that has not fully arrived)
- **WHEN** the member reads the answer
- **THEN** that element is not rendered until it has arrived completely, so the member never sees a broken link or malformed table

#### Scenario: Inline reference opens item detail

- **GIVEN** an answer references a knowledge-base item
- **WHEN** the member activates that inline reference
- **THEN** the item detail opens in a sidebar beside the conversation without leaving the chat

#### Scenario: No answer in the knowledge base

- **GIVEN** the knowledge base contains no answer to the question
- **WHEN** the answer is produced
- **THEN** the assistant states that it has no answer and points to sources, and never presents invented content as fact

#### Scenario: Input disabled with stop control while answering

- **GIVEN** an answer is still being produced
- **WHEN** the member looks at the message input
- **THEN** it is disabled and a stop control is offered; activating it ends the answer and re-enables the input

#### Scenario: Referenced item cannot be opened

- **WHEN** the member activates an inline item reference for an item they cannot access or that cannot be resolved
- **THEN** an explanatory message is shown in the sidebar (see `item-detail-sidebar`)

#### Scenario: Copying an answer

- **GIVEN** an assistant message in the conversation
- **WHEN** the member copies it
- **THEN** the Markdown source of the message is copied

### Requirement: Answer the assistant's confirmation request before it writes

When, during a conversation, the assistant determines that new information should be stored in the knowledge base, it asks the member first instead of writing silently. The conversation SHALL show what would be recorded and where it belongs — including links to existing related items — together with the offered answers as buttons. The member reads the request and picks an answer; that answer SHALL go straight back to the assistant, which then performs or skips the write and reports what happened, and the member SHALL read that reported outcome in the same conversation.

The frontend presents the assistant's request and sends the member's answer back. It SHALL never write to the knowledge base itself, and it SHALL never infer or anticipate an outcome: it renders what the assistant reports. The chat endpoint and its tools own the write and the report about it.

- **FR-012**: When the assistant asks the member to confirm storing new information, the system MUST present that request in the conversation as structured content — what would be recorded and where it belongs, including links to existing related items — together with the assistant's offered answers rendered as activatable buttons.
- **FR-012a**: The assistant MAY ask the member any structured question, not only a write confirmation. The system MUST render every such request the same way: its offered answers as buttons, with one or several answers allowed as the request says. While a question is open, the member MAY type an answer in the message input instead.
- **FR-012b**: While a request is displayed and unanswered, the system MUST show that the assistant is waiting for the member's answer and MUST NOT leave a progress indicator running; once answered, the request MUST NOT be activatable again.
- **FR-013**: When the member answers a request, the system MUST send exactly the answer(s) they chose back to the assistant as the member's reply in the same conversation. The system MUST NOT write to the knowledge base itself, and MUST NOT treat a request as answered until the member acts.
- **FR-014**: After the member answers, the system MUST display the outcome the assistant reports — including, for a confirmed write, its summary of what was recorded and its note that the new content becomes available for retrieval within a few minutes.
- **FR-015**: The system MUST NOT infer, synthesize, or optimistically display any write outcome. A "recorded", "nothing was recorded", or "failed" state MUST appear only because the assistant reported it.
- **FR-016**: When the assistant reports that a write failed after the member confirmed it, the system MUST render that failure clearly in the conversation so the member is never led to believe content was stored when it was not.

#### Scenario: Confirmation request rendered with answer buttons

- **GIVEN** the assistant asks the member to confirm a write
- **WHEN** the request arrives
- **THEN** the conversation shows what would be recorded and where it belongs (including links to related existing items) together with the offered answers as activatable buttons

#### Scenario: Assistant visibly waiting for the answer

- **GIVEN** a confirmation request is displayed and not yet answered
- **WHEN** the member looks at the conversation
- **THEN** it is clear the assistant is waiting for their answer and no progress indicator is left running

#### Scenario: Chosen answer sent back

- **GIVEN** a confirmation request is displayed
- **WHEN** the member activates one of the answer buttons
- **THEN** exactly that answer is sent back to the assistant as the member's reply, the request is no longer activatable, and the conversation continues

#### Scenario: Typed answer sent back

- **GIVEN** a confirmation request is displayed
- **WHEN** the member types their own answer in the message input instead of activating a button
- **THEN** the typed answer is sent as the member's reply and the request is no longer activatable

#### Scenario: Reported outcome displayed

- **GIVEN** the member has answered
- **WHEN** the assistant reports the outcome — recorded (with its summary and the note that new content becomes available for retrieval within a few minutes), not recorded, or failed
- **THEN** the conversation displays that reported outcome, and never an outcome the frontend inferred

#### Scenario: Declined write

- **WHEN** the member answers a confirmation request with a declining answer
- **THEN** the declining answer is sent back to the assistant like any other answer, and the conversation then shows the assistant's acknowledgement

#### Scenario: Write failure after confirmation

- **WHEN** the assistant reports a failure after the member confirmed the write
- **THEN** the failure is rendered clearly as not stored; the member is never left believing content was saved

#### Scenario: Answering an already-answered request

- **GIVEN** the member has answered a confirmation request
- **WHEN** they return to that request in the conversation
- **THEN** its buttons are no longer activatable, so the same request cannot be answered twice

#### Scenario: Request offering several answers

- **GIVEN** a request permits choosing more than one answer
- **WHEN** the member chooses several
- **THEN** all chosen answers are sent back together

#### Scenario: Request text already present in the conversation

- **GIVEN** the assistant's question is part of the streamed answer text
- **WHEN** the request is rendered
- **THEN** the buttons attach to that text rather than repeating the question a second time

### Requirement: Use predefined tasks and attach files

On a new or empty chat the member SHALL see one-click suggestions — the predefined tasks configured for the workspace and offered to users, each a short label. Selecting one SHALL start the conversation with that task's prompt, so the member does not have to phrase a good question from scratch. For questions that reference outside material, the member SHALL be able to attach one or more local files to a message before sending it; the assistant SHALL take the attached files into account when answering, and the member SHALL be able to remove an attachment they added before sending.

- **FR-010**: The chat MUST offer the workspace's predefined tasks, a configured ordered list of label plus prompt, as one-click suggestions on a new or empty chat and beside the chat history. It MUST offer only the tasks that the configuration makes available to users. A task reserved for agents (an assistant skill) MUST NOT appear as a suggestion. A workspace without predefined tasks shows none.
- **FR-011**: Selecting a predefined task MUST send that task's prompt as the member's message, without further typing.
- **FR-019**: The member MUST be able to attach one or more local files to a message before sending it, and MUST be able to remove an attachment they added before the message is sent; the answer MUST take the attached files into account.
- **FR-020**: The system MUST accept PDF, CSV, DOC, DOCX, XLS, XLSX, HTML, TXT and MD files of up to 4.5 MB. It MUST reject an unsupported or oversized file before sending with a clear message, and the message can still be sent without it.
- **FR-024**: The predefined tasks — those available to users — and the set of accessible knowledge-base content MUST be determined per workspace, so switching workspace changes the offered tasks and the knowledge the assistant answers from.

#### Scenario: Predefined tasks offered on a new chat

- **GIVEN** a new or empty chat and predefined tasks configured for the workspace
- **WHEN** the member views the chat
- **THEN** the tasks available to users are offered as one-click suggestions, each with its label

#### Scenario: Agent-only task never appears as a suggestion

- **GIVEN** a workspace whose configured tasks include one reserved for agents
- **WHEN** the member views a new or empty chat
- **THEN** that task is not among the suggestions, and the assistant may still use it as a skill while answering

#### Scenario: Selecting a task starts the conversation

- **GIVEN** predefined tasks are offered
- **WHEN** the member selects one
- **THEN** the conversation starts with that task's prompt

#### Scenario: Attachments added and removable before sending

- **GIVEN** the member is composing a message
- **WHEN** they attach one or more supported local files
- **THEN** the attachments are associated with the message before it is sent and the member can remove any attachment before sending

#### Scenario: Answer accounts for attachments

- **GIVEN** a message has attachments
- **WHEN** the member sends it
- **THEN** the answer takes the attached files into account

#### Scenario: Unsupported or oversized file rejected

- **WHEN** the member attaches a file whose format is not supported or that is larger than 4.5 MB
- **THEN** the file is rejected with a clear message and the message can still be sent without it

### Requirement: Browse, continue, and manage past chat sessions

A member who talked to the assistant earlier SHALL be able to pick up where they left off. They SHALL be able to start a new chat when they want a clean thread, browse the history of previous sessions, open one to see its full conversation, continue it with a new message, and delete sessions they no longer need.

- **FR-021**: The member MUST be able to start a new chat and browse the history of previous chat sessions.
- **FR-021a**: Starting a new chat MUST only clear the conversation thread. A stored session MUST be created when the first answer completes, not earlier. The history therefore never lists an empty session, and a first exchange that fails or is stopped leaves no stored session behind.
- **FR-022**: Opening a previous session MUST display its full conversation, and the member MUST be able to continue it with a new message. Sessions belong to one member and one workspace and are stored by the backend, so they are available after a reload and on another device.
- **FR-023**: The member MUST be able to delete a previous chat session, after which it no longer appears in the history.

#### Scenario: New chat creates no stored session yet

- **GIVEN** the member is on the assistant page
- **WHEN** they start a new chat
- **THEN** an empty conversation thread is presented and no stored session exists yet; it is created when the first answer completes

#### Scenario: History lists past sessions

- **GIVEN** the member has previous chat sessions
- **WHEN** they browse the history
- **THEN** past sessions are listed and can be opened

#### Scenario: Reopen and continue a session

- **GIVEN** the member opens a previous session
- **WHEN** it loads
- **THEN** its full conversation is displayed and the member can continue it with a new message

#### Scenario: Delete a session

- **GIVEN** a previous session is listed
- **WHEN** the member deletes it
- **THEN** it no longer appears in the history

#### Scenario: Empty history

- **GIVEN** a member with no previous sessions
- **WHEN** they view the history
- **THEN** an empty history state is shown, and starting a new chat still works

#### Scenario: New chat abandoned

- **WHEN** the member starts a new chat and leaves without sending anything
- **THEN** nothing is stored, so the history is unchanged and never accumulates empty sessions

### Requirement: Answer failures are visible, retryable, and never misclassified

A failed or interrupted answer SHALL never fail silently or be misrepresented: a service error or timeout SHALL be reported inside the conversation with a retry, text from an answer that ended early SHALL stay visible marked as incomplete without reaching stored history, and failure SHALL be determined only from how the response was delivered — never from what the assistant's message says.

- **FR-017**: When answer generation fails with a service error or times out, the system MUST report the failure in the conversation and offer the member a way to retry. A turn times out when the response sends nothing for 20 seconds.
- **FR-017a**: When an answer ends before it is complete — because the member stopped it or because the stream failed — the text already rendered MUST remain visible and MUST be marked as incomplete, and it MUST NOT be persisted to the stored session. A reopened session therefore never presents a truncated answer as a complete one.
- **FR-017b**: The system MUST determine that an answer failed only from how the response was delivered: the assistant service rejecting the request, an `error` line in the stream, or the response ending before the answer completed. It MUST NOT classify failure by inspecting what the assistant's message says, so a legitimate answer is never hidden behind an error state.

#### Scenario: Service error or timeout while answering

- **WHEN** a service error or timeout occurs while answering
- **THEN** the failure is reported inside the conversation with the option to retry, rather than silently dropping the answer or leaving a progress indicator running forever

#### Scenario: Answer ended early

- **GIVEN** text was produced before a member-initiated stop or a stream failure
- **WHEN** the answer ends early
- **THEN** the text stays on screen marked incomplete, but it is not stored, so it is gone when the session is reopened later

#### Scenario: Answer resembling an error

- **GIVEN** an assistant message whose text reads like an error report
- **WHEN** it is delivered as an ordinary successful response
- **THEN** it is still shown as an answer; only a failed or truncated response produces the error state with retry

### Requirement: Session expiry never discards a typed draft

A message the member has typed but not yet sent SHALL survive session expiry and a page reload. Files attached to the draft are not kept.

- **FR-025**: When the member's session expires while a message is typed but not yet sent, the typed text MUST be kept in the browser and restored after the member signs in again.

#### Scenario: Session expiry with a typed, unsent message

- **GIVEN** the member has typed a message but not yet sent it
- **WHEN** their session expires and they sign in again
- **THEN** the typed text is restored and the member can send it
