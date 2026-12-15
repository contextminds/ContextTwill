# Backend Runtime Specification

## Purpose

`twill-api` is the Twill backend. It stores knowledge graphs, accounts, workspaces and files, and offers them to the other services. This spec covers how the backend is put together, built, configured, started and stopped. What it does is described in [backend-api](../backend-api/spec.md), [backend-accounts](../backend-accounts/spec.md), [backend-graph-data](../backend-graph-data/spec.md), [backend-usage-limits](../backend-usage-limits/spec.md), [backend-metadata-storage](../backend-metadata-storage/spec.md), [backend-s3-emulator](../backend-s3-emulator/spec.md) and [document-conversion](../document-conversion/spec.md).

## Requirements

### Requirement: Structure of the backend

The backend SHALL be one Scala project, built with sbt, that runs as one process. It SHALL consist of:

| Module | Responsibility |
| --- | --- |
| `api` | REST API, sessions, files, document conversion, S3 emulator |
| `user` | accounts, workspaces, teams, folders, graph metadata |
| `data` | content of the knowledge graphs, search, related resources |
| `sla` | subscriptions and usage limits |
| `core` and `core-*` | code shared by these four modules |

A shared module SHALL NOT contain business rules or database queries that belong to one of the four. The database mappings that several of them use SHALL be in `core-sql`.

Extraction, compression, embeddings and similar-resource search belong to `twill-ml`, the user interface and the AI assistant to `twill-apache`, and the conversion of documents to PDF to `twill-doc2pdf`.

#### Scenario: Two modules need the same table

- **WHEN** both `user` and `sla` read the table of users
- **THEN** both use the mapping from `core-sql`
- **AND** the queries stay in the module that needs them

### Requirement: gRPC contracts

The gRPC interfaces between the backend and `twill-ml` SHALL be defined once, in `twill-api/core-proto/src/main/protobuf`: the services in `services/` (`DataService`, `SlaService`, `MlService` and the embeddings service) and the shared messages in `models/`. Code for both sides SHALL be generated from these files.

Within the backend process, modules SHALL call `DataService` and `SlaService` directly, without a network connection. The gRPC ports are for other Twill services.

#### Scenario: An operation of the interface changes

- **WHEN** a developer adds a field to a message of `MlService`
- **THEN** the change is made in the shared `.proto` file
- **AND** the backend and `twill-ml` get the field from the generated code

### Requirement: Backend image

`twill-api/Dockerfile` SHALL build the backend from the sources in `twill-api` alone. The build SHALL compile and pack production code only and SHALL NOT run tests. The final image SHALL contain a Java runtime, the compiled backend with its libraries, the start and health check scripts, the Community configuration and the default runtime files, but no sources and no build tools.

The version of the backend is in `twill-api/version.txt`. The tag of the `twill-api` image in `compose.yaml` SHALL match it.

#### Scenario: The image is built on a clean machine

- **WHEN** an operator runs the Compose build with only this repository and Docker
- **THEN** the backend image is built without Java or sbt on the host

### Requirement: Configuration

The image SHALL start the backend with `community.conf`, which includes the default settings of all modules and sets what a Twill installation needs. `compose.yaml` SHALL pass the operator's settings from `local.env` as environment variables. Compose SHALL refuse to start when one of these is empty:

- `TWILL_POSTGRES_PASSWORD`
- `TWILL_BACKEND_SLA_SECRET_KEY`
- `TWILL_AWS_REGION`, `TWILL_S3_ACCESS_KEY_ID`, `TWILL_S3_SECRET_ACCESS_KEY`

An operator SHALL be able to override any other backend setting with Java options in `TWILL_BACKEND_JVM_OPS`. These options SHALL come last and so win over the settings from the image. `LOG_LEVEL` SHALL accept `TRACE`, `DEBUG`, `INFO`, `WARN`, `ERROR` and `OFF`, with `INFO` as the default.

The start script SHALL refuse to start the backend when the conversion network is not set, or when one of the runtime files (hostnames, subscriptions, the three OpenSearch schemas, e-mail templates) is missing, unreadable or empty.

#### Scenario: A required setting is missing

- **WHEN** an operator starts Twill without `TWILL_POSTGRES_PASSWORD`
- **THEN** Compose stops with a message that names the variable

#### Scenario: An operator overrides a setting

- **WHEN** `TWILL_BACKEND_JVM_OPS` contains `-Dcm.doc2pdf.docker.max-containers=1`
- **THEN** the backend runs at most one conversion container

### Requirement: Ports

The backend SHALL listen on these ports on all interfaces of its container:

| Port | Interface |
| --- | --- |
| 8801 | REST API, under the path `/api` |
| 8802 | S3 emulator |
| 9902 | gRPC, usage limits |
| 9903 | gRPC, graph data |

Compose SHALL make them available only to the other containers of the installation and SHALL NOT publish them on the host.

#### Scenario: Apache and the extraction service call the backend

- **WHEN** `twill-apache` calls port 8801 and `twill-ml` calls port 9903 of `twill-api`
- **THEN** both connections succeed
- **AND** none of the four ports is reachable from another computer

### Requirement: Memory

`TWILL_BACKEND_MEMORY_LIMIT_MB` SHALL set the memory limit of the container, 1024 MB by default. `TWILL_BACKEND_HEAP_MB` SHALL set the size of the Java heap, 768 MB by default. Both SHALL be positive whole numbers, and the heap SHALL be smaller than the limit. Otherwise the start script SHALL stop with an error.

#### Scenario: The heap doesn't fit the limit

- **WHEN** the heap is set to 2048 and the limit stays at 1024
- **THEN** the backend doesn't start, and the log says why

### Requirement: Storage folder

The backend SHALL keep its data in `/root/storage`, which Compose binds to `${TWILL_DATA_DIR}/storage`. On start, the start script SHALL create the folders for graphs (`db`), the files that request a rebuild of indexes (`cache`), temporary files (`temp`, `temp/compressed-files`) and the S3 emulator (`s3-emulator`) if they don't exist. It SHALL NOT change or delete data that is there. If the storage isn't writable, the start SHALL fail.

#### Scenario: First start

- **WHEN** the backend starts with an empty storage folder
- **THEN** the folders are created and the backend starts

#### Scenario: The container is recreated

- **WHEN** an operator recreates the container with the same storage folder
- **THEN** graphs, files and the hash salts are still there

### Requirement: Hash salts

The backend turns the numeric IDs of accounts, workspaces, folders, graphs and knowledge bases into the IDs used in the API with the help of three secret salts. The start script SHALL create them randomly on the first start and store them in `/root/storage/.hash-salts`, readable only by the owner of the file. On later starts it SHALL use the stored ones.

If the file is a symbolic link, can't be read, or has a missing, duplicate or invalid entry, the start SHALL fail and the file SHALL stay as it is. The script SHALL NOT create new salts in this case, because all IDs would change. It SHALL NOT write the salts to the log.

#### Scenario: Two starts

- **WHEN** the backend is started for the second time
- **THEN** a workspace has the same ID in the API as before

#### Scenario: The file is damaged

- **WHEN** one of the three entries is missing from the file
- **THEN** the backend doesn't start, and the file is not changed

### Requirement: Replaceable runtime files

An operator SHALL be able to replace a single runtime file, such as an e-mail template or `subscriptions.json`, with a read-only mount over the file in `/root`. The other files SHALL still come from the image.

#### Scenario: One e-mail template is replaced

- **WHEN** an operator mounts their own `ActivationCode/en.ftl`
- **THEN** activation e-mails in English use it
- **AND** all other e-mails use the templates from the image

### Requirement: E-mail is off by default

The backend SHALL NOT send e-mail unless `TWILL_BACKEND_EMAIL_ENABLED` is `true`. With e-mail off, it SHALL start without any SMTP setting. With e-mail on, it SHALL refuse to start when one of the four settings `TWILL_BACKEND_SMTP_HOST`, `TWILL_BACKEND_SMTP_ADDRESS`, `TWILL_BACKEND_SMTP_USER` and `TWILL_BACKEND_SMTP_PASSWORD` is empty. What changes for users when e-mail is off is described in [auth-account-access](../auth-account-access/spec.md) and [workspace-team-admin](../workspace-team-admin/spec.md).

#### Scenario: An installation without an SMTP server

- **WHEN** Twill starts with the default settings
- **THEN** the backend starts and sends no e-mail

#### Scenario: An SMTP setting is missing

- **WHEN** e-mail is on and `TWILL_BACKEND_SMTP_HOST` is empty
- **THEN** the backend doesn't start

### Requirement: Order of the start

The backend SHALL check the settings of [protected operations](../backend-api/spec.md) and e-mail first. It SHALL then connect to the database, start the modules for accounts, usage limits and graph data, prepare document conversion, start the S3 emulator, and open the REST API last. If one of these steps fails, the process SHALL stop instead of running without a part of its functions.

#### Scenario: The database doesn't answer

- **WHEN** the database isn't available within one minute
- **THEN** the backend process ends, and port 8801 is never opened

### Requirement: Health check

The health check of the container SHALL only test that the four ports accept connections. It SHALL NOT call an operation or change data. `twill-apache` SHALL wait for a healthy backend before it starts. An operator who turns off the S3 emulator also replaces the health check, as the README describes.

#### Scenario: One port doesn't answer

- **WHEN** port 9903 doesn't accept connections
- **THEN** the container is reported as unhealthy

### Requirement: Shutdown

When the backend is asked to stop, it SHALL stop the conversion containers and save what it keeps only in memory: usage counters, index entries that aren't written yet, sessions and revisions of graphs. Compose SHALL give it 180 seconds before it is killed.

#### Scenario: The installation is stopped

- **WHEN** an operator runs `docker compose stop`
- **THEN** users with a valid session are still signed in after the next start
- **AND** no conversion container is left running

### Requirement: Rebuilding of indexes

The backend SHALL rebuild its indexes from the stored graphs on the next start when an operator creates one of these empty files in `/root/storage/cache`:

| File | What is rebuilt |
| --- | --- |
| `cache-reindex` | the index tables of the `data` module |
| `fulltext-reindex` | the OpenSearch index `labels` |
| `ml-reindex` | the semantic index `resource_embeddings`; only together with `fulltext-reindex` |

The backend SHALL delete the file when it reads it, so the next start doesn't repeat the work. The start script SHALL NOT create these files.

#### Scenario: The full-text index is rebuilt

- **WHEN** `fulltext-reindex` exists and the backend starts
- **THEN** the index `labels` is created again and filled from the stored graphs
- **AND** the file is gone
