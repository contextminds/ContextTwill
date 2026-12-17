# Document to Graph Extraction Specification

## Purpose

Turn one document or text into a graph: the entities it describes, the relationships between them, and what it says about items already in the knowledge base. `DocToGraph` in `twill-ml` does this.

## Requirements

### Requirement: Extraction runs in the background

`DocToGraph` SHALL accept a text or the key of a file in S3, start the extraction in the background, and return a task ID right away. `DocToGraphStatus` SHALL return the progress of the task: the log entries and partial results added since the last call, the current step, and the number of steps. When the extraction finishes, it SHALL return the graph and the summary of the document.

A finished task SHALL be reported once and then forgotten. A result that nobody asks for SHALL be kept for five minutes. Tasks live in memory, so a restart of the service loses them.

#### Scenario: Poll a running extraction

- **WHEN** a caller asks for the status of a running task twice
- **THEN** the second answer contains only log entries and partial results added after the first

#### Scenario: The extraction succeeds

- **WHEN** a caller asks for the status of a finished task
- **THEN** the answer contains the graph, the summary, and the time it finished
- **AND** the next call for the same ID ends with `NOT_FOUND`

#### Scenario: The extraction fails

- **WHEN** a step of the extraction fails
- **THEN** the status call ends with `INTERNAL` and the error message
- **AND** no partly finished graph is returned as the result

#### Scenario: Unknown task

- **WHEN** a caller asks for a task that doesn't exist or has expired
- **THEN** the call ends with `NOT_FOUND`

### Requirement: Supported sources

A file SHALL have the extension `.pdf`, `.txt`, or `.md`, in any letter case. PDF files go to the model as they are. Text and Markdown files SHALL be valid UTF-8. Other formats are converted before extraction, see [document-upload-ingestion](../document-upload-ingestion/spec.md).

A file SHALL have at most `MAX_FILE_BYTES` bytes, 15,000,000 by default. A larger file SHALL make the task fail. It SHALL NOT be cut.

#### Scenario: Extension in capitals

- **WHEN** the source is `REPORT.PDF`
- **THEN** it is processed as a PDF

#### Scenario: Unsupported extension

- **WHEN** the source is a file with another extension
- **THEN** the task fails before any model is called

#### Scenario: File over the limit

- **WHEN** the source has more than `MAX_FILE_BYTES` bytes
- **THEN** the task fails before any model is called

### Requirement: Extraction steps

The extraction SHALL run these steps in this order. Each step works with the result of the one before.

| Step | Runs when | Thinking option |
| --- | --- | --- |
| Entities | always | `kg_extraction_thinking` |
| Relationships between the entities | unless `relation_extraction` is false | `relation_extraction_thinking` |
| Mapping to existing items | the request asks for mapping | `mapping_llm_thinking` |
| Relationships to existing items | `relation_extraction_with_context` is true | `relation_extraction_with_context_thinking` |
| Status | `status_extraction` is true | `status_extraction_thinking` |
| Item summaries | `summary_extraction` is true | `summary_extraction_thinking` |
| Document summary | `doc_summary_extraction` is true | `doc_summary_extraction_thinking` |

The output limit of each step SHALL be `llm_max_output_tokens`, or `MAX_OUTPUT_TOKENS` when it isn't set, 12,000 by default. `language` sets the language of the output. Without it, the prompts ask for the main language of the document.

#### Scenario: Only the default steps

- **WHEN** a request has no options and doesn't ask for mapping
- **THEN** the graph has the entities and the relationships between them, and the summary is empty

### Requirement: Entities and relationships

The first step SHALL extract the entities of the document. Each has a name, an item type, a description, and properties that the prompt asks for. An entity without an item type SHALL become a `topic`. The next step SHALL find relationships between these entities.

Lines of a model's answer that can't be read SHALL be skipped and logged. A relationship whose ends aren't both known SHALL be left out.

#### Scenario: A document with connected entities

- **WHEN** a document describes entities and how they are connected
- **THEN** the graph contains the entities and the relationships between them

#### Scenario: One line of the answer is broken

- **WHEN** the model returns ten entities and one line isn't valid JSON
- **THEN** the graph contains the other nine

### Requirement: Mapping to existing items

When the request asks for mapping, the extraction SHALL look for existing items that are the same thing as an extracted entity. A matched entity SHALL take over the URI of the item, so that the document adds to that item instead of creating another one. Each entity SHALL be matched with at most one item, and each item with at most one entity.

[extraction-resource-mapping](../extraction-resource-mapping/spec.md) describes how candidates are found and scored. With `mapping_llm`, the model confirms them, and a candidate needs a score of at least `mapping_score_filter_llm`, 0.9 by default. Without it, the best candidate by similarity is used.

#### Scenario: The entity exists

- **WHEN** an extracted entity is the same thing as an item the user can see
- **THEN** the entity in the graph has the URI of that item

#### Scenario: Two entities match the same item

- **WHEN** the model confirms the same item for two entities
- **THEN** the entity with the higher score gets it, and the other one falls back to its next confirmed candidate or stays new

### Requirement: Relationships to existing items

With `relation_extraction_with_context`, the extraction SHALL find up to 100 items whose names are similar to the extracted entities, give them to the model with the document, and add the relationships the document supports. An existing item that gets a relationship SHALL be added to the graph, marked with the property `additionalEntity`. If no similar item is found, the step SHALL be skipped.

#### Scenario: The document refers to an existing item

- **WHEN** the document says that a new task belongs to a project that is already in the knowledge base
- **THEN** the graph contains the relationship from the task to that project

### Requirement: Status changes

With `status_extraction`, the extraction SHALL decide from the document what state each entity is in. For mapped entities the model also sees the current properties and notes of the item. It SHALL set only the properties listed under `includeMetadata` in `status-extraction-schema.json`. If the model gives a reason, it SHALL be kept in the property `statusChangedReason`, in the main language of the document. Entities the model doesn't mention SHALL stay unchanged.

#### Scenario: The document reports a change

- **WHEN** an open task is in the knowledge base and the document says it is done
- **THEN** the entity in the graph has the new status and the reason

### Requirement: Summaries

With `summary_extraction`, every entity mapped to an existing item that has more than one description to combine SHALL get a new summary in the property `summary`. Its current summary counts as one. What the new information changes about the entity in the real world, compared with what the current summary says, SHALL be kept in `summaryDiff`. It describes new events and changed facts or states, not changes of the wording. Entities that aren't mapped SHALL get no summary.

With `doc_summary_extraction`, the result SHALL contain a plain-text summary of the document of about `doc_summary_extraction_length` words, 200 by default.

#### Scenario: A document adds to an item

- **WHEN** an item has a summary and the document adds a new description of it
- **THEN** the entity has a summary that covers both, and a text about what changed for the entity in the real world

### Requirement: Prompts of the workspace template

Prompts and their schemas SHALL come from the folder named in `prompts_folder`. A file that isn't there SHALL be taken from `prompts/`, one file at a time. `additional_prompt_vars` SHALL be available as variables in the prompts. [customization-authoring.md](../../../docs/customization-authoring.md) describes the files and what each of them may change.

#### Scenario: A template has its own entity prompt only

- **WHEN** `prompts_folder` contains `kg-extraction.txt` and no other file
- **THEN** that prompt is used for the entities, and the default files are used for all other steps
