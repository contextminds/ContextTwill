# Backend Usage Limits Specification

## Purpose

The backend limits how much users, workspaces and graphs can use: storage, graphs, workspaces, conversations, invitations and search results. The limits depend on the subscription. This spec covers the limits of a Twill installation, how usage is counted, and how an operator changes a subscription. The technical limits that apply to everyone are in [backend-accounts](../backend-accounts/spec.md).

## Requirements

### Requirement: Subscriptions and limits

`twill-api/subscriptions.json` SHALL define the subscriptions, their limits, and which action counts against which limit. Every user, workspace, graph and anonymous client SHALL have the default subscription unless another one is set. The file of a Twill installation SHALL contain these limits:

| Limit | Value |
| --- | --- |
| size of the uploaded documents in the graphs of one user | 1,024 MB |
| workspaces of one user | 50 |
| graphs of one user outside of workspaces | 5,000 |
| graphs in one workspace | 10,000 |
| conversations in one graph | 500 |
| new members and administrators of one workspace | 50 per day |
| results of one full-text search | 1,000, or 30 without signing in |
| results of one request for related items | 1,000, or 80 without signing in |

An operator SHALL be able to replace the file, see [backend-runtime](../backend-runtime/spec.md). An action or a limit that the file doesn't define SHALL be unlimited.

#### Scenario: Default subscription

- **WHEN** a new user uploads documents with 900 MB in total
- **THEN** the uploads are accepted

#### Scenario: A higher limit

- **WHEN** an operator mounts a file with the storage limit 10240 and restarts the backend
- **THEN** every user with the default subscription can upload 10,240 MB

### Requirement: Check before the action, count after it

Before an action that counts against a limit, the backend SHALL check whether the limit allows it. If not, it SHALL refuse the request with 402 and the code `QuotaExceeded` and change nothing. It SHALL add the usage only after the action succeeds. If adding the usage fails, the action SHALL stay valid, and the error SHALL be logged.

A limit on the number of search results SHALL NOT refuse a request. It SHALL only shorten the result.

#### Scenario: The storage is full

- **WHEN** a user has used 1,020 MB and uploads a new document with 10 MB
- **THEN** the upload fails with 402, and the document isn't stored

#### Scenario: The action fails

- **WHEN** the creation of a workspace fails
- **THEN** the number of used workspaces doesn't change

#### Scenario: A large search

- **WHEN** a signed-in user asks for 5,000 results of a full-text search
- **THEN** they get at most 1,000

### Requirement: Who the usage counts for

- The size of a document SHALL count for the owner of the graph, whoever uploads it. Files derived from the document SHALL NOT count.
- A graph SHALL count for its workspace, or for its owner if it's in no workspace.
- A workspace SHALL count for its owner.

Deleting a document, graph, workspace or conversation SHALL give the usage back. Transferring a graph or a workspace SHALL check the limits of the new owner, count the usage for them, and give it back to the previous owner.

#### Scenario: A member uploads to a graph of somebody else

- **WHEN** a member uploads 10 MB into a graph that another person owns
- **THEN** the 10 MB count for the owner of the graph

#### Scenario: The new owner has no space

- **WHEN** a graph with 500 MB of documents is transferred to a user who has used 800 MB
- **THEN** the transfer fails with 402, and the graph keeps its owner

### Requirement: Counters

The numbers of graphs and workspaces SHALL be counted in the metadata when they're needed. Other usage SHALL be kept in counters in memory and saved to the table `sla.entity_counters`, at the latest when the backend stops. Deleting a user, workspace or graph SHALL delete its counters.

#### Scenario: Restart

- **WHEN** a user has used 300 MB and the backend is stopped and started
- **THEN** the backend still counts 300 MB for them

### Requirement: Changing a subscription

The operator's interface SHALL be protected by the secret key from `TWILL_BACKEND_SLA_SECRET_KEY`, which is part of the URL:

- `POST /purchase/{secretKey}` with `email` and `permalink` SHALL set the subscription named by `permalink` for a user. With `ended_at`, it SHALL end it, and the user SHALL get the default subscription.
- `DELETE /user/{secretKey}/{email}` SHALL delete an account, as described in [backend-accounts](../backend-accounts/spec.md).

With a wrong key, the route SHALL NOT exist. Subscriptions can be set only for users. Workspaces and graphs SHALL always have the default one. If the stored subscription isn't in the file any more, the default one SHALL apply.

#### Scenario: A user gets another subscription

- **WHEN** the operator's file defines the subscription `large` and the operator sets it for a user
- **THEN** the limits of `large` apply to that user

#### Scenario: Wrong key

- **WHEN** a request uses another key
- **THEN** the response is 404, and nothing changes
