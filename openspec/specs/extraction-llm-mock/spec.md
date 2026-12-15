# Extraction LLM Mock Specification

## Purpose

A replacement for the language models in `twill-ml`, so that developers can run the extraction without a model, its costs, and its credentials. It needs no network and gives answers in the same format as a model. It is meant for development: `compose.yaml` has no setting for it.

Some answers come from example files in the folder `twill-ml/llm-mock-docs`. The repository and the container image don't contain this folder, so the operations that need it fail until somebody adds it.

## Requirements

### Requirement: When the mock is used

When the environment variable `LLM_MOCK` is true, all model calls of `twill-ml` SHALL use the mock, whatever model they select. Otherwise, only calls that select the model `mock` SHALL use it. A request can use the mock for the mapping and a real model for the rest, or the other way round.

`1`, `true`, `yes`, and `on` mean true. `0`, `false`, `no`, `off`, an empty value, and a missing variable mean false. With any other value, the service SHALL NOT start.

The mock replaces only the language models. S3, OpenSearch, the embedding model, and the data service are still needed.

#### Scenario: The mock is on for everything

- **WHEN** `LLM_MOCK` is `true` and a request selects `sonnet`
- **THEN** the mock answers

#### Scenario: The mock is selected for one step

- **WHEN** `LLM_MOCK` isn't set, `llm_model` is `sonnet`, and `llm_mapping_model` is `mock`
- **THEN** the mock confirms the mappings, and all other steps call Sonnet

#### Scenario: Unknown value

- **WHEN** `LLM_MOCK` is `maybe`
- **THEN** the service stops at start with an error that lists the allowed values

### Requirement: No remote calls

A call answered by the mock SHALL create no client of a model provider and need no model ID, gateway setting, or credentials. If the mock can't answer, the operation SHALL fail. It SHALL NOT continue with a real model.

#### Scenario: No model is configured

- **WHEN** `LLM_MOCK` is true, a step selects `gpt_sol`, and `BEDROCK_GPT_SOL_MODEL_ID` isn't set
- **THEN** the mock answers

#### Scenario: The mock fails

- **WHEN** the mock can't find the data it needs in the prompt
- **THEN** the operation fails with an error that says what is missing, and no model is called

### Requirement: Answers from example files

The mock SHALL answer these operations with the content of a file from `twill-ml/llm-mock-docs`:

| Operation | File |
| --- | --- |
| Entities of a document | `kg-extraction.ndjson` |
| Document summary | `document-summary.json` |
| Compression of a document | `compressed-page-1.md`, `compressed-page-2.md`, or `compressed-page-3.md`, chosen at random |
| Merging of compressed parts | `merged.md` |

The source and the limits of the request SHALL be checked as with a real model. If the file is missing, the operation SHALL fail with an error that names its path.

#### Scenario: Compression with the mock

- **WHEN** the files exist and a valid PDF is compressed with the mock
- **THEN** the answer is the complete content of one of the three files

#### Scenario: The folder is missing

- **WHEN** a document is extracted with the mock and the folder doesn't exist
- **THEN** the task fails with an error that names the path of `kg-extraction.ndjson`

### Requirement: Answers made from the prompt

For the other operations, the mock SHALL read the entities and candidates from the marked sections of the prompt, and use only the IDs it finds there. It SHALL NOT read the document. Prompts of a workspace template therefore need to keep these sections.

#### Scenario: Relationships between entities

- **WHEN** the prompt contains the extracted entities
- **THEN** the mock connects each entity with the next one, and all of them with the first `topic`, if there is one

#### Scenario: Relationships to existing items

- **WHEN** the prompt contains extracted entities and existing items
- **THEN** the mock connects each entity with the existing item that has the most similar name

#### Scenario: A section is missing

- **WHEN** a prompt doesn't contain the section with the entities
- **THEN** the operation fails with an error that names the section

### Requirement: Mock mappings

For the confirmation of mappings, the mock SHALL accept the most similar candidate for 20 to 30 percent of the entities that have candidates, starting with the best matches, and at least for one. An accepted candidate SHALL get the score 1.0 and all others 0.0.

#### Scenario: Ten entities with candidates

- **WHEN** ten entities have candidates
- **THEN** two or three of them are mapped, those with the most similar names

#### Scenario: One entity with candidates

- **WHEN** only one entity has candidates
- **THEN** its most similar candidate is accepted

### Requirement: Mock status changes

For the status step, the mock SHALL change the status of 20 to 30 percent of the entities whose item type has a lifecycle, chosen at random, and at least one. The new status SHALL fit the item type and differ from the current one. Other entities SHALL be left out of the answer, so they stay unchanged.

#### Scenario: A task is active

- **WHEN** the mock chooses a task with the status `active`
- **THEN** the answer gives it another status that a task can have, with a reason

### Requirement: Mock summaries

For item summaries, the mock SHALL build the summary of each entity from its name, descriptions, and status. When the entity has a current summary and a description or status that isn't in it, the answer SHALL also say what is new.

#### Scenario: The status changed in the step before

- **WHEN** an entity has a current summary and a new status
- **THEN** its summary names the new status, and the text about the change says so too
