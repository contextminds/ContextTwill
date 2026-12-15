# Installation Runtime Specification

## Purpose

An operator installs Twill from this repository with Docker Compose. This spec covers what `compose.yaml` guarantees: which services run, how they are configured, where the data is, and what happens on an update. The steps for operators are in the [README](../../../README.md). The services have their own specs: [backend-runtime](../backend-runtime/spec.md), [extraction-service](../extraction-service/spec.md), [install-apache-lifecycle](../install-apache-lifecycle/spec.md) and [document-conversion](../document-conversion/spec.md).

## Requirements

### Requirement: Services

Compose SHALL start these services by default:

| Service | Image |
| --- | --- |
| `twill-postgresql` | `postgres:18-alpine`, not built here |
| `twill-opensearch` | built from `twill-opensearch/` |
| `twill-ml` | built from `twill-ml/` |
| `twill-api` | built from `twill-api/` |
| `twill-apache` | built from `twill-apache/`, including the frontend |

Two images SHALL be built only when the operator asks for them with a profile: `twill-doc2pdf` (profile `doc2pdf-build`), whose containers the backend starts, and `twill-test` (profile `test`), see [acceptance-tests](../acceptance-tests/spec.md).

Every image SHALL be built from its own folder in this repository. No other repository SHALL be needed. The build needs internet access for base images and packages.

#### Scenario: Start

- **WHEN** an operator has built the images, filled in `local.env` and runs `docker compose --env-file local.env up -d`
- **THEN** the five services start, and no converter and no test runs

#### Scenario: Build of the converter

- **WHEN** an operator builds with the profile `doc2pdf-build`
- **THEN** the image `twill-doc2pdf` is built, and no container starts

### Requirement: Configuration in one file

All settings of the operator SHALL be in `local.env`, with names that start with `TWILL_`. `compose.yaml` SHALL give each service only the settings it needs, under the names that the service expects. Secrets SHALL NOT be part of an image or a build.

Compose SHALL refuse to start without `TWILL_AWS_REGION`, `TWILL_POSTGRES_PASSWORD`, `TWILL_BACKEND_SLA_SECRET_KEY`, `TWILL_S3_ACCESS_KEY_ID` and `TWILL_S3_SECRET_ACCESS_KEY`. All other settings SHALL have a default or be optional. The settings of a language model are needed only for the chosen provider.

[local.env.example](../../../local.env.example) SHALL list every setting with a short explanation. A change that adds a setting SHALL add it there and to `compose.yaml`.

#### Scenario: A password is missing

- **WHEN** `TWILL_POSTGRES_PASSWORD` is empty
- **THEN** Compose reports it and creates no container

#### Scenario: Separate access data

- **WHEN** the operator sets access data for Bedrock
- **THEN** only `twill-ml` and `twill-apache` get them, and the database and the backend don't

### Requirement: Data in one folder

All data that must survive a new container SHALL be under `TWILL_DATA_DIR`, which is `./data` by default. It can be an absolute path on another disk. Compose SHALL create missing folders. Changing the setting SHALL NOT move or delete data.

| Folder | Service |
| --- | --- |
| `postgresql` | `twill-postgresql` |
| `opensearch` | `twill-opensearch` |
| `ml/emb-model` | `twill-ml` |
| `storage` | `twill-api` |
| `customizations` | `twill-ml` and `twill-apache`, see [install-customizations](../install-customizations/spec.md) |
| `test-reports` | `twill-test` |

#### Scenario: Containers are created again

- **WHEN** an operator removes all containers and starts Twill again with the same folder
- **THEN** accounts, workspaces, documents, search indexes and customizations are there

#### Scenario: Another folder

- **WHEN** an operator changes `TWILL_DATA_DIR` to an empty folder
- **THEN** Twill starts empty, and the data in the old folder stays

### Requirement: Updates and restarts don't delete data

Starting, stopping, building and creating containers again SHALL NOT delete or reset the database, the queue of documents, the indexes, the stored files or the customizations. Application code, default prompts and default skills SHALL come from the new image.

#### Scenario: Update

- **WHEN** an operator builds a newer version and starts it with the same data
- **THEN** the services run the new code with the existing data
- **AND** documents that were waiting for processing are still waiting

### Requirement: Only Apache is reachable from outside

Only the HTTP port of `twill-apache` SHALL be published, and only on `127.0.0.1` of the host. `TWILL_APACHE_HTTP_PORT` sets it, 80 by default. All other ports SHALL be available only in the Compose network `twill`. To make Twill available to other computers, the operator puts a proxy with HTTPS in front of it.

#### Scenario: Access from another computer

- **WHEN** Twill runs with the default settings and another computer connects to port 80, 5432 or 9200 of the host
- **THEN** Twill doesn't accept the connection

### Requirement: Services start in order

Each service SHALL have a health check. A service SHALL start only when the services it needs are healthy: `twill-ml` needs OpenSearch, `twill-api` needs PostgreSQL, OpenSearch and `twill-ml`, and `twill-apache` needs all four others.

A health check SHALL test only whether the service answers. It SHALL NOT change data, call a language model or download the embedding model. So a healthy installation can still have wrong access data for a language model.

#### Scenario: OpenSearch starts slowly

- **WHEN** OpenSearch runs but isn't ready
- **THEN** `twill-ml`, `twill-api` and `twill-apache` wait

#### Scenario: Wrong key for the language model

- **WHEN** the key of the language model is wrong
- **THEN** all services are healthy, and the first request to the model fails

### Requirement: Several installations on one host

The name of the Compose project SHALL come from `TWILL_COMPOSE_PROJECT_NAME`, `twill-community` by default. Containers SHALL NOT have fixed names. Two installations with different project names, data folders and ports SHALL NOT share containers, networks or data.

Both would use the same ID for conversion containers. The operator of a second installation on the same Docker SHALL set another one with `-Dcm.doc2pdf.docker.installation-id` in `TWILL_BACKEND_JVM_OPS`.

#### Scenario: A second installation

- **WHEN** a second installation has its own project name, data folder, port and conversion ID
- **THEN** both run next to each other

### Requirement: PostgreSQL

The database and its user SHALL be named `cm`. The password SHALL come from `TWILL_POSTGRES_PASSWORD` and applies when the database is created. Changing the setting later SHALL NOT change the password in the database.

#### Scenario: First start

- **WHEN** the folder `postgresql` is empty
- **THEN** PostgreSQL creates the database `cm` with the password from the settings

### Requirement: OpenSearch

OpenSearch SHALL run as a single node with the plugin `analysis-stempel`, without its own sign-in, and so SHALL NOT be reachable from outside of the Compose network. By default it SHALL get 1,536 MB of memory, with a Java heap of at most 1,408 MB. The base image SHALL be given by a version and a digest, so that each build uses the same one.

#### Scenario: New version of OpenSearch

- **WHEN** a maintainer updates OpenSearch
- **THEN** they change the version and the digest in `twill-opensearch/Dockerfile` together

### Requirement: Image versions

Images built here SHALL have a fixed tag in `compose.yaml`, and the tag of `twill-api` SHALL be the version from `twill-api/version.txt`. A release SHALL change the tag of an image together with its content. The tag doesn't choose the source code: to run an older version, the operator checks out the older version of the repository.

#### Scenario: A new version of the backend

- **WHEN** `twill-api/version.txt` changes
- **THEN** the tag in `compose.yaml` changes in the same commit
