# Backend Metadata Storage Specification

## Purpose

The backend keeps accounts, workspaces, teams, folders, the metadata of graphs, sessions and usage counters in PostgreSQL. This spec covers the database schema, how it is created, and how the backend connects to it. The rules for accounts and workspaces are in [backend-accounts](../backend-accounts/spec.md).

## Requirements

### Requirement: What is stored in PostgreSQL

The backend SHALL store its metadata in the database `cm`, in these schemas:

| Schema | Content |
| --- | --- |
| `core` | users, workspaces, administrators, teams and their members, folders and rights to them, graphs, graph tags, viewers, folders of graphs, conversations of graphs and their attachments |
| `api` | sessions, revisions of graphs |
| `sla` | usage counters |
| `data` | index tables of the `data` module |

The content of graphs SHALL be stored in files and not in the database, see [backend-graph-data](../backend-graph-data/spec.md). Uploaded documents SHALL be stored in S3 and not in the database.

`twill-apache` has its own tables in the same database. The backend SHALL NOT use them.

#### Scenario: A graph is saved

- **WHEN** a user saves the content of a graph
- **THEN** its Turtle file changes
- **AND** the database holds only its metadata and revision

### Requirement: IDs from the database

New users, workspaces, teams, folders and graphs SHALL get their numeric ID from PostgreSQL. The API SHALL show these IDs only in hashed form, see the hash salts in [backend-runtime](../backend-runtime/spec.md).

#### Scenario: A workspace is created

- **WHEN** a user creates a workspace
- **THEN** PostgreSQL assigns the number
- **AND** the API returns the hashed ID

### Requirement: Integrity rules in the database

The database itself SHALL guarantee that:

- an e-mail address belongs to at most one user
- a first-login code belongs to at most one user
- a user who owns a workspace or a graph can't be deleted
- deleting a workspace deletes its teams, folders and graphs
- deleting a user deletes their sessions, memberships and administrator roles
- deleting a folder keeps its subfolders and moves them to the top level
- a right to a folder is one of `CAN_READ`, `CAN_ADD` and `CAN_REMOVE`

#### Scenario: Two registrations with the same address

- **WHEN** two requests create a user with the same address at the same time
- **THEN** one of them fails

#### Scenario: The owner of a workspace is deleted

- **WHEN** something tries to delete the row of a user who owns a workspace
- **THEN** the database refuses it

### Requirement: Creation of the schema

The definition of the schemas `core`, `api` and `sla` SHALL be in `twill-api/core-sql/src/main/resources/schema.sql`. On each start, the backend SHALL run it in one transaction before any module uses the database. The script SHALL create only what doesn't exist. Several processes that start at the same time SHALL run it one after another.

The script SHALL NOT change a table that exists with another definition. A change to an existing table needs its own migration.

If the script fails, nothing SHALL be created and the start SHALL fail.

#### Scenario: Empty database

- **WHEN** the backend starts with an empty database
- **THEN** all schemas, tables and indexes are created before the first query

#### Scenario: Existing database

- **WHEN** the backend starts with a database that has all tables
- **THEN** the tables and their data stay as they are

#### Scenario: The script fails

- **WHEN** one statement of the script fails
- **THEN** none of its changes remain, the connections are closed and the backend doesn't start

### Requirement: Index tables

The `data` module SHALL create its index tables in the schema `data` itself when they're missing. They can be rebuilt from the stored graphs, see [backend-runtime](../backend-runtime/spec.md). The table `sla.entity_counters` SHALL come from the schema script, and the backend SHALL fail to start without it.

#### Scenario: An index table is missing

- **WHEN** the backend starts and a table in the schema `data` doesn't exist
- **THEN** the `data` module creates it

### Requirement: Connection to the database

The host, user and password SHALL come from `CM_POSTGRESQL_HOST`, `CM_POSTGRESQL_USER` and `CM_POSTGRESQL_PASSWORD`. All modules of the backend SHALL share one pool of 2 to 32 connections.

When the database fails repeatedly, the backend SHALL stop sending queries for a few seconds and fail requests at once, then try again.

#### Scenario: The database is restarted

- **WHEN** PostgreSQL is unavailable for a short time while the backend runs
- **THEN** requests fail with an error during that time
- **AND** the backend works again afterwards without a restart

### Requirement: Values without storage

Some values of the API have no column in the database. The backend SHALL fill them with fixed values: every graph is private, has no public link and belongs to no knowledge base. Requests that would need to store something else SHALL fail instead of being accepted and lost, see [backend-accounts](../backend-accounts/spec.md).

#### Scenario: A graph is read

- **WHEN** a client reads the metadata of a graph
- **THEN** the graph is marked as private
