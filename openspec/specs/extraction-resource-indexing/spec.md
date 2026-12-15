# Resource Indexing Specification

## Purpose

Keep an index of the items in the knowledge base that can be searched by meaning. The backend tells `twill-ml` which items changed. [extraction-resource-mapping](../extraction-resource-mapping/spec.md) and [extraction-similar-resources](../extraction-similar-resources/spec.md) search the index. "Resource" is the name of a KB item in the backend.

## Requirements

### Requirement: Index created and changed items

`UpdateResource` SHALL accept a stream of items. For each created or changed item it SHALL store one record for each name and each note that isn't empty, with its embedding, in the OpenSearch index `resource_embeddings`.

It SHALL answer `ok` only when OpenSearch has accepted all records. Otherwise, the answer SHALL contain an error with a message.

#### Scenario: An item is saved

- **WHEN** the backend sends an item with two names and three notes
- **THEN** the item can be found by the meaning of each of these five texts

#### Scenario: OpenSearch rejects records

- **WHEN** OpenSearch answers the request but rejects some of the records, for example because the disk is full
- **THEN** the answer contains an error that says how many records were rejected

### Requirement: Compute each embedding once

Before computing embeddings, `UpdateResource` SHALL look up each different text in the index. It SHALL reuse the embeddings it finds and compute all the missing ones in one batch.

#### Scenario: All texts are known

- **WHEN** the index has embeddings for all texts of a request
- **THEN** the embedding model isn't used

#### Scenario: One text occurs several times

- **WHEN** several items in a request have the same name
- **THEN** its embedding is looked up or computed once and stored with each of them

### Requirement: Keep access and filter data with each record

Each record SHALL contain the graphs, workspaces, folders, owners, and viewers of the item, whether it is private, its item type, tags, properties, and the times it was created and last modified. Searches use them to return only what the user can see and what matches the filters.

#### Scenario: An item is in a folder

- **WHEN** an item of a graph in the folder `Contracts` is indexed
- **THEN** its records contain the folder and the workspace

### Requirement: Remove deleted items

When `UpdateResource` gets an item marked as deleted, it SHALL remove all records of that item.

#### Scenario: An item is deleted

- **WHEN** the backend reports that an item is in no graph any more
- **THEN** no search finds it

### Requirement: Remove folders and workspaces

`DeleteFolder` and `DeleteWorkspace` SHALL remove the folder or the workspace from all records that contain it. The records themselves SHALL stay. The backend reports items that are really deleted through `UpdateResource`.

#### Scenario: A folder is deleted

- **WHEN** a folder is deleted and its graphs stay in the workspace
- **THEN** their items are no longer found through the folder, and are still found by the workspace's owner and admins
