# Item Type Vocabulary Specification

## Purpose

The item-type tokens that the services exchange: extraction, the PHP scripts, backend queries, assistant tool calls and workspace customizations. It says which token is canonical for a document, which tokens are reserved, and how tokens relate to the names people see.

## Requirements

### Requirement: Canonical authored-text item type

The item type for an authored document — a policy, report, meeting minutes, certificate, or other authored text with its own identity — SHALL be identified by the single machine token `authoredText` in every machine-facing position: the semantic type written into graph data, the type emitted by extraction, item-type filters on retrieval and search, tool-call item-type arguments, and the `itemTypes[].id` of a workspace customization that declares the type.

#### Scenario: Ingested document node carries the canonical token

- **WHEN** a document is uploaded and its graph is created
- **THEN** the node representing the document itself carries the item type `authoredText` (semantic type `http://rknown.com/data/SemanticType/authoredText`)

#### Scenario: Extractor tags a mentioned document with the same token

- **WHEN** extraction encounters a document mentioned in the source text (e.g. a policy the text refers to) in a workspace whose customization declares the type
- **THEN** the resulting entity carries the item type `authoredText` — the same token as an ingested document node, with no distinct "mentioned-only" type

#### Scenario: Retrieval by the canonical token finds both

- **GIVEN** a knowledge base holding an ingested document node and an entity extracted as a mentioned document
- **WHEN** a consumer filters items by item type `authoredText`
- **THEN** both items match, indistinguishably by type

### Requirement: Ingested and mentioned documents are one type

The system SHALL NOT distinguish, by item type, a document whose full text was ingested from a document merely mentioned in other texts. Whether the full text is held SHALL be observable only through the document node's own data (e.g. its source/attachment notes), never through a different type token.

#### Scenario: Mentioned document later ingested keeps its type

- **GIVEN** an item of type `authoredText` that was created from a mention (no full text held)
- **WHEN** the corresponding document's full text is later uploaded and mapped onto the same item
- **THEN** the item's type is unchanged — `authoredText` before and after

### Requirement: Retired tokens are reserved

The tokens `article` and `document` SHALL NOT be written as item types into new graph data, emitted by extraction, or accepted as the `id` of a declared item type in a workspace customization. The customization schema (`twill-apache/lifecycle/customization.schema.json`) and `validate-customization.py` SHALL reject a customization that declares an item type with id `article` or `document`. Graphs that older versions wrote with these tokens are not migrated, and queries SHALL NOT compensate for them with fallback matching.

#### Scenario: Customization declaring a retired id fails validation

- **WHEN** a customization document declaring an item type with id `document` (or `article`) is validated
- **THEN** validation fails, naming the reserved id

#### Scenario: Old data does not match the canonical filter

- **GIVEN** a graph written by an older version whose document node carries `SemanticType/article` or `SemanticType/document`
- **WHEN** a consumer filters by item type `authoredText`
- **THEN** that node does not match, and no service extends the query with the retired tokens

### Requirement: No aliasing between services

No service SHALL translate, alias, or substitute one item-type token for another when it passes the token on. The token supplied by a producer SHALL reach the backend, the graph, and every consumer verbatim. The only translation is inside extraction: the prompt calls the item type `entity` "named entity", and `twill-ml` turns the model's answer back into `entity` before it returns the result.

#### Scenario: Token round-trips verbatim

- **WHEN** any service sends an item-type token in a query or writes one into graph data
- **THEN** the token arrives at the backend and is stored exactly as the producer supplied it

#### Scenario: Named entity is internal to extraction

- **WHEN** the model returns an entity of the type "named entity"
- **THEN** the extraction result carries the item type `entity`

### Requirement: Display name decoupled from the machine token

The human-facing name of the authored-text type SHALL come from the `displayName` in the customization that declares it (e.g. "Document"/"Documents" and localizations), never from the machine token. Prose in documentation, tool descriptions, and UI copy MAY use the word "document"; only machine-facing token positions carry `authoredText`.

#### Scenario: UI shows Document for the canonical token

- **GIVEN** a workspace customization declaring item type id `authoredText` with displayName singular "Document"
- **WHEN** an item of that type is shown in the UI
- **THEN** the user sees "Document" (or its localization), and the token `authoredText` appears nowhere in the user interface
