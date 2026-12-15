# Backend API Specification

## Purpose

This spec covers the rules of the backend's REST API that apply across its operations: sessions, errors, protection by a master key, and work with files. The list of operations with their parameters is in [openapi.yaml](../../../twill-test/contracts/openapi.yaml). The content of graphs is covered by [backend-graph-data](../backend-graph-data/spec.md), accounts and workspaces by [backend-accounts](../backend-accounts/spec.md).

## Requirements

### Requirement: REST API

The API SHALL be available under `/api` on port 8801. Apache SHALL pass requests for `/api` to it. Any web page can call the API from a browser, as the responses allow requests from all origins. [openapi.yaml](../../../twill-test/contracts/openapi.yaml) SHALL describe all operations that clients use. A change of the API SHALL include a change of this file.

#### Scenario: A new operation

- **WHEN** a developer adds an operation to the API
- **THEN** it is added to `openapi.yaml` in the same change

### Requirement: Errors

An error response SHALL be a JSON object with the fields `code` and `message` and one of these states:

| State | Meaning |
| --- | --- |
| 400 | invalid value |
| 401 | missing or expired sign-in |
| 402 | usage limit reached, see [backend-usage-limits](../backend-usage-limits/spec.md) |
| 403 | no right to do it, or a wrong master key |
| 404 | not found, or a required query parameter is missing |
| 405, 406, 415, 416 | the method, the format of the request or the response, or the range of a file isn't supported |
| 409 | conflict with another change or with work in progress |
| 412 | the file changed, the condition in `If-Match` isn't met |
| 413 | content too large |
| 501 | not supported |
| 503 | no capacity, or a service isn't available |
| 500 | unexpected error |

For an unexpected error, the backend SHALL log the cause.

#### Scenario: A user opens a graph of somebody else

- **WHEN** a signed-in user reads a graph they can't access
- **THEN** the request fails, and the response doesn't contain data of the graph

### Requirement: Access tokens

A sign-in SHALL return an access token. Clients SHALL send it in the header `Authorization: Bearer` or in the cookie `cmAccessToken`. There are two kinds:

| Kind | Validity | At most per user |
| --- | --- | --- |
| regular | ends when it isn't used for its lifetime; each use starts the time again | 5 |
| exclusive | ends after its lifetime, whether it's used or not | 50 |

The lifetime SHALL be 30 minutes unless the client asks for another one in the form field `lifetime` of the sign-in request, in whole minutes up to 30 days. When a user has the highest number of tokens of one kind and gets another one, the one that would end first SHALL stop working.

Signing out SHALL end only the token that the request uses.

#### Scenario: A user works all day

- **WHEN** a client with a regular token and a lifetime of 30 minutes sends a request every 10 minutes
- **THEN** the token stays valid

#### Scenario: Exclusive token

- **WHEN** an exclusive token with a lifetime of 60 minutes is used all the time
- **THEN** it ends after 60 minutes

#### Scenario: Sixth device

- **WHEN** a user with five regular tokens signs in on another device
- **THEN** the new token works, and the one that would end first doesn't

### Requirement: Issuing another token

`POST /user/new-token` SHALL create a new token for the signed-in user, with the `lifetime` in minutes and the kind given by `exclusive`. Twill uses it to give background work its own token, so that it doesn't end with the session of the user.

#### Scenario: Token for an extraction

- **WHEN** a signed-in user asks for an exclusive token with a lifetime of 120 minutes
- **THEN** they get a new token, and their own one still works

#### Scenario: Without signing in

- **WHEN** an anonymous client asks for a token
- **THEN** the request fails with 401

### Requirement: Sessions survive a restart

The backend SHALL keep sessions in memory. It SHALL save the valid ones to the database after 10 minutes without activity of the user and when it stops, and load them with the first request of the user. After a crash, sessions that weren't saved SHALL be lost, and users have to sign in again.

If the user was deleted in the meantime, the backend SHALL skip saving and log a warning without the tokens. Any other error SHALL be reported as an error.

#### Scenario: Restart

- **WHEN** the backend is stopped and started while a token is valid
- **THEN** the token still works

#### Scenario: A deleted account

- **WHEN** an account is deleted while it has a session in memory
- **THEN** the backend logs a warning when it would save the session, and goes on

### Requirement: Protected operations

An operator SHALL be able to protect two operations with a master key. Both are off by default:

| Setting | Operations that need the key |
| --- | --- |
| `TWILL_PROTECTED_OPERATIONS_SIGN_UP` | registration, and the first sign-in with Google |
| `TWILL_PROTECTED_OPERATIONS_WORKSPACE_CREATION` | creation of a workspace |

The key SHALL come from `TWILL_PROTECTED_OPERATIONS_MASTER_KEY`. If one of the operations is protected and the key is empty, the backend SHALL NOT start. Clients SHALL send the key in the form field `masterKey`. If it is missing or wrong, the backend SHALL respond with 403 and SHALL NOT say more about the reason. The key SHALL NOT be written to the log.

People who are invited, and those who have an account, SHALL NOT need the key.

#### Scenario: Registration without the key

- **WHEN** registration is protected and somebody registers without a key
- **THEN** the response is 403, and no e-mail is sent and no account created

#### Scenario: An invited person

- **WHEN** registration is protected and an invited person signs in with their code
- **THEN** they can set a password without the key

#### Scenario: Empty key

- **WHEN** the creation of workspaces is protected and the key is empty
- **THEN** the backend doesn't start

### Requirement: Invitation e-mails

With e-mail on, the backend SHALL send an e-mail when a person is added to a team or as an administrator, and when a graph is shared with a person without an account. The link SHALL lead to the sign-in page for people who have an account, and to the page for setting a password, with the code and address filled in, for others. Values in the e-mail SHALL be escaped, so that a name can't insert HTML.

The templates contain the placeholder `{TWILL_ADDRESS}` for the address of the installation. The backend SHALL NOT replace it. The operator replaces it in their copies of the templates, as the README describes.

#### Scenario: A person without an account

- **WHEN** a person without an account is added to a team
- **THEN** they get an e-mail with a link that contains their code

#### Scenario: A person with an account

- **WHEN** a person with an account is added to a team
- **THEN** the link in the e-mail leads to the sign-in page and contains no code

### Requirement: Files of a graph

Each graph SHALL have its files. The API SHALL tell the uploaded documents from the files derived from them by the name:

| File | Name |
| --- | --- |
| uploaded document | `<name>.<extension>`, letters and digits only |
| PDF for processing | `<name>.optimized.pdf`, or `<name>.optimized.<number>.pdf` for several parts |
| compressed text | `<name>.compressed.md` |

- The list of files SHALL contain only uploaded documents.
- Reading SHALL work for all of these files.
- Uploading, replacing, deleting and processing SHALL accept only names of uploaded documents.
- Any other name SHALL be refused with 400.

A user SHALL need the right to read the graph for reading, and the right to edit it for everything else.

#### Scenario: The list after processing

- **WHEN** a document was converted and compressed, and a client lists the files
- **THEN** the list contains only the document

#### Scenario: A derived file can't be uploaded

- **WHEN** a client uploads a file named `report.compressed.md`
- **THEN** the response is 400

### Requirement: Reading and replacing files

Reading a file SHALL support a single byte range and conditional requests with `ETag` and `Last-Modified`. An upload SHALL state its size in advance, and SHALL be refused if it's larger than the configured limit.

Replacing or deleting a document SHALL also delete all files derived from it, so that a derived file always belongs to the current document.

#### Scenario: A document is replaced

- **WHEN** a client uploads a new version of a document that has a compressed text
- **THEN** the compressed text no longer exists

### Requirement: One change of a file at a time

Uploading, deleting, converting and compressing the same document SHALL NOT run at the same time. While one of them runs, another one for the same document SHALL be refused at once with 409. Different documents SHALL NOT block each other. When the work ends, successfully or not, the document SHALL be free again.

#### Scenario: Two compressions

- **WHEN** a compression of a document is running and a client starts another one
- **THEN** the second request gets 409, and the first one continues

#### Scenario: After a failure

- **WHEN** a conversion fails
- **THEN** the client can start it again

### Requirement: Conversion to PDF

`POST /graphs/{graphId}/files/{fileName}/optimized-pdf` SHALL convert a document to one or more PDF files within the limits given by `maxDocSize` and `maxPages`, with `overlappingPages` pages repeated at the start of the next part. It SHALL accept the extensions `pdf`, `doc`, `docx`, `xls`, `xlsx`, `ppt` and `pptx`. The old derived files of the document SHALL be deleted first. How the conversion runs is described in [document-conversion](../document-conversion/spec.md).

`GET` SHALL return the parts in their order, or an empty list. `DELETE` SHALL delete the PDF files and the compressed text.

#### Scenario: A long document

- **WHEN** a client converts a document with 250 pages and `maxPages=100`
- **THEN** several PDF files are created, and `GET` returns them in the order of the pages

#### Scenario: Invalid limits

- **WHEN** a client sends `maxPages=0`
- **THEN** the response is 400, and the old derived files stay

### Requirement: Compression

`POST /graphs/{graphId}/files/{fileName}/compressed` SHALL create a shorter text of a document from its PDF files, with at most `maxOutputTokens` tokens, up to 150,000. Without PDF files, it SHALL respond with 400.

For a document with one PDF, the backend SHALL ask `twill-ml` to compress it directly. For several, it SHALL compress up to three at the same time, each to at most `maxOutputTokensPerChunk` tokens, and then merge the texts in the order of the document, in several steps if they're too long for one. The compression and merging itself is described in [extraction-document-compression](../extraction-document-compression/spec.md) and [extraction-merge-and-compress](../extraction-merge-and-compress/spec.md).

The result SHALL appear as `<name>.compressed.md` only when it's complete.

#### Scenario: A document with three parts

- **WHEN** a client compresses a document with three PDF files
- **THEN** the result has the content of all three parts in their order

#### Scenario: No PDF

- **WHEN** a client compresses a document that wasn't converted
- **THEN** the response is 400 and says that the conversion is needed

### Requirement: Compression continues after a failure

If the compression of some parts fails, the backend SHALL still finish the others. It SHALL respond with 500 and the code `DocumentCompressionPartialFailure`, name the failed parts, and keep the finished ones in its temporary folder. The next attempt SHALL use them and compress only the missing parts.

The kept parts SHALL be used even if the next attempt has other limits or options. To start from the beginning, the client SHALL delete the compressed text first. When the compression succeeds, when the document is replaced or deleted, or when its PDF files are created again, the temporary files SHALL be deleted.

#### Scenario: One of three parts fails

- **WHEN** the second of three parts fails and the client repeats the request
- **THEN** only the second part is compressed again, and then all three are merged

### Requirement: Content of documents isn't logged

The backend SHALL NOT write the texts created by the compression to the log unless the operator turns it on. If such logging fails, the compression SHALL go on.

#### Scenario: Default settings

- **WHEN** a document is compressed
- **THEN** the log doesn't contain its text
