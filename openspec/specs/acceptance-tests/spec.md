# Acceptance Tests Specification

## Purpose

`twill-test` checks a running installation from the outside, through the same HTTP interfaces that the frontend uses. A developer or an operator runs it after a change or an update. This spec covers what it guarantees: what it tests, that it leaves other data alone, and how it reports. How to run it is described in [twill-test/README.md](../../../twill-test/README.md).

## Requirements

### Requirement: Tests in a container

The tests SHALL run in the image `twill-test`, built from `twill-test/` with the Compose profile `test`. The image SHALL contain the tests, their test documents and the contracts of the API. The host needs only Docker. The tests SHALL NOT start, stop or change the services.

#### Scenario: A test run

- **WHEN** an operator builds the image and runs it next to a running installation
- **THEN** the tests run against this installation and print their results

### Requirement: Choice of tests

Each test SHALL have a stable ID, such as `files.compression`. Without a choice, all tests SHALL run. `--test <id>`, which can be repeated, SHALL run only the given tests and those they depend on. `--list` SHALL print all IDs without calling Twill.

#### Scenario: One test

- **WHEN** an operator runs `--test ingestion.pdf-compression`
- **THEN** only the accounts, the workspace and this test run, and then the cleanup

#### Scenario: Unknown ID

- **WHEN** the given ID doesn't exist
- **THEN** the run ends with the code 2 and the list of IDs, before it creates anything

### Requirement: Tests build on each other

Each test SHALL name the tests it depends on. Data SHALL be created once per run and used by all tests that need it. If a test fails, the tests that depend on it SHALL NOT run and SHALL be reported as `BLOCKED`, with the test that caused it. Other tests SHALL go on.

#### Scenario: The conversion fails

- **WHEN** `files.optimization` fails
- **THEN** `files.compression` is `BLOCKED` by it, and the tests of teams still run

### Requirement: The whole API is covered

A full run SHALL check that each operation in [openapi.yaml](../../../twill-test/contracts/openapi.yaml), and each PHP operation that the frontend uses, was called successfully by a test. An operation without a test SHALL make the run fail and SHALL be named. So a change that adds an operation SHALL also add a test for it.

Five operations are left out, because they need a code from an e-mail: `activateAccount`, `resetPassword`, `changePassword`, `validateInvitationCode` and `loginWithInvitationCode`. They SHALL be reported as `EXCLUDED`.

Unless a test says otherwise, each JSON response SHALL be checked against the contract.

#### Scenario: A new operation without a test

- **WHEN** a developer adds an operation to `openapi.yaml` and no test uses it
- **THEN** a full run fails and names the operation

#### Scenario: A response doesn't match the contract

- **WHEN** a required field is missing in a response
- **THEN** the test fails, and the report names the field and its place, but doesn't contain the response

### Requirement: Tests check the effect

A test SHALL check the result of an operation and not only its state code, for example by reading the data back. It SHALL also check that other users can't access the data. Results of a language model SHALL be checked for facts from the test document and not for exact wording.

#### Scenario: A document is processed

- **WHEN** a test uploads a document
- **THEN** it passes only if the finished graph contains the facts from the document and is in the right folder

#### Scenario: A foreign user

- **WHEN** a test reads a file as a user without access
- **THEN** it passes only if Twill refuses it

### Requirement: Real documents, small costs

The tests SHALL cover the whole processing of documents: text, a short PDF, a PDF that is split into parts and compressed, and an Office document. They use the language model of the installation, so each run costs money. The documents SHALL be small, and the tests SHALL ask for the cheapest model of the configured family: `HAIKU` for `claude`, `GPT_LUNA` for `openai` and `litellm_basic` for `litellm`. Any other family SHALL end the run before the first request.

#### Scenario: A PDF in two parts

- **WHEN** a test uploads a PDF with four pages, at most three pages per part and an overlap of two pages
- **THEN** it checks that the parts have the pages 1 to 3 and 2 to 4, and that the compressed text has the facts in the right order

### Requirement: Other data stays untouched

Each run SHALL create its own accounts and its own workspace, with random names. It SHALL write and delete only objects that it created, by their exact ID. It SHALL NOT look for objects by name. The tests of protected operations use the master key of the installation.

#### Scenario: An installation in use

- **WHEN** the tests run on an installation with real users and workspaces
- **THEN** nothing in them changes

#### Scenario: The creation of an account isn't confirmed

- **WHEN** the response to a registration is lost
- **THEN** the run doesn't delete this account, and reports that the cleanup is incomplete

### Requirement: Cleanup after everything has finished

At the end, also after a failure, the run SHALL wait until the work it started has finished, then delete its tasks, graphs, workspace and accounts. It SHALL wait without a time limit and report every 30 seconds that it's waiting. It SHALL NOT repeat a request that changes data when the response was lost.

If a step of the cleanup fails, the others SHALL still run as far as they can, and the whole run SHALL count as failed. A failure of the cleanup SHALL NOT hide the failure of a test.

#### Scenario: A failure during an extraction

- **WHEN** a test fails while a document is being processed
- **THEN** the run waits for the end of the processing and then deletes the workspace
- **AND** the test is still reported as failed

### Requirement: No more rights than needed

The tests SHALL get only the master key and the secret key of the backend, which they need to delete their accounts. They SHALL NOT have access to the database, the document storage, Docker or the keys of a language model. Keys, passwords and tokens SHALL NOT appear in the output or the reports.

#### Scenario: The deletion of an account fails

- **WHEN** the request to delete an account fails
- **THEN** the report names the account, and not the URL with the secret key

### Requirement: Reports

Each run SHALL write its reports to `${TWILL_DATA_DIR}/test-reports/<run ID>/`: `report.json`, `junit.xml` and the course of the run in `events.jsonl`. The state of a test SHALL be `PASS`, `FAIL`, `BLOCKED` or `EXCLUDED`. The run SHALL end with the code 0 only if all chosen tests, the coverage and the cleanup passed, with 1 if any of them didn't, and with 2 if it couldn't start because of wrong settings.

#### Scenario: A blocked test

- **WHEN** one test failed and two are blocked by it
- **THEN** the run ends with the code 1, and `junit.xml` has three failures
