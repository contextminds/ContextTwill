# Document Date Inference Specification

## Purpose

Establishes when a Document was created, by inferring a date from the document itself and offering it to the uploader for confirmation. It covers the inference endpoint, how the upload page uses its answer, and how the confirmed date and its source are validated and passed on at ingestion. `docs/contracts/entity-dates.md` describes how dates are stored and shown afterwards.

## Requirements

### Requirement: Document date inference endpoint

The PHP scripts SHALL provide `POST /scripts/docmap-api/infer_doc_date.php`, which accepts a multipart file and returns JSON `{"date": "YYYY-MM-DD" | null, "confidence": "high" | "low"}`. It SHALL resolve the Bearer token to a user before it selects a model or reads credentials, and answer 401 when it can't. It SHALL use the document-date model of the configured `BEDROCK_MODEL_FAMILY`: Haiku through Converse for `claude`, `gpt_luna` through the Bedrock Responses API for `openai`, and `basic` through the LiteLLM Responses API for `litellm`. The call SHALL NOT stream and SHALL use no extended thinking (effort `none` for `gpt_luna`, `low` for LiteLLM). The model SHALL receive the original file, not extracted text.

The endpoint SHALL answer with a null date and HTTP 200, without calling a model, when the file is empty, larger than 4,500,000 bytes, not fully uploaded, or in a format that the selected model's API can't read. Claude reads PDF, CSV, DOC, DOCX, XLS, XLSX, HTML, TXT and MD; GPT and LiteLLM read PDF, CSV, HTML, TXT and MD. A missing model setting, a failed call, or an answer without a valid calendar date SHALL also give a null date. The endpoint SHALL NOT fall back to another model, and ingestion SHALL NOT depend on its answer. A null date always has `low` confidence. A date has `high` confidence unless the model's answer was cut off.

#### Scenario: Date inferred from a board pack
- **WHEN** an authenticated client posts a supported PDF whose header contains "Minutes of the meeting held 11 June 2024"
- **THEN** the response is `{"date":"2024-06-11","confidence":"high"}` using the active family's date model

#### Scenario: Oversized file degrades gracefully
- **WHEN** an authenticated client posts a 6 MB PDF
- **THEN** no model call occurs and the date is null

#### Scenario: Unauthenticated call is rejected before spending tokens
- **WHEN** the file is posted without a resolvable Bearer token
- **THEN** the endpoint returns 401 before resolving credentials or constructing a remote model client

#### Scenario: OpenAI receives the original PDF
- **WHEN** the family is `openai` and a supported PDF is posted
- **THEN** `gpt_luna` receives the unchanged PDF as a file with effort `none`

#### Scenario: Missing configuration remains best-effort
- **WHEN** the family is `openai` but `BEDROCK_GPT_LUNA_MODEL_ID` is missing
- **THEN** the date is null and neither Claude nor another model is called

#### Scenario: A format that GPT models can't read is skipped
- **WHEN** the family is `openai` or `litellm` and a Word document is posted
- **THEN** no model is called and the date is null

#### Scenario: LiteLLM receives the original PDF
- **WHEN** the family is `litellm` and a supported PDF is posted
- **THEN** the endpoint sends the unchanged PDF to the `basic` LiteLLM alias with effort `low`

### Requirement: The upload page prefills the date
When a file is added to the upload page, the frontend SHALL at once prefill its date from the best local source: a date in the filename, then the file's modification date, then the current date. It SHALL ask the inference endpoint at the same time and replace the prefilled date with the endpoint's answer. The date input SHALL show that inference is running. When inference fails, finds no date or takes longer than 30 seconds, the local date SHALL stay and no error SHALL be shown. The frontend SHALL remember where the date came from (`llm`, `filename`, `metadata` or `fallback`), and an edit by the member SHALL override any prefilled date and change its source to `userEdited`.

A date in a filename SHALL be recognized as `YYYY-MM-DD`, `YYYY_MM_DD`, `YYYY.MM.DD`, `YYYYMMDD` or `D.M.YYYY`, when it is a real calendar date between 1990 and the end of next year. The ambiguous forms `DD-MM-YYYY` and `MM-DD-YYYY` SHALL be ignored.

#### Scenario: Inference replaces the local date
- **WHEN** a file's date was prefilled from its modification date and inference later returns `{"date": "2024-06-11", "confidence": "high"}`
- **THEN** the date input updates to 2024-06-11 with source `llm` unless the member has already edited the field

#### Scenario: Inference failure is invisible
- **WHEN** the inference call fails or returns `{"date": null}`
- **THEN** the date input keeps the local date and no error is shown

### Requirement: docCreatedDate validated at ingest
`ingest_doc.php` SHALL validate `docCreatedDate`, when present, as an integer number of epoch seconds within plausible bounds (a date between 1900-01-01 and 2200-01-01) and SHALL reject the request with HTTP 400 and a machine-readable error when validation fails. `twill-test/contracts/php-endpoints.yaml` SHALL describe the field as an integer number of epoch seconds.

#### Scenario: ISO string is rejected
- **WHEN** a client sends `docCreatedDate=2026-06-01` (a non-integer value)
- **THEN** ingest responds 400 naming `docCreatedDate` and no graph is created

#### Scenario: Valid value flows to mapping
- **WHEN** a client sends `docCreatedDate=1718064000`
- **THEN** the value is stored in the queue payload and used as the document's claimDate during mapping

### Requirement: docCreatedDateSource accepted and propagated
`ingest_doc.php` SHALL accept an optional `docCreatedDateSource` field with one of the values `llm`, `filename`, `metadata`, `fallback`, `userEdited`, validate it against that enum (400 on other values), and pass it through the task payload so the mapping pipeline records it as `inputSource` in `itemDate` provenance metadata. The field is optional.

#### Scenario: Source recorded in provenance
- **WHEN** ingest receives `docCreatedDate=1718064000` with `docCreatedDateSource=userEdited`
- **THEN** itemDate notes derived from this document carry `inputSource: "userEdited"` in their metadata
