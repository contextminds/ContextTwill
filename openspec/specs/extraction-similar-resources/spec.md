# Similar Resource Search Specification

## Purpose

Find items in the knowledge base whose names or notes mean something similar to a given text. `GetSimilarResources` in `twill-ml` does this for the API endpoint `/api/similar-resources-from-text`. "Resource" is the name of a KB item in the backend.

## Requirements

### Requirement: Search by meaning

`GetSimilarResources` SHALL split the text into passages that fit the embedding model, compute their embeddings, and search the index described in [extraction-resource-indexing](../extraction-resource-indexing/spec.md) with each of them. Records with a similarity below 0.25 SHALL NOT be used.

The results of all passages SHALL be combined, so that items found by more passages and at better places come first. Each item SHALL be returned once, with the text that matched best and its similarity, and at most `limit` items in all. An empty text returns nothing.

#### Scenario: A short question

- **WHEN** the text is one sentence
- **THEN** the items whose names or notes are closest in meaning are returned, also when they use other words or another language

#### Scenario: An item matches several passages

- **WHEN** two passages of the text find different notes of the same item
- **THEN** the item is returned once, with the note that is more similar

### Requirement: Long texts

At most 100 embeddings SHALL be used for one search. In a longer text, neighbouring passages SHALL be combined into one embedding. If that would need more than 21 passages in one, 100 randomly chosen places of the text SHALL be used instead, so two searches with the same text can return different items.

#### Scenario: A text of several hundred passages

- **WHEN** the text has 300 passages
- **THEN** the search uses at most 100 embeddings, each made from several neighbouring passages

### Requirement: Only accessible items that match the filters

The search SHALL return only items the user can see in the scopes of the request. In a workspace, owners and admins see all its items, and other people see the items in folders they have access to. If the scopes give the user access to nothing, the result SHALL be empty.

Item types, tags, property values to include or exclude, and limits on the time of the last change SHALL narrow the result further.

#### Scenario: A member without access to a folder

- **WHEN** a team member searches a workspace, and the closest item is only in a folder they have no access to
- **THEN** the item isn't returned

#### Scenario: Filter by item type

- **WHEN** the request names the item type `decision`
- **THEN** only decisions are returned
