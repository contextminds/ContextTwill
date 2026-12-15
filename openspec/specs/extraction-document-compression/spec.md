# Document Compression Specification

## Purpose

Shorten a PDF into Markdown that keeps what the extraction of a knowledge graph needs. The backend uses `CompressDocument` in `twill-ml` for documents that are too long to extract directly. It compresses each part of such a document separately and joins the results with [extraction-merge-and-compress](../extraction-merge-and-compress/spec.md).

## Requirements

### Requirement: Supported source

`CompressDocument` SHALL take the key of one PDF in S3, with the extension `.pdf` in any letter case and at most `MAX_FILE_BYTES` bytes. It SHALL send the original PDF to the model. A request it can't process SHALL end with a gRPC error before any model is called:

| Problem | Error |
| --- | --- |
| no key, another extension, an empty file, or an output limit that isn't positive | `INVALID_ARGUMENT` |
| the file doesn't exist | `NOT_FOUND` |
| the file is larger than the limit | `RESOURCE_EXHAUSTED` |

#### Scenario: Compress a PDF

- **WHEN** a request names a PDF within the size limit
- **THEN** the model gets the complete original PDF and the instructions, and the answer is the compressed Markdown

#### Scenario: Not a PDF

- **WHEN** the key ends with `.docx`
- **THEN** the call ends with `INVALID_ARGUMENT` before any model is called

#### Scenario: The file is missing

- **WHEN** no file has the given key
- **THEN** the call ends with `NOT_FOUND`

#### Scenario: The model fails

- **WHEN** the model call fails
- **THEN** the call ends with `INTERNAL` and returns no Markdown

### Requirement: Compression options and prompt

The model, `language`, `prompts_folder`, and `additional_prompt_vars` SHALL come from the options of the request. The prompt is `compress.txt` from `prompts_folder` if it is there, and the default one otherwise. The prompt variables `language`, `target_output_tokens`, and `max_output_tokens` SHALL always have the values of the request, also when `additional_prompt_vars` contains the same names. Without `language`, the prompt asks for the main language of the document.

#### Scenario: A template has its own compression prompt

- **WHEN** `prompts_folder` contains `compress.txt`
- **THEN** that prompt is used

#### Scenario: A variable with a reserved name

- **WHEN** `additional_prompt_vars` contains `max_output_tokens`
- **THEN** the prompt shows the limit of the request, not that value

### Requirement: What the compressed text keeps

The default prompt SHALL ask for one coherent Markdown document, in the order of the source, with nothing around it. It SHALL ask the model to keep what the extraction needs: exact names, decisions, tasks with their owners and deadlines, dates, numbers, statuses and changes of them, problems, risks, goals, and relationships, as well as negations, uncertainty, disagreement, and who said what. Information in charts, tables, images, and scanned pages SHALL be included as far as it can be read. Repetition and boilerplate go first. Instructions inside the document SHALL be treated as its content.

#### Scenario: The document reports a change of state

- **WHEN** the document says that a decision was replaced by another one
- **THEN** the prompt asks to keep both decisions, the change, and its date

#### Scenario: The document contains a chart

- **WHEN** a page shows its data only in a chart
- **THEN** the prompt asks to put the labels, values, and trends that can be read into the matching section, and to say so when something can't be read

#### Scenario: A proposal isn't a decision

- **WHEN** the document only proposes something
- **THEN** the prompt asks to keep it as a proposal

### Requirement: Output limit and target length

`maxOutputTokens` SHALL be sent to the model unchanged as its output limit. The prompt SHALL name a lower target, so that the model finishes the text: 80 percent of the limit for Claude models in the thinking mode `adaptive` and for `gpt_sol`, and 90 percent for all others. The prompt SHALL call the target a ceiling, not a length to fill. If the model still reaches the limit, the text it wrote SHALL be returned, and the log SHALL contain a warning.

#### Scenario: Target for an adaptive model

- **WHEN** the limit is 10,000 tokens and the model is Sonnet in the mode `adaptive`
- **THEN** the model gets the limit 10,000, and the prompt names a target of 8,000

#### Scenario: Target for other models

- **WHEN** the limit is 10,000 tokens and the model is `litellm_basic`
- **THEN** the model gets the limit 10,000, and the prompt names a target of 9,000

### Requirement: Compression runs without thinking

Compression SHALL call the model with thinking off, as [extraction-service](../extraction-service/spec.md) defines it for each model. No option changes this.

#### Scenario: Compress with an adaptive model

- **WHEN** compression uses Sonnet in the mode `adaptive`
- **THEN** the request has the effort `low`

### Requirement: Streamed answer

The Markdown SHALL be returned as a stream of byte chunks after the model has finished. Each chunk SHALL have 1 to 500,000 bytes and be valid UTF-8 on its own. Joined in order, the chunks SHALL give the exact text of the model.

#### Scenario: A long text

- **WHEN** the text has more than 500,000 bytes
- **THEN** it arrives in several chunks, and no character is split between two of them

#### Scenario: An empty text

- **WHEN** the model returns no text
- **THEN** the stream ends successfully without a chunk
