# Backend Graph Data Specification

## Purpose

This spec covers how the backend stores the content of knowledge graphs and how items are found in them: lookup, full-text search, related items and merging. The similar-resource search by meaning belongs to `twill-ml`, see [extraction-similar-resources](../extraction-similar-resources/spec.md). The structure of the data is described by the [ontology](../../../docs/datamodels/graph-schema.ttl) and its [shapes](../../../docs/datamodels/graph-shapes.ttl).

## Requirements

### Requirement: Storage of graphs

The backend SHALL store the content of each graph as one Turtle file in its storage folder, next to a file with the data needed for access and search. These files are the source of truth. The index tables and the OpenSearch indexes SHALL be derived from them and can be rebuilt, see [backend-runtime](../backend-runtime/spec.md).

Deleting a graph SHALL remove its files and its entries in all indexes of the backend.

#### Scenario: A graph is deleted

- **WHEN** a user deletes a graph
- **THEN** its content can't be read any more
- **AND** items that appear only in this graph are no longer found

### Requirement: Saving a graph

`POST /graphs/{graphId}/data` SHALL replace the whole content of the graph. The user must have the right to edit it. The backend SHALL reject data with more than:

- 3,000 items and relations in the graph
- 7 tags on one item or relation
- 30 properties on one item or relation

Saving SHALL update the time of the last change and the indexes. With `waitForIndexing=true`, the response SHALL come after the indexes are updated, so that a search that follows sees the change. Without it, the response may come earlier.

#### Scenario: A graph is too large

- **WHEN** a client saves a graph with 3,001 items
- **THEN** the request fails, and the stored graph doesn't change

#### Scenario: A search right after saving

- **WHEN** a client saves a graph with `waitForIndexing=true` and then searches for a new item
- **THEN** the item is found

### Requirement: Revisions of graphs

Every graph SHALL have a revision number that grows by one with each save. Reading the content SHALL return the revision in the header `Revision`. When a client saves with this header, its value SHALL be the revision that the save creates, so one higher than the one the client read. If it isn't one higher than the current revision, the backend SHALL save nothing and SHALL respond with 409 and the current revision. Without the header, the backend SHALL save without this check.

#### Scenario: Two clients change the same graph

- **WHEN** two clients read revision 5, the first one saves with `Revision: 6`, and the second one then saves with `Revision: 6` too
- **THEN** the second request gets 409 with `Revision: 6`, and the change of the first client stays

### Requirement: Scopes

Search, lookup and related resources SHALL need at least one scope, which says where to look:

| Scope | Graphs |
| --- | --- |
| user | graphs the user owns or can view |
| workspace | all graphs of the workspace for its owner and administrators; for others the graphs in folders they can access |
| folder | graphs in the folder, if the user can access it |

A scope SHALL never extend the rights of the user. If the user can access none of the given scopes, the result SHALL be empty and not an error.

#### Scenario: A member searches a workspace

- **WHEN** a member with access to one of two folders searches in the scope of the workspace
- **THEN** the result has only items from graphs in that folder

#### Scenario: A workspace the user can't access

- **WHEN** a user searches in the scope of a workspace they don't belong to
- **THEN** the result is empty

### Requirement: Lookup of items

`/resources` SHALL return the labels, item types, properties, dates and source graphs of 1 to 100 items, given their URIs. It SHALL combine what the accessible graphs in the scopes say about an item.

#### Scenario: An item appears in two graphs

- **WHEN** a client looks up an item that two accessible graphs contain
- **THEN** the response describes it once, with both graphs as sources

#### Scenario: Too many items

- **WHEN** a client asks for 101 items in one request
- **THEN** the request fails with 400

### Requirement: Full-text search

`/resources/fulltext` SHALL search in the labels and descriptions of items. A match of the whole label SHALL rank highest, then a match of words in the label, then a match in the description. An empty text is allowed and SHALL return all items that pass the filters.

The client SHALL be able to filter by:

- item types the item must have, or must not have
- the time of creation or of the last change
- values of a property that the item must have, or must not have

and to sort by relevance, creation or last change. The limit must be between 1 and 10,000. The [usage limits](../backend-usage-limits/spec.md) can lower it further.

#### Scenario: The newest tasks

- **WHEN** a client searches with an empty text, the item type `Task` and sorting by the last change
- **THEN** the response has the most recently changed tasks

#### Scenario: An exact label

- **WHEN** one item has the label "Budget" and another one mentions the budget in its description
- **THEN** a search for "Budget" returns the first one before the second one

### Requirement: Related resources

`POST /related-resources` SHALL return the items connected to the given ones in the graphs of the scopes. Each result SHALL say how it is connected: `Direct`, `TwoHops` or `Weak`. Results can be filtered by item types and sorted by score, creation or last change.

The field `options` SHALL control which connections count:

| Option | Connections |
| --- | --- |
| none | direct ones and those through one other item |
| `-d` | direct ones only |
| `-w` | also weak ones: items that are only in the same graph |

The limit SHALL apply to the results after this selection and the filters. Unless the filter by item type excludes them, the results also contain the graphs that have the given items, marked as `Direct`.

#### Scenario: Direct connections only

- **WHEN** a client sends `options=-d` and `limit=25` for an item with 30 direct connections and many indirect ones
- **THEN** the response has 25 results, and all of them are `Direct`

#### Scenario: Default

- **WHEN** a client sends no option
- **THEN** the response can have `Direct` and `TwoHops` results but no `Weak` ones

### Requirement: Merging of items

`merge-resources` SHALL declare that several items are the same one. The target item SHALL take the place of the source items in all relations and properties, and SHALL keep one label: the one sent by the client, of at most 1,000 characters, or else its current one. The source items SHALL no longer be found.

- `POST /merge-resources` SHALL change the graphs that the user owns outside of workspaces.
- `POST /workspace/{workspaceId}/merge-resources` SHALL change all graphs of the workspace. It SHALL have an effect only for the owner and the administrators of the workspace.

#### Scenario: Two items for the same person

- **WHEN** an administrator of a workspace merges "J. Novak" into "Jana Novak"
- **THEN** the relations of both items lead to "Jana Novak" in all graphs of the workspace
- **AND** "J. Novak" is no longer found there

#### Scenario: A member without the right

- **WHEN** a member who isn't an administrator sends the same request
- **THEN** no graph changes

### Requirement: Folders and workspaces in the indexes

When a graph is added to a folder or removed from it, the indexes SHALL follow, so that search in the folder stays correct. When a folder or a workspace is deleted, the indexes SHALL stop connecting graphs with it.

#### Scenario: A graph is removed from a folder

- **WHEN** a graph is removed from the only folder that a member can access
- **THEN** the member's search no longer finds the items of the graph

### Requirement: Creation of the search indexes

On start, the backend SHALL create the OpenSearch indexes `labels`, `resource_embeddings` and the index of graph names when they're missing, with the definitions from the files `elastic-search-setting-*.json`. It SHALL NOT change an index that exists. If another process creates the index at the same time, the backend SHALL use that one. Any other error SHALL stop the start.

#### Scenario: Empty OpenSearch

- **WHEN** the backend starts and OpenSearch has no indexes
- **THEN** the three indexes are created

#### Scenario: The definition changed

- **WHEN** an index exists and its definition file was changed
- **THEN** the backend starts and the index stays as it is
