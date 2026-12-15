# Document Conversion Specification

## Purpose

Before a language model reads a document, Twill converts it to PDF files that are small enough for the model. The service `twill-doc2pdf` does the conversion, and the backend starts it when needed. This spec covers both. The API for it is described in [backend-api](../backend-api/spec.md), and the place of the conversion in the processing of a document in [document-upload-ingestion](../document-upload-ingestion/spec.md).

## Requirements

### Requirement: What the conversion does

`twill-doc2pdf` SHALL accept the extensions `pdf`, `doc`, `docx`, `xls`, `xlsx`, `ppt` and `pptx`. It SHALL convert Office documents to PDF with LibreOffice. It gets the name of the bucket and of the document and these limits: `maxDocSize` in bytes, `maxPages`, and optionally `overlappingPages`.

- If the PDF fits the limits, the result SHALL be one file `<name>.optimized.pdf`.
- Otherwise it SHALL be split into `<name>.optimized.1.pdf`, `<name>.optimized.2.pdf` and so on. Each part SHALL fit both limits, and together they SHALL contain all pages in order.
- With `overlappingPages`, each part SHALL start with the last pages of the previous one. If they don't fit, the part SHALL repeat fewer pages. Each part SHALL contain at least one new page.

If a single page is larger than `maxDocSize`, the conversion SHALL fail. The original document SHALL NOT change.

#### Scenario: A short Word document

- **WHEN** a `docx` with 10 pages is converted with `maxPages=100`
- **THEN** the result is one PDF file

#### Scenario: A long document with overlap

- **WHEN** a PDF with 150 small pages is converted with `maxPages=100` and `overlappingPages=5`
- **THEN** the first part has the pages 1 to 100, and the second one the pages 96 to 150

#### Scenario: A damaged document

- **WHEN** LibreOffice can't open the document
- **THEN** the conversion fails with an error

### Requirement: No traces of other documents

Each conversion SHALL work in its own temporary folder and SHALL delete it at the end, also after a failure.

#### Scenario: Two conversions after each other

- **WHEN** the same container converts a second document
- **THEN** no file of the first document is left in it

### Requirement: Image

The image `twill-doc2pdf` SHALL be built from `twill-doc2pdf/` by the Compose profile `doc2pdf-build`. The same image SHALL work in a local container, where it offers the interface of AWS Lambda on port 8080, and in AWS Lambda. Compose SHALL NOT run it as a service, because the backend starts the containers.

The image is built for `linux/amd64`.

#### Scenario: The image is missing

- **WHEN** Docker mode is on and the image `twill-doc2pdf:1` wasn't built
- **THEN** the backend doesn't start

### Requirement: Docker mode and Lambda mode

The backend SHALL convert documents in one of two ways, set by `cm.doc2pdf.execution-mode`:

- `docker`: in containers that the backend starts on the local Docker. This is the mode of a Twill installation.
- `lambda`: by a function in AWS Lambda.

Any other value, and invalid settings of the chosen mode, SHALL stop the start of the backend. The backend SHALL NOT change to the other mode by itself when a conversion fails.

#### Scenario: Default installation

- **WHEN** an operator installs Twill with the default settings
- **THEN** documents are converted in local containers, without AWS

### Requirement: Containers for conversion

In Docker mode, only the backend SHALL have access to the Docker socket. It SHALL start the containers without extended privileges, in the network of the installation, with a limit of 2 GB of memory and one processor. It SHALL pass them only the access data of the document storage, the region and the time limit. It SHALL NOT pass them other settings of the backend.

A container SHALL do one conversion at a time. After a successful conversion it SHALL wait 5 minutes for another one and then be removed. After a failure it SHALL be removed at once.

#### Scenario: Two documents after each other

- **WHEN** a second document comes a minute after the first one was converted
- **THEN** the same container converts it

### Requirement: At most three conversions, no queue

In Docker mode, at most three conversions SHALL run at the same time. When all places are taken, the backend SHALL refuse another one at once with 503 `ServiceBusy`. It SHALL NOT keep it waiting. A refused request SHALL leave the old derived files of the document as they are. The caller decides when to try again.

A place SHALL be free again only when the backend knows that the container has ended.

#### Scenario: The fourth document

- **WHEN** three conversions are running and another one is requested
- **THEN** it gets 503 `ServiceBusy`, and the derived files of its document don't change

### Requirement: Failures and time limits

One conversion in Docker mode SHALL take at most 16 minutes. The backend SHALL report these cases differently:

| Case | Response |
| --- | --- |
| the container doesn't start | 503 |
| the conversion takes too long | 504 |
| the connection is lost, and the result isn't known | 502 `InvocationUncertain` |
| the conversion fails | 500 |

The backend SHALL NOT repeat a conversion by itself.

#### Scenario: A conversion that never ends

- **WHEN** a conversion takes longer than the limit
- **THEN** the caller gets 504, and the container is stopped and removed

### Requirement: Cleaning up containers

The backend SHALL mark its containers with the ID of the installation. On start, and then regularly, it SHALL find containers of its installation that it doesn't use, for example after a crash, and remove them. It SHALL NOT touch any other container. New conversions SHALL start only after the old containers are gone.

When the backend stops, it SHALL stop and remove its containers.

#### Scenario: After a crash

- **WHEN** the backend was killed during a conversion and starts again
- **THEN** it removes the old container before it accepts conversions

#### Scenario: Two installations on one computer

- **WHEN** two installations with different IDs use the same Docker
- **THEN** neither removes the containers of the other one

### Requirement: Access to the document storage

The containers SHALL use the same document storage as the backend. With the S3 emulator, the backend SHALL give them its address in the network of the installation. An address that only works inside the backend container, such as `localhost`, SHALL be refused on start. The backend SHALL also refuse to start when its own storage settings and those for the containers don't match.

#### Scenario: Wrong address

- **WHEN** the address of the emulator for the containers is `http://127.0.0.1:8802`
- **THEN** the backend doesn't start, and the log names the setting

### Requirement: Lambda mode

In Lambda mode, the backend SHALL call the function from `cm.doc2pdf.lambda.function-name` in the region `AWS_REGION`. Five calls SHALL run at the same time, and one more SHALL wait. Others SHALL be refused with 503 `ServiceBusy`.

This mode needs AWS S3 for the documents, because a Lambda function can't reach the S3 emulator. The operator creates the function, its permissions and its limits. The README describes it. Twill SHALL NOT create or change anything in AWS.

#### Scenario: An installation with Lambda

- **WHEN** an operator sets the mode `lambda`, the name of the function, and AWS S3 as the document storage
- **THEN** documents are converted by the function, and the backend doesn't use Docker
