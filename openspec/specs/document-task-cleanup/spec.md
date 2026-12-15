# Document Task Cleanup Specification

## Purpose

Lets signed-in users cancel their own unfinished document-processing tasks, and delete the records and result files of their own finished ones, through `/scripts/docmap-api/mapping-tasks.php`.

## Requirements

### Requirement: Delete explicitly identified owned tasks
`DELETE /scripts/docmap-api/mapping-tasks.php` SHALL accept JSON `{"taskIds":["<shared-id>"]}` with 1 to 100 task IDs and require Bearer authentication. Each task SHALL belong to the user who uploaded the document. Workspace access alone SHALL not authorize deletion.

#### Scenario: Remove own finished tasks
- **WHEN** a signed-in user submits the IDs of their own finished tasks
- **THEN** the endpoint removes the task records and their result files and returns a per-ID result

#### Scenario: Foreign or ownerless task
- **WHEN** any requested task belongs to another user or has no recorded owner
- **THEN** the endpoint returns 403 and deletes nothing

#### Scenario: Missing authentication
- **WHEN** a request lacks a valid Bearer token
- **THEN** it returns 401 without deleting task or result data

### Requirement: Reject unfinished task deletion
Deletion SHALL require the state `completed` or `failed` and a recorded finish time. For any other task the endpoint SHALL return 409. A result file that still reports active processing SHALL also prevent deletion. An unfinished task has to be cancelled first.

#### Scenario: Task is still queued or processing
- **WHEN** any requested task is pending or in progress
- **THEN** the endpoint returns 409 and deletes nothing

#### Scenario: Failed task is finished
- **WHEN** a user's own task has failed, has a finish time and no result file that reports active processing
- **THEN** it can be deleted like a completed task

#### Scenario: Task record and result file disagree
- **WHEN** a task is recorded as finished but its result file still reports active processing
- **THEN** the endpoint returns 409 and deletes nothing

### Requirement: Repeat cleanup safely
An ID without a task SHALL give the result `alreadyAbsent`, and the endpoint SHALL NOT guess a file path for it. A missing result file SHALL NOT be an error. When a result file can't be deleted, the endpoint SHALL report the error and keep that task's record, so the request can be repeated. Files already deleted can't be restored.

#### Scenario: Repeat successful cleanup
- **WHEN** a user repeats the request for deleted IDs
- **THEN** each one gets the result `alreadyAbsent`

#### Scenario: Result file cannot be removed
- **WHEN** a result file can't be deleted
- **THEN** the endpoint reports the error for that task and keeps its record

### Requirement: Restrict cleanup to validated task results
The endpoint SHALL check the format of every ID and derive file paths only from the task records it's allowed to delete, inside the directory of result files. It SHALL reject paths sent by the caller, path traversal and symbolic links. This endpoint SHALL not delete graphs, attachments, workspaces or users.

#### Scenario: Malformed identifier
- **WHEN** an ID isn't 36 lowercase hexadecimal characters
- **THEN** the endpoint returns 400 before deleting data

#### Scenario: Result path is redirected
- **WHEN** a result file lies outside its directory or is a symbolic link
- **THEN** the endpoint reports an error and keeps the task's record

### Requirement: Cancel own unfinished tasks
`POST /scripts/docmap-api/mapping-tasks.php` SHALL accept JSON `{"cancel":["<shared-id>"]}` with 1 to 100 task IDs of the signed-in user. A pending or running task SHALL become `failed` with the error `Cancelled by user`. Its graph SHALL be deleted: at once when processing hasn't started, otherwise by the worker, which notices the cancellation at its next heartbeat and stops without saving results. An extraction that already runs in the backend can't be stopped, and its result SHALL be discarded. A finished task SHALL be reported as `alreadyFinished` and left unchanged.

#### Scenario: Cancel a waiting task
- **WHEN** a user cancels their own pending task
- **THEN** it becomes `failed`, its graph is deleted and the next document of the workspace can be processed

#### Scenario: Cancel a running task
- **WHEN** a user cancels their own task while a worker processes it
- **THEN** the worker stops without saving results and deletes the graph

#### Scenario: Someone else's task
- **WHEN** any requested task belongs to another user
- **THEN** the endpoint returns 403 and cancels nothing

### Requirement: Cleanup leaves other work alone
Deleting and cancelling SHALL only affect the tasks named in the request. Neither SHALL need an administrative secret.

#### Scenario: Other documents keep processing
- **WHEN** a user deletes their finished tasks while other users have documents in the queue
- **THEN** only the selected tasks are affected

#### Scenario: Cross-origin preflight
- **WHEN** the endpoint receives an OPTIONS request
- **THEN** the allowed methods include GET, POST, DELETE and OPTIONS, and the allowed headers include `Authorization` and `Content-Type`

### Requirement: Deletion says nothing about remote work
Whether a task can be deleted SHALL depend only on its record and result file. A deleted task SHALL NOT be presented as proof that the backend stopped working on the document.

#### Scenario: Remote outcome cannot be observed
- **WHEN** a timeout or a lost worker left it uncertain whether the backend is still working
- **THEN** the task can be deleted once it's recorded as finished, and the response makes no statement about the backend's work
