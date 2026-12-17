# Document Upload and Ingestion Specification

## Purpose

A member uploads one or more files, optionally into a folder and with a creation date, watches the state of each document and reviews the upload history of the workspace. This spec also covers how the ingestion endpoint (`/scripts/docmap-api/ingest_doc.php`) and its worker prepare a document for extraction.

## Requirements

### Requirement: Upload documents into the knowledge base

A workspace member SHALL be able to go to the upload page, select one or more files (by browsing or by dragging them onto the page), and submit them; each document then begins processing so its content becomes part of the workspace knowledge base.

- **FR-001**: The workspace environment MUST provide a dedicated document upload page reachable from the main menu.
- **FR-002**: Any workspace member MUST be able to upload documents; uploading itself MUST NOT require any folder permission.
- **FR-003**: The upload page MUST let a member select one or more files, both through a file picker and by dragging files onto the page.
- **FR-004**: The upload page MUST accept exactly the document formats the ingestion service accepts (see "Supported documents are prepared in the background"): PDF (`.pdf`), Word (`.doc`, `.docx`), Excel (`.xls`, `.xlsx`), PowerPoint (`.ppt`, `.pptx`), plain text (`.txt`) and Markdown (`.md`), recognized by the filename extension regardless of letter case. The file picker MUST offer the same set, and the page MUST show the accepted formats and the maximum size before a file is chosen. The page MUST reject any other format before upload with a clear error message that names the rejected extension and the accepted extensions.
- **FR-005**: The upload page MUST reject any file larger than 19 MB before upload with a clear error message. The ingestion endpoint itself accepts files of up to 20 MB and answers 413 for larger ones.
- **FR-013**: When several files are submitted, they MUST be sent one at a time, ordered by their confirmed creation date from the oldest to the newest; a file without a date MUST be sent last, and files with the same date MUST keep the order in which they were selected. The next file MUST be sent only after the previous one has finished uploading, successfully or not: a failed or cancelled upload MUST NOT stop the files behind it. A file still waiting its turn MUST show the Waiting state. Files submitted while earlier ones are still uploading, and retried uploads, MUST be queued behind the uploads already waiting. If the member's session expires during a batch, every file still waiting MUST be shown as Failed with the session-expiry reason instead of being sent; the member retries them after signing back in. Uploading MUST NOT block the interface; the member can keep working on the page and monitor every upload while the batch is sent.
- **FR-016**: When a document reaches Processed, its extracted content MUST become part of the workspace knowledge base and available to the dashboard, item details, and the assistant; a short delay before full availability is acceptable as long as the processing state reflects progress.

#### Scenario: Single file upload begins processing

- **GIVEN** a workspace member on the upload page
- **WHEN** they select a single supported file and submit it
- **THEN** the document appears in the list and shows a processing state that begins at Uploading

#### Scenario: Multiple files upload independently

- **GIVEN** a workspace member on the upload page
- **WHEN** they select several supported files at once and submit them
- **THEN** each document appears as its own entry with its own processing state, the files are sent one after another starting with the oldest confirmed date, and each file still waiting its turn shows Waiting until the previous file has finished uploading

#### Scenario: A failed upload does not stop the batch

- **GIVEN** a batch of files is being uploaded one at a time
- **WHEN** one of them fails to upload
- **THEN** it shows Failed with its reason and offers Retry, and the next file in the batch starts uploading

#### Scenario: A file without a date is sent last

- **GIVEN** a staged batch in which the member cleared one file's creation date
- **WHEN** the batch is submitted
- **THEN** every dated file is sent first, oldest to newest, and the undated file is sent after them

#### Scenario: A second batch waits for the first

- **GIVEN** a batch is still uploading
- **WHEN** the member submits another batch
- **THEN** the new files wait until every file already waiting has been sent, and no two files are ever sent at the same time

#### Scenario: Session expiry stops the rest of the batch

- **GIVEN** a batch is uploading one file at a time
- **WHEN** the member's session expires while a file is being sent
- **THEN** that file and every file still waiting show Failed with the session-expiry reason, no further file is sent, and each can be retried after signing back in

#### Scenario: Signing out drops files still waiting

- **GIVEN** files are waiting their turn to be sent
- **WHEN** the member signs out
- **THEN** the waiting files are never sent

#### Scenario: Drag and drop accepted like the picker

- **GIVEN** a workspace member on the upload page
- **WHEN** they drag files onto the page rather than using the file picker
- **THEN** the files are accepted the same way as through the picker

#### Scenario: Office documents accepted for upload

- **GIVEN** a workspace member on the upload page
- **WHEN** they select a Word, Excel, or PowerPoint file (`.doc`, `.docx`, `.xls`, `.xlsx`, `.ppt`, or `.pptx`, in any letter case) within the maximum size
- **THEN** the file is staged as ready to upload with no rejection, and submitting it starts processing exactly like a PDF

#### Scenario: Accepted formats are shown before choosing a file

- **GIVEN** a workspace member on the upload page
- **WHEN** they look at the drop area before choosing any file
- **THEN** it names the accepted formats — PDF, Word, Excel, PowerPoint, plain text, and Markdown — together with the maximum file size, in the member's interface language

#### Scenario: File picker offers only accepted formats

- **GIVEN** a workspace member on the upload page
- **WHEN** they open the file picker
- **THEN** the picker filters to the same set of extensions the page accepts, no more and no fewer

#### Scenario: Processed content available in the knowledge base

- **GIVEN** a document has finished processing
- **WHEN** the member views it
- **THEN** its state reads Processed and its content is available in the knowledge base

#### Scenario: Unsupported format rejected

- **WHEN** a file whose format is not among the accepted formats is selected (for example `.csv`, `.html`, `.odt`, an image, or an archive)
- **THEN** it is rejected before upload with a clear message naming its extension and the accepted extensions, and it is never submitted

#### Scenario: Oversized file rejected

- **WHEN** a file that exceeds the maximum size is selected
- **THEN** it is rejected before upload with a clear message and is never submitted

#### Scenario: Office upload refused when preprocessing is off

- **GIVEN** an installation with file preprocessing turned off
- **WHEN** a member submits a Word, Excel, or PowerPoint document
- **THEN** that upload shows as Failed with the server-rejection reason and offers Retry, while other uploads in the same batch are unaffected

#### Scenario: Knowledge base updates shortly after Processed

- **GIVEN** a document has reached Processed
- **WHEN** its content is not yet fully available in the knowledge base
- **THEN** a short delay is acceptable, provided the processing state reflects progress accurately

### Requirement: Track each document's processing state, including after leaving

After submitting, the member SHALL see each document move through its processing stages. Processing SHALL continue even if the member leaves the page, and returning — after a reload, later, or from another device — SHALL restore the current state of recently uploaded documents.

- **FR-009**: Each uploaded document MUST display its current processing state, which progresses through Uploading, Waiting for processing, Processing, Processed, or Failed.
- **FR-010**: A document in the Failed state MUST show the reason for failure where one is available.
- **FR-011**: In-flight file transfers MUST be owned by the app, not the upload page: navigating elsewhere within the app MUST NOT interrupt them, and server-side processing of already-transferred documents always continues regardless of what the member does. When the member attempts to reload or close the app while a transfer is still in flight, the browser's native leave confirmation MUST be shown. A transfer aborted by leaving anyway creates nothing, and the member has to submit the file again.
- **FR-012**: Returning to the upload page — after a reload, later, or from another device — MUST restore the current processing state of recently uploaded documents.
- **FR-017**: On a network interruption or a session expiry during upload, the document MUST be shown as Failed, and the member MUST be able to retry, after signing in again where needed. Uploads are never resumed automatically.

#### Scenario: State progresses through the processing stages

- **GIVEN** a document has been submitted
- **WHEN** its processing advances
- **THEN** its displayed state progresses through Uploading, Waiting for processing, Processing, and Processed as the work completes

#### Scenario: Leaving and returning restores state

- **GIVEN** documents are being processed
- **WHEN** the member leaves the upload page and returns
- **THEN** the current state of recently uploaded documents is restored without any re-upload

#### Scenario: State visible after reload or on another device

- **GIVEN** documents were uploaded from one device
- **WHEN** the member opens the upload page on another device or after a reload
- **THEN** the current processing states are shown there too

#### Scenario: Extraction failure shows Failed with a reason

- **GIVEN** a document's extraction fails
- **WHEN** the member views it
- **THEN** its state reads Failed and a reason is shown where one is available

#### Scenario: Network interruption during upload

- **WHEN** a network interruption occurs during an upload
- **THEN** the document is shown as Failed and the member can retry the upload

#### Scenario: Session expiry during upload

- **WHEN** the member's session expires during an upload
- **THEN** it is treated the same way as an interruption: the document shows Failed, the member retries the upload after signing back in, and there is no automatic resume

#### Scenario: Leaving mid-transfer

- **GIVEN** a file transfer is still in flight
- **WHEN** the member navigates elsewhere within the app, or attempts to reload or close the app
- **THEN** in-app navigation never interrupts the transfer, while reloading or closing first shows the browser's native leave confirmation; if the member leaves anyway, the aborted transfer creates nothing on the server, the file is simply not listed on return, and re-submitting it is the recovery

### Requirement: Choose a target folder and confirm each document's date

Before submitting, the member SHALL be able to optionally pick a target folder for the documents. Whenever one or more files are staged for upload, the member SHALL always see a list of those files, each showing a document creation date that the system pre-filled from that file; the member SHALL be able to correct any file's date individually before submitting, and dates are never shared across files — each file keeps its own.

- **FR-006**: A member MUST be able to optionally select a target folder for the uploaded documents, and the picker MUST offer only folders where the member may add documents.
- **FR-007**: If no target folder is selected, the uploaded documents MUST remain unassigned.
- **FR-008**: Whenever one or more files are staged for upload, the upload page MUST show the member a list of those files with each file's document creation date displayed individually, and the member MUST be able to change any file's date before submitting; the confirmed date MUST be used for that document's extracted items and notes.
- **FR-008a**: Each staged file's document creation date MUST be pre-filled from that file alone: from the date found in its content, then a date in its filename, then its modification date, then the current date. `document-date-inference` describes these sources.

#### Scenario: Folder picker offers only eligible folders

- **GIVEN** a member who can add documents to at least one folder
- **WHEN** they open the folder picker
- **THEN** only folders where they may add documents are offered

#### Scenario: Documents placed in the selected folder

- **GIVEN** a member has selected a target folder
- **WHEN** they submit the documents
- **THEN** the documents are placed in that folder

#### Scenario: No folder selected leaves documents unassigned

- **GIVEN** a member submits without selecting a folder
- **WHEN** the documents are created
- **THEN** the documents remain unassigned

#### Scenario: Each staged file shows its own pre-filled date

- **GIVEN** one or more files staged for upload
- **WHEN** the member views the staged-files list before submitting
- **THEN** each file shows its own document creation date, pre-filled from that file

#### Scenario: Changing one file's date affects only that file

- **GIVEN** several files staged at once
- **WHEN** the member changes the creation date shown for one file
- **THEN** only that file's date changes and every other file's date is unaffected

#### Scenario: Node notes dated by each document's confirmed date

- **GIVEN** a member accepts or corrects the creation dates shown for the staged files
- **WHEN** the documents are processed
- **THEN** each document's extracted node notes are dated according to that document's own confirmed date

#### Scenario: Member with no eligible folders

- **GIVEN** a member with no folders they can add to
- **WHEN** they use the upload page
- **THEN** the upload still works; the folder choice simply offers nothing and the document remains unassigned

#### Scenario: No discoverable date falls back to the current date

- **GIVEN** a staged file with no date in its content or filename and no usable modification date
- **WHEN** the member views its entry in the staged-files list
- **THEN** a pre-filled creation date — the current date — is still shown, and the member can edit it like any other file's date

### Requirement: Review the workspace upload history

A member SHALL be able to review the upload history for the whole workspace to see what has been uploaded, when, and whether it succeeded — regardless of who uploaded it.

- **FR-014**: The upload page MUST display the workspace's upload history, user-agnostic, showing every member's uploads for the current workspace, newest first. It MUST open with the newest 50 entries and offer a "Show more" control that extends the list to the newest 1,000.
- **FR-015**: Each upload-history entry MUST show the document name, the upload date, the processing state, and — once processing has finished — the processing time derived from the entry's processing start and finish times. While an entry is unfinished or failed, its processing state is shown instead of a duration.

#### Scenario: History shown newest first

- **GIVEN** a workspace with past uploads
- **WHEN** the member opens the upload page
- **THEN** the upload history is shown newest first

#### Scenario: History entry contents

- **GIVEN** the upload history is shown
- **WHEN** the member inspects an entry
- **THEN** it shows the document name, the upload date, and — for a finished entry — the processing time derived from the start and finish times, while an unfinished or failed entry shows its processing state instead

#### Scenario: History is user-agnostic

- **GIVEN** documents were uploaded by different members
- **WHEN** any workspace member views the history
- **THEN** all of the workspace's uploads are shown regardless of who uploaded them

#### Scenario: Show more reveals older entries

- **GIVEN** more than 50 past uploads
- **WHEN** the member chooses Show more
- **THEN** older entries are revealed, newest first, up to 1,000 entries

### Requirement: Accepted uploads process the same regardless of filename extension casing

The system SHALL process an uploaded document identically whether its original filename's extension is lowercase, uppercase, or mixed case, for every format FR-004 accepts. Extension casing MUST NOT cause an otherwise-acceptable, supported-format upload to fail during processing.

#### Scenario: Uppercase extension processes successfully

- **GIVEN** a workspace member uploads a supported document whose original filename has an uppercase or mixed-case extension (e.g. `Report.PDF`)
- **WHEN** the document is processed
- **THEN** it reaches Processed the same as an identically-formatted file whose filename had a lowercase extension, with no failure attributable to extension casing

#### Scenario: Mixed-case extension is not treated as unsupported

- **GIVEN** a workspace member uploads a document whose extension is one of the accepted formats but written in mixed case
- **WHEN** the upload is validated and then processed
- **THEN** it is accepted at upload (per FR-004) and its processing outcome does not differ from the same file with a lowercase extension

### Requirement: Supported documents are prepared in the background

The ingestion service SHALL accept plain-text (`.txt`), Markdown (`.md`), PDF (`.pdf`), Word (`.doc`, `.docx`), Excel (`.xls`, `.xlsx`), and PowerPoint (`.ppt`, `.pptx`) documents. Plain-text and Markdown documents MUST go directly to text extraction. PDF and Office documents MUST be stored as attachments of their graph and prepared by the queue worker before extraction. The setting `optimizeFiles` turns this preparation off; it's on by default.

#### Scenario: Plain-text document bypasses preprocessing

- **WHEN** a member uploads a `.txt` or `.md` document
- **THEN** the system queues it for text extraction without PDF optimization or compression

#### Scenario: PDF or Office upload returns before preprocessing

- **WHEN** a member uploads a supported PDF, Word, Excel, or PowerPoint document and file preprocessing is on
- **THEN** the system creates the graph, applies the optional folder assignment, uploads the source attachment, queues processing, and returns the task information without waiting for optimization or compression

#### Scenario: Office document is rejected when preprocessing is unavailable

- **WHEN** a member uploads a Word, Excel, or PowerPoint document and file preprocessing is off
- **THEN** the upload is rejected before a graph is created, because extraction can't read Office formats

#### Scenario: PDF falls back to direct extraction when preprocessing is unavailable

- **WHEN** a member uploads a PDF and file preprocessing is off
- **THEN** the uploaded PDF is used directly as the extraction input

### Requirement: PDF and Office preprocessing selects one complete extraction input

For each PDF or Office document with preprocessing on, the worker SHALL have the backend convert the document to PDF and split it into parts. A part has at most 15 MB and 50 pages and repeats two pages of the previous part. The setting `docmap_optimize` changes these limits, and an ingestion request can lower them for its document. The worker MUST then choose exactly one file as the input of the extraction, depending on the number of PDFs returned.

#### Scenario: One optimized PDF is extracted directly
- **WHEN** optimization returns exactly one valid optimized PDF
- **THEN** the system skips compression and uses that PDF as the input

#### Scenario: Multiple optimized PDFs are compressed before extraction
- **WHEN** optimization returns between two and twenty valid optimized PDFs
- **THEN** the worker has all of them compressed, in order, into one Markdown document and uses that document as the input

#### Scenario: Compression has an output limit
- **WHEN** several optimized PDFs require compression
- **THEN** the result has at most 150,000 tokens, with at most 15,000 per part, unless the request set lower limits
- **AND** compression uses the compression model of the configured model family, whatever model the extraction uses

#### Scenario: Optimization returns no usable input
- **WHEN** optimization returns no files or an invalid file entry
- **THEN** document processing fails without starting graph extraction

#### Scenario: Split limit is exceeded
- **WHEN** optimization returns more than twenty optimized PDFs
- **THEN** document processing fails without requesting compression or starting graph extraction

#### Scenario: Compression fails
- **WHEN** compression does not return a Markdown file in time
- **THEN** document processing fails without starting graph extraction

### Requirement: Derived extraction input does not replace source attachment identity

The ingestion service SHALL keep the name of the uploaded file apart from the name of the file that extraction reads. Extracted items and document links MUST refer to the uploaded file, even when extraction read an optimized PDF or compressed Markdown.

#### Scenario: Compressed input preserves original attachment link

- **WHEN** a source Office document is compressed to Markdown and successfully extracted
- **THEN** the resulting graph links to the uploaded Office attachment rather than to the Markdown

### Requirement: A failed document is not retried automatically

When any step of processing fails, the task SHALL end as failed after that one attempt, and the graph created for the document SHALL be deleted. A task whose worker was lost or that ran longer than the configured time limit SHALL end the same way, so that the next document of the workspace can be processed.

#### Scenario: Preprocessing failure is final

- **WHEN** optimization or compression fails
- **THEN** the document is shown as Failed, its graph is deleted and processing isn't repeated

#### Scenario: Lost worker

- **WHEN** a worker stops while it processes a document and sends no heartbeat for the configured time (about 15 minutes by default)
- **THEN** another worker marks the task as failed and deletes its graph

### Requirement: One document of a workspace is processed at a time

The queue SHALL process the documents of one workspace one after another, in the order in which they were uploaded. Documents of different workspaces MAY be processed at the same time when several workers run.

#### Scenario: Several documents in one workspace

- **GIVEN** a member uploaded three documents
- **WHEN** the first one is being processed
- **THEN** the other two wait, and the second starts when the first has finished or failed

### Requirement: Task detail reports active preprocessing phases

The task-detail endpoint (`/scripts/docmap-api/mapping-result.php`) SHALL distinguish a task that waits in the queue from one that a worker is processing. For the latter, the response SHALL have `state: inProgress` and MAY include `phase: optimizing`, `phase: compressing`, or `phase: extracting`.

#### Scenario: Claimed document is being optimized

- **WHEN** a worker is waiting for a document's optimization to finish
- **THEN** the endpoint returns `state: inProgress` with `phase: optimizing`

#### Scenario: Optimized splits are being compressed

- **WHEN** optimization produced several parts and they're being compressed
- **THEN** the endpoint returns `state: inProgress` with `phase: compressing`

#### Scenario: Extraction starts after preprocessing

- **WHEN** the input of the extraction is ready
- **THEN** the worker records `phase: extracting` before it starts the extraction

#### Scenario: Pending task remains waiting

- **WHEN** no worker has started on a task yet
- **THEN** the endpoint returns `state: waiting`

### Requirement: Cancel an upload that is waiting or in flight

The member SHALL be able to cancel an upload that has not finished sending, and then retry it.

- **FR-018**: Every upload that is waiting its turn or is being sent MUST offer a Cancel control. Cancelling a waiting file MUST remove it from the queue so that it is never sent; cancelling the file being sent MUST stop its transfer and let the next waiting file start. A cancelled upload MUST show Failed with the reason "Upload cancelled." and MUST offer Retry, which queues it again behind the uploads already waiting. Cancel MUST NOT be offered once the server has accepted the file, nor on a failed upload. Cancelling stops only the browser's transfer. If the file had already fully reached the server, the server can still process it, and a retry can then create a second copy. The page offers no way to cancel a document that the server has accepted; the API does (see `document-task-cleanup`).

#### Scenario: Cancel a file waiting its turn

- **GIVEN** a batch is uploading and a file is still waiting its turn
- **WHEN** the member cancels that file
- **THEN** it is never sent, it shows Failed with the reason "Upload cancelled." and offers Retry, and the rest of the batch continues

#### Scenario: Cancel the file being sent

- **GIVEN** a file is uploading
- **WHEN** the member cancels it
- **THEN** its transfer stops, it shows Failed with the reason "Upload cancelled." and offers Retry, and the next waiting file starts uploading

#### Scenario: Retry a cancelled upload

- **GIVEN** a cancelled upload
- **WHEN** the member chooses Retry
- **THEN** the file is queued again behind any uploads already waiting and is sent when its turn comes

#### Scenario: No Cancel once the server has the file

- **WHEN** a file's upload has been accepted by the server, or has failed
- **THEN** no Cancel control is offered for it

#### Scenario: Cancelling after the file reached the server

- **GIVEN** a file's bytes had already fully reached the server when the member cancelled it
- **WHEN** the server goes on to process it
- **THEN** the document can still appear in the upload history, and retrying the cancelled upload can create a second copy

### Requirement: Uploads leave extraction options to the backend

The upload page MUST NOT send the extraction `options` field. The ingestion endpoint SHALL apply its own defaults to every document uploaded from the page.

#### Scenario: Upload request carries no extraction options

- **GIVEN** a workspace member on the upload page
- **WHEN** they submit a supported file
- **THEN** the ingestion request contains the file and the workspace, plus the folder and creation date when present, and contains no `options` field

#### Scenario: Retried upload carries no extraction options

- **GIVEN** an upload that failed
- **WHEN** the member retries it
- **THEN** the new ingestion request contains no `options` field

### Requirement: Documents written by the assistant get the same extraction options as uploads

A document that the assistant writes with `knowledge_base_write` SHALL be extracted with the same options as a plain-text or Markdown document uploaded to the same workspace without an `options` field. Both SHALL start from the ingestion endpoint's one set of default options, `docmap-api/settings/default_llm_options.json.php`, and both SHALL get the workspace's bundle options and the extraction model in the same way. When the default options cannot be read, the write SHALL fail with an error, without creating a graph or queuing a task, and SHALL NOT fall back to another set of options.

#### Scenario: Written and uploaded text are extracted alike

- **GIVEN** a workspace
- **WHEN** the assistant writes a document with `knowledge_base_write`, and a member uploads the same text as a `.md` file
- **THEN** both queued tasks carry the same extraction options

#### Scenario: The default options cannot be read

- **GIVEN** the default options file is missing or holds no JSON object
- **WHEN** the assistant writes a document with `knowledge_base_write`
- **THEN** the tool result contains an error, and no graph is created and no task is queued

### Requirement: The ingestion response depends on the document type
For a plain-text or Markdown document, the success response SHALL contain `taskId` without `graphId` and `accessibleUrl`. For a PDF or Office document it SHALL contain all three. Both MAY contain `warnings`. The schema in `twill-test/contracts/php-endpoints.yaml` SHALL describe the two as separate variants that never both match.

#### Scenario: Complete PDF or Office response
- **WHEN** a response contains `taskId`, `graphId` and `accessibleUrl`
- **THEN** only the PDF/Office variant matches

#### Scenario: Text response
- **WHEN** a response contains `taskId` without `graphId` and `accessibleUrl`
- **THEN** only the text variant matches

#### Scenario: Incomplete response
- **WHEN** a response contains `taskId` and only one of `graphId` and `accessibleUrl`
- **THEN** neither variant matches

### Requirement: Optional preprocessing query parameters
The ingestion endpoint SHALL accept the optional integer query parameters `maxDocSize`, `maxPages`, `overlappingPages`, `maxOutputTokensPerChunk` and `maxOutputTokens` for PDF and Office preprocessing. A supplied value SHALL affect only that document. For an omitted one the configured default applies.

#### Scenario: Small overlapping document request
- **WHEN** ingestion receives `?maxPages=3&overlappingPages=2&maxOutputTokensPerChunk=2048&maxOutputTokens=4096` and none of the values is above its limit
- **THEN** its preprocessing uses those four values and the default size limit
- **AND** another request without these parameters uses the defaults

### Requirement: Preprocessing parameters are validated first
A supplied value SHALL be a decimal integer, positive (`overlappingPages` may be 0) and no greater than the configured default. Any other value SHALL give HTTP 400 with the name of the parameter, before a graph, an attachment or a task is created.

#### Scenario: A value above the limit
- **WHEN** `maxPages` is greater than the configured page limit, or a token limit is greater than its default
- **THEN** ingestion returns 400 naming the parameter and creates nothing

#### Scenario: A value that isn't an integer
- **WHEN** a parameter contains an empty string, text, a fraction, exponent notation, a negative value or an array
- **THEN** ingestion returns 400 and creates nothing

#### Scenario: Zero overlap is valid
- **WHEN** `overlappingPages=0` is supplied
- **THEN** ingestion accepts it and the parts don't overlap

#### Scenario: The document isn't preprocessed
- **WHEN** a parameter is supplied for a plain-text or Markdown document, or when preprocessing is off
- **THEN** ingestion returns 400 and says that the parameter needs PDF or Office preprocessing

### Requirement: Document processing uses the models of the configured family

When a request names no extraction model, extraction SHALL use the extraction model of the configured `BEDROCK_MODEL_FAMILY`: Sonnet for `claude`, `gpt_sol` for `openai` and `litellm_pro` for `litellm`. Compression SHALL always use the family's compression model: Haiku, `gpt_luna` or `litellm_basic`. A model named in the request's `options` SHALL be used for extraction unchanged. PHP SHALL pass model aliases to the backend and needs no model IDs for them. An unknown family SHALL produce a configuration error and SHALL NOT select another family. With `LLM_MOCK` on, both steps SHALL use the mock.

#### Scenario: The family selects both models

- **WHEN** `BEDROCK_MODEL_FAMILY` is `litellm` and a document needs compression
- **THEN** `litellm_basic` compresses it and `litellm_pro` extracts it

#### Scenario: No family configured

- **WHEN** `BEDROCK_MODEL_FAMILY` is empty or absent
- **THEN** extraction uses Sonnet and compression uses Haiku

#### Scenario: A model named in the request

- **WHEN** a request names an extraction model and the document needs compression
- **THEN** extraction uses the named model and compression uses the family's compression model

#### Scenario: Unknown family

- **WHEN** `BEDROCK_MODEL_FAMILY` has an unknown value
- **THEN** the endpoint reports a configuration error that names the setting, and no model is called

#### Scenario: The family changes while a document waits

- **WHEN** a document was queued before the family was changed
- **THEN** extraction uses the model chosen at upload, and compression uses the new family's model
