# Backend S3 Emulator Specification

## Purpose

Twill stores documents through the S3 interface. So that an installation needs no AWS account for it, the backend contains a small S3 server that keeps the files in its storage folder. This spec covers which part of S3 it supports and what it guarantees. It isn't a general replacement for S3: it supports what the services of Twill need.

## Requirements

### Requirement: Separate optional server

The emulator SHALL run in the backend process on its own port, separate from the REST API. A Twill installation SHALL have it on, at port 8802 and with one private bucket `twill-files`. In the default settings of the backend module it is off, for installations that use AWS S3.

Its region and its only access key SHALL come from `TWILL_AWS_REGION`, `TWILL_S3_ACCESS_KEY_ID` and `TWILL_S3_SECRET_ACCESS_KEY`. Buckets SHALL be defined in the configuration and can't be created through the interface. Invalid settings, or an error while the emulator starts, SHALL stop the backend.

#### Scenario: A document is uploaded

- **WHEN** a user uploads a document in a Twill installation without AWS
- **THEN** the backend stores it through the emulator in `${TWILL_DATA_DIR}/storage/s3-emulator`

#### Scenario: An unknown bucket

- **WHEN** a client asks for a bucket that isn't configured
- **THEN** the response is 404 with the code `NoSuchBucket`

### Requirement: Supported operations

The emulator SHALL support these operations:

- `ListObjectsV2` with prefix, delimiter and paging, at most 1,000 keys per page
- `HeadObject` and `GetObject`, with one byte range
- `PutObject` and `DeleteObject`
- uploads in parts: create, upload a part, copy a part from another object, complete and abort

It SHALL answer other operations and parameters, such as ACLs, tags, encryption, versions or presigned URLs, with 501 `NotImplemented`. It SHALL NOT ignore a parameter that would change the result.

Errors SHALL have the XML form of S3, with a code that S3 clients know and with an ID of the request.

#### Scenario: A long list

- **WHEN** a client lists a prefix with 2,500 objects page by page
- **THEN** it gets each object once, in the order of their keys, in three pages

#### Scenario: An unsupported parameter

- **WHEN** a client uploads an object with an ACL
- **THEN** the response is 501, and nothing is stored

### Requirement: Access

Every request SHALL be signed with AWS Signature Version 4 in the `Authorization` header. The emulator SHALL refuse a wrong signature or key, and a request whose time differs by more than 15 minutes, with 403. It SHALL check the content against the signed SHA-256 sum and against `Content-MD5` if the client sends them.

Reading an object without a signature SHALL be possible only in a bucket that is configured for public reading. The bucket of a Twill installation is not.

#### Scenario: Reading without a signature

- **WHEN** a client reads a document from `twill-files` without a signature
- **THEN** the response is 403

#### Scenario: Damaged content

- **WHEN** the received content doesn't match the signed SHA-256 sum
- **THEN** the upload fails with 400, and the previous version of the object stays

### Requirement: An object is always complete

A new version of an object SHALL become visible only when all of its content is stored. Until then, readers SHALL get the previous version, and a reader who has started SHALL get the whole version they started with. An upload that fails or is interrupted SHALL leave no visible trace. When two clients write the same object, the last one to finish wins.

This SHALL hold also when the process ends in the middle of an upload. On start, the emulator SHALL remove unfinished uploads and check that the content of every object is there. If it isn't, the start SHALL fail.

#### Scenario: Reading during a replacement

- **WHEN** a document is being replaced and somebody reads it
- **THEN** they get the whole old document or the whole new one

#### Scenario: A crash during an upload

- **WHEN** the backend is killed in the middle of an upload
- **THEN** after the next start the object has its previous content, or doesn't exist if it's new

### Requirement: Conditional writing

With `If-Match`, the emulator SHALL write an object only if its current `ETag` is the given one. Otherwise it SHALL respond with 412. This SHALL work for a simple upload and for an upload in parts.

#### Scenario: Two changes of one file

- **WHEN** two clients write the same file with the same `If-Match`
- **THEN** one of them succeeds, and the other one gets 412

### Requirement: Uploads in parts

A client SHALL be able to upload parts in any order and to replace a part before it completes the upload. Every part except the last one SHALL have at least 5 MiB. The emulator SHALL check the list of parts and their `ETag` on completion. Until then, the object SHALL NOT exist or change.

Unfinished uploads SHALL be deleted after one hour without activity. They're kept only in memory, so a restart ends them, and the client has to start again.

#### Scenario: A part is missing

- **WHEN** a client completes an upload with a part that it didn't upload
- **THEN** the request fails with `InvalidPart`, and the client can still upload the part and complete the upload

#### Scenario: A client disappears

- **WHEN** a client uploads two parts and does nothing more for an hour
- **THEN** the parts are deleted

### Requirement: Checksums

When a client asks for a checksum with `x-amz-checksum-mode: ENABLED` while reading a whole object, the emulator SHALL return its CRC32 if it has one. The AWS clients used by Twill then check the content they receive. Reading a byte range SHALL NOT return a checksum of the whole object.

#### Scenario: A client checks the content

- **WHEN** the AWS client reads a whole document with the checksum mode on
- **THEN** the checksum in the response matches the content

### Requirement: Limits

The emulator SHALL protect the backend with these limits, which the operator can change:

| What | Limit |
| --- | --- |
| size of an object | 1 GB |
| size of a part | 128 MB |
| unfinished uploads in parts | 128 |
| transfers at the same time | 32 |
| time for one request | 5 minutes |

When there are too many uploads or transfers, it SHALL respond with 503 `SlowDown`, after which AWS clients try again.

#### Scenario: Too many transfers

- **WHEN** 32 transfers are running and another one starts
- **THEN** it gets 503 `SlowDown`, and the running ones aren't affected

### Requirement: Names can't leave the storage folder

The names of objects SHALL NOT be used as file names on the disk. The emulator SHALL refuse symbolic links inside its storage folder. No name of an object SHALL make it read or write a file outside of the folder.

#### Scenario: A name with a path

- **WHEN** a client stores an object whose name contains `..`
- **THEN** no file outside of the storage folder is created or changed
