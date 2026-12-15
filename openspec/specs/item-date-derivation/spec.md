# Item Date Derivation Specification

## Purpose

How the mapper derives the date an item is about and keeps it apart from the time the item entered the knowledge base. The format, the order of sources and the reasons are described in [docs/contracts/entity-dates.md](../../../docs/contracts/entity-dates.md). The mapper is `generateTurtleFromLlmJson()` in `twill-apache/scripts/docmap-api/document_mapper.php`.

## Requirements

### Requirement: Normalized item date format
An item date value SHALL be a string in exactly one of four shapes: `YYYY-MM-DD` (day precision), `YYYY-MM` (month), `YYYY-Qn` with n in 1..4 (quarter), or `YYYY` (year). Consumers MUST derive precision from the shape of the value alone. Any value not matching one of the four shapes MUST be treated as absent.

#### Scenario: Vague extracted date is preserved at its true precision
- **WHEN** extraction yields the item date "2024-Q2" for an entity
- **THEN** the stored `itemDate` value is the string `2024-Q2`, not an expanded exact date

#### Scenario: Malformed value is rejected
- **WHEN** extraction yields an item date value of "september 2024"
- **THEN** the value fails the format parse and is treated as if no item date was extracted

### Requirement: dc:created derived by the fallback ladder
For every new node, the mapper SHALL set `dc:created` (xsd:long, epoch seconds) to the first available of: (1) the extracted `itemDate` parsed to epoch seconds, (2) the validated `docCreatedDate` supplied at ingest, (3) the current time. Parsing of non-day-precision values SHALL use start-of-period fill at midnight UTC (`2024` → Jan 1, `2024-Q2` → Apr 1, `2024-06` → Jun 1). `dc:created` of a node already in the knowledge base MUST NOT be modified.

#### Scenario: Extracted date wins over document date
- **WHEN** a document dated 2026-06-11 yields an entity whose extracted itemDate is "2019"
- **THEN** the new node's `dc:created` is the epoch value of 2019-01-01T00:00:00Z

#### Scenario: Ladder falls through on missing rungs
- **WHEN** an entity has no parseable extracted itemDate and the upload supplied no `docCreatedDate`
- **THEN** the new node's `dc:created` is the ingestion time

### Requirement: Three timestamp roles in graph serialization
The mapper SHALL distinguish three timestamps when serializing a mapped graph: `sortDate` (per-entity ladder result → `dc:created` on new nodes), `claimDate` (per-document: validated `docCreatedDate`, else ingestion time → the timestamp of every regular status note and content note, and `dc:created` of the document node), and `writeStamp` (current time → `dc:modified` on touched nodes, and the note timestamps of `itemDate` and `itemEnteredKB` status notes).

#### Scenario: Old document cannot overwrite a newer status
- **WHEN** a graph already holds status `done` asserted by a document with claimDate 2026-03-01, and a document with confirmed date 2024-05-01 asserting status `open` is processed afterwards
- **THEN** the `open` status note is written with timestamp 2024-05-01 and latest-value-wins aggregation still reports `done`

#### Scenario: Summaries follow document recency
- **WHEN** a summaryUpdate note is written while mapping a document with claimDate older than an existing summary note's timestamp
- **THEN** the new note carries the older claimDate as its timestamp and the existing newer summary remains the latest

#### Scenario: dc:modified reflects write time
- **WHEN** any node is created or updated during mapping
- **THEN** its `dc:modified` is the time of the write, regardless of the document's date

### Requirement: itemDate written only when better
The mapper SHALL write an `itemDate` status note stamped with `writeStamp`. For a new node it SHALL always write the best available value: the extracted item date, else the document date supplied at ingest (`docCreatedDate`), else nothing. For a node that is already in the knowledge base it SHALL first read the node's current aggregated `itemDate` and write only a value with higher precision (`day` > `month` > `quarter` > `year`). On equal precision it MUST keep the stored value. A stored value that isn't a normalized item date counts as absent. The lookup SHALL cover every such node the document refers to, however many there are. When the lookup fails, the mapper MUST NOT write `itemDate` for any of these nodes and MUST NOT treat the failure as the nodes having no current `itemDate`.

#### Scenario: A more precise date replaces a vague one
- **WHEN** the stored itemDate is "2024" and the document yields the item date "2024-06-11" for the same node
- **THEN** the mapper writes itemDate "2024-06-11"

#### Scenario: Equal precision keeps the stored value
- **WHEN** the stored itemDate is "2026-06-11" and the candidate is "2024-05-01"
- **THEN** both are day precision and the mapper does not write the candidate

#### Scenario: Write-time stamping keeps aggregation correct
- **WHEN** the mapper decides to write an itemDate value
- **THEN** the note timestamp is the current time, so the newest write is the aggregated winner

#### Scenario: Documents referring to more than 100 stored nodes
- **WHEN** a document refers to 150 nodes already in the knowledge base, each with a day-precision itemDate, and every candidate is also day precision
- **THEN** the lookup returns all 150 current values and no stored itemDate is replaced

#### Scenario: Failed lookup keeps stored values
- **WHEN** the lookup of the stored itemDates fails because the backend rejects or does not answer any part of it
- **THEN** no itemDate is written for nodes already in the knowledge base, while new nodes still receive theirs

### Requirement: itemDate provenance metadata
Every `itemDate` status note SHALL carry note metadata (see [docs/contracts/node-note-metadata.md](../../../docs/contracts/node-note-metadata.md)) with `dateSource` (`extractedFromText` or `confirmedDocDate`), the source document as `srcDocument`, and, when supplied at ingest, the `docCreatedDateSource` value as `inputSource`.

#### Scenario: Provenance recorded at write
- **WHEN** the mapper writes itemDate "2024-06-11" derived from the confirmed document date of `minutes.pdf`
- **THEN** the note metadata contains `dateSource: "confirmedDocDate"` and a `srcDocument` entry referencing `minutes.pdf`

### Requirement: itemEnteredKB written once at node creation
The mapper SHALL write an `itemEnteredKB` status note only for new nodes, with the current date (UTC) as `YYYY-MM-DD` and the note timestamp `writeStamp`. It MUST NOT write `itemEnteredKB` for nodes already in the knowledge base.

#### Scenario: First entry date is stable
- **WHEN** a node created on 2026-08-10 is later matched by mapping a second document on 2026-09-01
- **THEN** no new `itemEnteredKB` is written and the aggregated value remains "2026-08-10"
