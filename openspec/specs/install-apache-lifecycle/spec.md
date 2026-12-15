# Apache Lifecycle Specification

## Purpose

The container `twill-apache` serves the frontend and the PHP endpoints, passes API requests to the backend, and runs the workers that process documents. This spec covers what its image contains, how it starts, and when it counts as ready. What the workers do is described in [document-upload-ingestion](../document-upload-ingestion/spec.md), and the settings it publishes to the frontend in [apache-public-runtime-configuration](../apache-public-runtime-configuration/spec.md).

## Requirements

### Requirement: Everything comes from the image

The image SHALL contain the built frontend, the PHP code with its libraries, the workers and the configuration of Apache and PHP. The container SHALL NOT read code or configuration files from the host. The only files from the host are the [customizations](../install-customizations/spec.md).

#### Scenario: A new image

- **WHEN** an operator builds a new image and creates the container again
- **THEN** it runs the new code without any further step

### Requirement: The frontend doesn't hide other paths

The build SHALL fail if the built frontend contains a file or folder named `api`, `scripts`, `local-scripts`, `settings`, `lifecycle`, `frontend` or `_twill`, because it would replace the endpoints at this path.

#### Scenario: A conflicting file

- **WHEN** a developer adds a static file `api/index.html` to the frontend
- **THEN** the build of the image fails and names the path

### Requirement: Order of the start

The container SHALL start in this order. If a step fails, the container SHALL stop, and none of the following steps SHALL happen:

1. Check the PHP extensions and settings.
2. Check the configuration of Apache.
3. Combine the default skills with those of the operator.
4. Start three workers, which run as the user `www-data`.
5. Start Apache.

The settings for the database and the path of the worker SHALL have the values that `compose.yaml` sets, and the debug mode SHALL be off. The start SHALL fail with other values. Error messages SHALL name the failed step and SHALL NOT contain values of settings.

#### Scenario: The database password is missing

- **WHEN** the container starts without `PG_PASSWORD`
- **THEN** neither the workers nor Apache start
- **AND** the log says that the PHP check failed and that the password is missing

#### Scenario: A skill folder is a symbolic link

- **WHEN** `customizations/board/skills` is a symbolic link
- **THEN** the container stops before the workers start, and the log names the path

### Requirement: Waiting documents survive a restart

The start SHALL create the table of the document queue if it's missing. It SHALL NOT delete or reset tasks. It SHALL NOT call a language model or the backend.

#### Scenario: Restart with waiting documents

- **WHEN** documents are waiting in the queue and the container is created again
- **THEN** the workers continue with them

### Requirement: Ready when Apache serves

The health check SHALL succeed only after all steps of the start, and when Apache answers a request from inside the container. It SHALL NOT change data or call another service. It says nothing about the workers: if one ends, the container stays healthy, and the operator restarts it.

#### Scenario: The start isn't finished

- **WHEN** the container is still combining the skills
- **THEN** it isn't healthy

### Requirement: Private files aren't served

Apache SHALL refuse requests for PHP settings, worker scripts, libraries, skills, files whose name starts with a dot, and lists of folders. The only exceptions are the two addresses for OAuth discovery under `/.well-known/`, see [mcp-oauth](../mcp-oauth/spec.md).

#### Scenario: The settings file

- **WHEN** somebody requests `/scripts/settings.php`
- **THEN** the response is 403

### Requirement: Requests for the API

Apache SHALL pass requests under `/api` to the backend and SHALL wait up to 22 minutes for the response, so that a long conversion of a document can finish.

#### Scenario: A long conversion

- **WHEN** a conversion takes 10 minutes
- **THEN** the client gets its result, and not an error of the proxy
