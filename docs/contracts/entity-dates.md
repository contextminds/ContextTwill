# Entity dates

How dates are derived, stored, and compared for [KB Items](../glossary.md#kb-item-or-just-item). This contract binds the document upload in the frontend, the PHP scripts that ingest documents and map them into graphs (`twill-apache/scripts/docmap-api/`), the extraction prompts (`twill-ml/prompts/` and `customizations/<typeId>/prompts/`), and every consumer that reads `dc:created` or the `itemDate` / `itemEnteredKB` [Node Properties](../glossary.md#node-property).

The problem it solves: a document uploaded today may describe a decision made in 2019. Upload time, file timestamps, and the date the item itself carries are three different things, and only the last one is what a user means by "when is this item from". This contract keeps them separate, derives one always-present sort key from them, and records where each displayed date came from.

## 1. Kinds of time

| Name | Where it lives | Meaning | Shown to user |
|---|---|---|---|
| `itemDate` | Node Property (status group), string | The item's own date — when the decision was made, the event happened, the rule was introduced. Precision-honest. | **Yes** |
| `itemEnteredKB` | Node Property (status group), string | The day the item first entered the knowledge base. Written once, never updated. | Yes |
| `dc:created` (`createdAt`) | Node metadata, `xsd:long` epoch **seconds** | Derived internal sort key (§3). | **No** |
| `dc:modified` (`lastModified`) | Node metadata, `xsd:long` epoch **seconds** | When the node was last touched by the KB. | Yes (as "last modified") |
| `refersToTime` | Node Property, string | The time period the item's *content* is about. Unrelated to this contract, unchanged. | Yes |

`itemDate` replaces the former `timeOfOrigin` Node Property. `refersToTime` is a different kind of time and is untouched.

### Seconds and milliseconds

Timestamps are numbers since 1970-01-01T00:00:00Z. Their unit depends on the place:

| Where | Unit |
|---|---|
| Graph data: `dc:created` and `dc:modified` of nodes, `cm:timestamp` of notes | seconds |
| `srcDocument.timestampSec` in note metadata, and `docCreatedDate` at upload (§6) | seconds |
| Timestamp filters in backend API requests (`> 1769098800`) | seconds |
| Timestamps in backend API responses, such as `createdAt`, `lastModified` and the `timestamp` of statuses and notes | **milliseconds** |

## 2. Normalized date-string format

An `itemDate` value is a string in **exactly one** of four shapes:

| Shape | Example | Precision |
|---|---|---|
| `YYYY-MM-DD` | `2024-06-11` | day |
| `YYYY-MM` | `2024-06` | month |
| `YYYY-Qn` (n = 1..4) | `2024-Q2` | quarter |
| `YYYY` | `2024` | year |

Rules:

* Precision is carried by the **shape of the value alone**. There is no companion precision field.
* A value that does not match one of the four shapes MUST be treated as **absent** — not stored, not parsed, not displayed. Producers must not emit free-form dates (`september 2024`, `Q2/24`, `11.6.2024`).
* `itemEnteredKB` is always `YYYY-MM-DD`.
* Values are stored as strings, never as epoch numbers, so a vague value can never be rendered as a fake exact date.
* This is deliberately *not* EDTF: no qualifiers (`?`, `~`), no intervals, no Level-2 codes. The four shapes cover what extraction actually produces.

### 2.1 Parsing to epoch seconds (start-of-period fill)

When a date string must become a number (only for `dc:created`, §3), it is filled to the **start of its period at midnight UTC**:

| Value | Parsed to |
|---|---|
| `2024-06-11` | `2024-06-11T00:00:00Z` |
| `2024-06` | `2024-06-01T00:00:00Z` |
| `2024-Q2` | `2024-04-01T00:00:00Z` (Q1→Jan 1, Q2→Apr 1, Q3→Jul 1, Q4→Oct 1) |
| `2024` | `2024-01-01T00:00:00Z` |

Start-of-period fill is the Wikidata convention: vague dates sort conservatively old in newest-first lists. Ties between different items are acceptable because `dc:created` is never displayed.

The parse is **strict**: anything not matching a shape in §2 fails, and the failure falls through to the next rung of the ladder rather than guessing.

## 3. The `dc:created` ladder

For every **new** node written during document mapping, `generateTurtleFromLlmJson()` in `document_mapper.php` sets `dc:created` to the first available of:

1. the extracted `itemDate` for that entity, parsed per §2.1,
2. the validated `docCreatedDate` supplied at ingest (the user-confirmed document date),
3. `time()` — the moment of ingestion.

`dc:created` of an **existing** node is never modified.

Consequences:

* `dc:created` is an internal-only ordering key. Every shipped view keeps `orderBy: createdAt desc`, and that ordering now means *domain recency* rather than upload order.
* A 2019 decision uploaded in 2026 sorts at its 2019 position.
* No consumer may display `createdAt` to the user. Shipped customization files bind card and item-detail date slots to `itemDate` instead.
* `itemDate` MUST NOT be used as an `orderBy` property: its values are strings and do not sort numerically.

Rungs that do **not** appear server-side — filename patterns and file modification time — live client-side in the upload prefill (§6) and only ever reach the server as a user-confirmed `docCreatedDate`.

## 4. Three timestamp roles in the mapping pipeline

Graph serialization distinguishes three timestamps.

| Role | Value | Written to |
|---|---|---|
| `sortDate` | per **entity**: the ladder result (§3) | `dc:created` of new nodes |
| `claimDate` | per **document**: validated `docCreatedDate`, else `time()` | the timestamp of every regular status Node Property note and content [Node Note](../glossary.md#node-note) (`initialDescription`, `summaryUpdate`, …), and `dc:created` of the document node |
| `writeStamp` | `time()` | `dc:modified` of touched nodes; the note timestamps of `itemDate` and `itemEnteredKB` |

Why `claimDate` on statuses and notes: the backend aggregates a Node Property across graphs by **latest value wins** (see [Node Property](../glossary.md#node-property)). Stamping a note with the *document's* date makes that rule follow document recency, so processing an old document can no longer overwrite a status or a [Node Summary](../glossary.md#node-summary) asserted by a newer one.

Why `writeStamp` for `dc:modified`: "last modified" must keep meaning "recently touched in the KB" — KB item merging and the UI depend on that reading.

Why `itemDate` and `itemEnteredKB` notes are the exception: their correctness is enforced at **write time** by the precedence rule (§5), so the newest write is by construction the best value and unchanged latest-wins aggregation picks it.

## 5. `itemDate` write rule

The pipeline writes an `itemDate` note stamped with `writeStamp`, and only when the candidate value is **better** than what the item already has.

**New node** — always write, with the best available value:

| Candidate source | Provenance recorded |
|---|---|
| extracted from document text (ladder rung 1) | `extractedFromText` |
| confirmed document date (ladder rung 2) | `confirmedDocDate` |
| neither | nothing written |

**Existing node** — fetch the item's current aggregated `itemDate` (a `POST /api/resources` call from the PHP worker, which holds the user token and scopes) and compare before writing.

The intended comparison order:

1. **Provenance rank**, highest first: `userCorrected` > `extractedFromText` > `confirmedDocDate` > `clientPrefill`.
2. **Precision**, as a tie-break within the same rank: `day` > `month` > `quarter` > `year`.

Provenance outranks precision on purpose: an exact document date is still only a proxy for the item's own date. A vague `2019` extracted from the text of a document must beat a precise `2026-06-11` that is merely the document's own date.

`userCorrected` and `clientPrefill` have no producer yet. `userCorrected` is reserved at the top of the rank so a date-correction UI can be added without touching stored data.

### 5.1 Current rule: precision only

The mapper doesn't read the provenance of an existing `itemDate` yet. Until it does, `isItemDateBetter()` works like this:

* Compare by **precision only** (derivable from the value's shape, §2).
* On **equal precision, keep the existing value** — do not write.
* If the lookup itself **fails or cannot be made** (the `/api/resources` call errors, or the worker has no scopes to call with), **do not write** the `itemDate` for that existing node. Log it. Without knowing the stored value, writing risks replacing a better one, while skipping only postpones an improvement to the next document.

This protects a value that may have come from a higher-ranked source, at the cost of occasionally keeping a stale-but-equally-precise date.

None of this applies to new nodes, which have nothing to compare against and are always written.

`/api/resources` returns the metadata of a status (§5.2), so the mapper can be changed to the two-level comparison above. Nothing else in this contract changes then.

### 5.2 Provenance metadata

Every `itemDate` note carries note metadata using the mechanism described in [node-note-metadata.md](node-note-metadata.md) (a JSON object serialized into a string):

```json
{
  "dateSource": "extractedFromText",
  "srcDocument": {
    "name": "2026-06-09-board-meeting.pdf",
    "url": "https://<host>/api/graphs/{graphId}/files/{fileName}",
    "timestampSec": null
  },
  "inputSource": "userEdited"
}
```

* `dateSource` — one of `userCorrected`, `extractedFromText`, `confirmedDocDate`, `clientPrefill`. Required.
* `srcDocument` — the source document, same shape as the existing `srcDocument` metadata key.
* `inputSource` — the `docCreatedDateSource` value supplied at ingest (§6), when the client sent one. Optional.

Consumers must tolerate the metadata being absent, and must not render a placeholder in its place.

## 6. Document date at upload

`ingest_doc.php` accepts, per [php-endpoints.yaml](../../twill-test/contracts/php-endpoints.yaml):

* `docCreatedDate` — optional, **integer epoch seconds**, validated against plausible bounds (a date between 1900-01-01 and 2200-01-01). An invalid value is rejected with HTTP 400 naming the field rather than silently corrupting `dc:created`.
* `docCreatedDateSource` — optional, one of `llm`, `filename`, `metadata`, `fallback`, `userEdited`. Recorded as `inputSource` in `itemDate` provenance (§5.2). Absence stays valid.

The value the client sends is whatever the user confirmed in the upload date field. The frontend fills that field from, highest priority first: `llm` (the `infer_doc_date.php` inference call), `filename` pattern, file metadata (`lastModified`), then today as a fallback. Any user edit wins over all of them and is reported as `userEdited`.

Inference is **best-effort**: `infer_doc_date.php` returns `{"date": null}` for oversized or unsupported files and the client keeps its heuristic value silently. Ingest never depends on it.

## 7. `itemEnteredKB`

Written **only** when a node is created, under the same `$isNew` guard as `dc:created`:

* value = the current date as `YYYY-MM-DD`,
* note timestamp = `writeStamp`.

Because it is written exactly once per node ever, latest-wins aggregation cannot drift it and no merge rule is needed. Mapping a second document that matches an existing item writes no `itemEnteredKB`.

## 8. Display

* `itemDate` and `itemEnteredKB` are guaranteed to hold one of the four shapes (§2), because the pipeline discards anything else. Render `YYYY-MM-DD` through the locale date formatter of the current application language (`11. 6. 2024` in Czech, `Jun 11, 2024` in English); render `YYYY-MM`, `YYYY-Qn` and `YYYY` **verbatim**. Never expand a partial date into a fabricated exact one.
* Every **other** date-valued property (`refersToTime`, `dueDate`, `effectiveFrom`, `effectiveTo`, `reviewDue`, `deadline`) is outside this contract and deliberately accepts vague free-form values. Render a numeric value as a timestamp exactly as before, locale-format a `YYYY-MM-DD` string, and render anything else **verbatim**. Rendering must never suppress a value it does not recognize.
* Never parse a date *string* as a numeric epoch.
* `dc:created` / `createdAt` is never displayed at all (§3).

## 9. Known residual caveats

These are documented consequences of the current design, not defects to be fixed silently by consumers.

* **Equal `claimDate` is undefined.** When two documents assert conflicting values for the same Node Property with the identical claim timestamp, which one the backend's latest-value-wins aggregation reports is unspecified. Changing that would require a change in the backend.
* **An undated document can still overwrite newer state.** With no `docCreatedDate`, `claimDate` falls back to `time()`, so an old but undated document behaves like a document dated today. Mitigation is coverage, not logic: date inference and the confirmed prefill (§6) are there to make `docCreatedDate` present most of the time.
* **Precision-blind ties keep stale values.** See §5.1.
* **Legacy `timeOfOrigin` values are orphaned.** Values written before the rename remain in existing graphs but are not declared in any bundled template and are simply not displayed. There is no migration.
* **Old `dc:created` values are ingestion times.** Nodes mapped before this contract keep their old `dc:created`. That is a valid bottom-rung value, so ordering degrades gracefully rather than breaking.
