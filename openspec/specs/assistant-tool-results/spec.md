# Assistant Tool Results Specification

## Purpose
Defines what the assistant's knowledge-base retrieval tools (`knowledge_base_open_topics_overview`, `knowledge_base_get_items`,
`knowledge_base_get_item_details`, and the default categories of `knowledge_base_get_strategy_context`) return to the agent: the
shared item view (fields, the only dates it carries, summary and change history from notes, source documents, direct related
items and their bounds), the overview's newest-first ordering and counting without paging and its lean view above 100 items, search ranking and match text, the
depth of item details, the completion labels, and the obligation of tool descriptions and system prompts to name those fields. `docs/contracts/assistant-tool-results.md` describes the
results for clients.

## Requirements

### Requirement: Knowledge-base items share one item view
Every knowledge-base item returned by `knowledge_base_open_topics_overview`, `knowledge_base_get_items` and
`knowledge_base_get_item_details` SHALL be a JSON object with `uri`, `type` (the item type id), `label` (the first label) and
`status` (the lifecycle value, or `null` when the item carries no lifecycle status), and SHALL carry `itemDate`, `dueDate`,
`refersToTime`, `needsBoard` and `summary` whenever the underlying data holds them; every other status group SHALL pass through
verbatim under `properties`. The view has three levels: the compact view (overview results of at most 100 items, and
`knowledge_base_get_items`), the full view (`knowledge_base_get_item_details`) and the lean view (overview results of more than
100 items). The lean view carries only the fields named in "Overview results of more than 100 items use the lean item view";
the obligations on `needsBoard`, `summary`, `properties`, changes, sources and related items apply to the compact and full
views. Status values MUST be passed through with their own type: strings verbatim, booleans as JSON booleans, numbers as JSON
numbers. The view MUST NOT reinterpret a status value as an epoch timestamp. The view MUST NOT carry any
knowledge-base-internal timestamp under any name — not the node's `createdAt` or `lastModified`, not `itemEnteredKB`, and not
the timestamp of the status or summary note (no `statusSince`, no `summaryAsOf`); the only dates in the view are `itemDate`,
`dueDate`, `refersToTime` and the document dates of `sources` and `changes`.

#### Scenario: Year-only item date survives
- **WHEN** an item's `itemDate` status value is the string `2025`
- **THEN** the view carries `"itemDate": "2025"` and no `1970` date appears anywhere in the item

#### Scenario: No internal timestamps
- **WHEN** an item has `createdAt` and `lastModified` epochs, an `itemEnteredKB` status and timestamped `status` and `summary`
  rows
- **THEN** the view carries none of `createdAt`, `firstMentioned`, `lastModified`, `lastMentionedInKB`, `lastUpdatedInKB`,
  `itemEnteredKB`, `enteredKB`, `statusSince`, `summaryAsOf`

#### Scenario: Missing lifecycle is visible
- **WHEN** an item has no `status` row
- **THEN** the view carries `"status": null`

#### Scenario: Importance flag is a boolean
- **WHEN** an item's `needsBoard` status value is the string `False`
- **THEN** the view carries `"needsBoard": false`

#### Scenario: A deadline is shown as the due date
- **WHEN** an item has a `deadline` status row `2025-09-15` and no `dueDate` row
- **THEN** the view carries `"dueDate": "2025-09-15"`

#### Scenario: Domain properties pass through verbatim
- **WHEN** an item has a `confidence` status row with the string value `0.4`
- **THEN** the view carries `"properties": {"confidence": "0.4"}`

### Requirement: Summary and change history come from the item's notes
The item view SHALL take `summary` from the `summary` status value, else from the `initialDescription` note, else from the first
note that is not a plumbing note. From the item's `statusChangedReason` and `summaryDiff` notes, newest first, the compact view
(overview results of at most 100 items, get_items) SHALL carry `latestChange {date, kind, text, source}` with `kind` ∈
`statusChange` | `newInformation` and `text` cut at 300 characters, and the full view (item details) SHALL carry `changes[]` of
the same shape, at most 10 entries. `date` MUST be the source document's date taken from the note's `srcDocument` metadata
(`YYYY-MM-DD`, or `null` when the note names no source document); it MUST NOT be the note's own timestamp. Notes with subject
`S3Key` or `AccessibleUrl` and `summaryUpdate` notes MUST NOT be sent. An item carrying an `AccessibleUrl` note SHALL carry
`document: {"fullTextAvailable": true}` in the compact and full views.

#### Scenario: Latest change is the newest reason, dated by its document
- **WHEN** an item has `statusChangedReason` notes from documents dated 2025-07-01 and 2025-10-21 and a `summaryDiff` note from a
  document dated 2025-09-09
- **THEN** the compact view's `latestChange` is the 2025-10-21 status change with `"date": "2025-10-21"` and `"source"` naming
  that document, and the full view's `changes` lists all three newest first with kinds `statusChange`, `newInformation`,
  `statusChange`

#### Scenario: Change without a source document has no date
- **WHEN** a `statusChangedReason` note carries no `srcDocument` metadata
- **THEN** its change entry has `"date": null` and no `source`, and its text is still shown

#### Scenario: Plumbing never leaves the server
- **WHEN** a document item has `S3Key` and `AccessibleUrl` notes and no `summary` status
- **THEN** no note body containing `maps/` or `/api/graphs/` appears in the view and the item carries
  `"document": {"fullTextAvailable": true}`

#### Scenario: Summary falls back to the initial description
- **WHEN** an item has no `summary` status but an `initialDescription` note
- **THEN** `summary` is that note's body

### Requirement: Source documents are named with their dates
The item view SHALL carry `sources[]`: the distinct `srcDocument` names found in the item's note metadata, newest first by the
document date, each as `{name, date}` where `date` is the `srcDocument` timestamp as `YYYY-MM-DD` or `null`. The compact view
SHALL carry at most 3 sources and `moreSources` for the rest; the full view SHALL carry all of them, each with `uri` set to the
URI of the item's `authoredText` neighbour whose label equals the name, or `null` when there is none. Document neighbours MUST
NOT also appear under `related`.

#### Scenario: Compact view names the newest sources
- **WHEN** an item's notes name five distinct source documents
- **THEN** the compact view carries the three newest as `{name, date}` and `"moreSources": 2`

#### Scenario: Full view resolves document URIs
- **WHEN** an item's notes name `2025-03-04_planning-meeting.pdf` and the item has an `authoredText` neighbour with that label
- **THEN** the full view's source entry carries that neighbour's `uri`, and the neighbour is absent from `related`

### Requirement: Related items are direct, fetched completely and reported within a bound
When the PHP tool service fetches the neighbourhood of a batch of n described items it SHALL request `related-resources` with
`limit = min(1000, max(500, 10 × n))` in one call, falling back to per-item calls only when the batch call fails or groups
nothing. Only rows whose `relationType` is `Direct` SHALL be kept; two-hop and weak rows and neighbours without a semantic type
MUST be dropped. The view SHALL carry `related` as an object keyed by neighbour type id, listing neighbours in the backend's
order. The compact view SHALL list labels only, at most 8 neighbours per item; the full view SHALL list `{label, uri}`, at most
40 per item; both SHALL carry `moreRelated` with the count not shown when the cap applies.

#### Scenario: Whole neighbourhood available for a full batch
- **WHEN** 100 items are described and the backend holds 210 distinct direct neighbours for them
- **THEN** the related-resources request carries `limit=1000`, and every item's `related` plus `moreRelated` together account
  for all of that item's typed non-document direct neighbours (document neighbours feed `sources`, not `related`)

#### Scenario: Only direct relations
- **WHEN** the backend returns for an item one `Direct` row, one `TwoHops` row and one row without `stags`
- **THEN** the view's `related` holds only the `Direct` neighbour and `moreRelated` is absent

#### Scenario: Compact cap
- **WHEN** an item has 46 typed direct neighbours
- **THEN** the compact view carries 8 labels grouped by type and `"moreRelated": 38`

#### Scenario: Full cap with URIs
- **WHEN** an item has 119 typed direct neighbours and item details are requested
- **THEN** the full view carries 40 `{label, uri}` entries grouped by type and `"moreRelated": 79`

#### Scenario: Small batch still fetches generously
- **WHEN** 3 items are described
- **THEN** the related-resources request carries `limit=500`

### Requirement: The open-items overview lists the newest open items of every type, counts what it omits and offers no paging
`knowledge_base_open_topics_overview` SHALL list each requested item type separately, newest first (`sort=-created`), excluding
every closed lifecycle value and `deleted` and including items without a lifecycle status, with a listing limit of 1000 so that
the number of open items per type is known (reported as `"1000+"` when the listing is full). It SHALL accept `limit` (1–500,
default 100; a larger value SHALL be treated as 500) and take items round-robin across the requested types, newest first, until
`limit` items are selected. The result SHALL carry `itemView`, `counts` per requested type with `open`, `returned` and
`omitted`, `truncated` true when any type has omitted items, a `nextStep` sentence when `truncated` is true or the result is
lean, and `items` keyed by type id, each list ordered by the domain's boolean importance flag (`needsBoard` in the board model)
true first when it declares one, then newest `itemDate` (comparing precision-honest dates by the start of their period), then
newest `createdAt`. The tool SHALL NOT declare or accept any paging input (`offset`, `page`, cursor) and SHALL NOT declare a
`timeframe` input; when `truncated` is true, `nextStep` MUST name the two ways to reach omitted items — narrowing
`includeSections` and searching with `knowledge_base_get_items` — and MUST NOT suggest calling again for a next page.

#### Scenario: Newest items are present
- **WHEN** a workspace holds 225 open tasks and the overview is called with defaults
- **THEN** the task with the newest `createdAt` is among the returned tasks

#### Scenario: Default call is compact
- **WHEN** the overview is called without `limit` for a workspace with 367 open items
- **THEN** 100 items are returned in the compact view, `limit` is 100 and `itemView` is `"compact"`

#### Scenario: Small types are not crowded out
- **WHEN** a workspace holds 225 open tasks and 17 open decisions and the overview is called with `limit` 100 for both types
- **THEN** all 17 decisions are returned and `counts.decision` is `{open: 17, returned: 17, omitted: 0}`

#### Scenario: Omissions are counted and the next step is not a page
- **WHEN** the selection leaves 142 tasks unreturned
- **THEN** `counts.task.omitted` is 142, `truncated` is true, `nextStep` names `includeSections` and
  `knowledge_base_get_items`, and neither the result nor the tool definition mentions `offset`

#### Scenario: Narrowing to one type shows more of it
- **WHEN** the overview is called with `includeSections` `["task"]` and `limit` 100 for a workspace with 225 open tasks
- **THEN** the 100 newest open tasks are returned and `counts.task` is `{open: 225, returned: 100, omitted: 125}`

#### Scenario: A large limit shows a whole type
- **WHEN** the overview is called with `includeSections` `["task"]` and `limit` 500 for a workspace with 225 open tasks
- **THEN** all 225 open tasks are returned and `counts.task` is `{open: 225, returned: 225, omitted: 0}`

#### Scenario: Limit above the maximum is capped
- **WHEN** the overview is called with `limit` 2000 for a workspace with 1200 open tasks and `includeSections` `["task"]`
- **THEN** 500 tasks are returned and the result's `limit` is 500

#### Scenario: Ordering within a type
- **WHEN** returned risks include one with `needsBoard` true and `itemDate` `2025-07-01`, one with `itemDate` `2025-Q4` and one
  with `itemDate` `2025-10-21`
- **THEN** they are ordered: the `needsBoard` risk, then `2025-10-21`, then `2025-Q4`

#### Scenario: Items keyed by type id
- **WHEN** entities are requested in `includeSections`
- **THEN** they appear under `items.entity`, not `items.entitys`

### Requirement: Overview results of more than 100 items use the lean item view
When `knowledge_base_open_topics_overview` selects more than 100 items, every item in that result SHALL be a lean item: a JSON
object with `uri`, `type`, `label` and `status` (the lifecycle value, or `null`), plus `itemDate`, `dueDate` and `refersToTime`
whenever the underlying data holds them, each with the same value and type the compact view would give it. A lean item MUST NOT
carry `summary`, `latestChange`, `sources`, `moreSources`, `related`, `moreRelated`, `properties`, an importance flag (such as
`needsBoard`) or `document`. A result of at most 100 selected items SHALL use the compact view, whatever `limit` was requested.
The envelope SHALL carry `itemView`, `"lean"` or `"compact"`, saying which view its items use. Producing a lean result MUST NOT
request the items' related resources, and a lean result MUST NOT carry the related-items warning. A lean result SHALL carry a
`nextStep` that names `knowledge_base_get_item_details` as the way to read an item's summary, change history, sources and
related items. Selection, counts, `truncated` and the ordering of items within a type SHALL be the same as for a compact result
of the same selection; the ordering still applies the domain's boolean importance flag although lean items do not show it.

#### Scenario: Complete list of a large workspace
- **WHEN** a workspace holds 367 open items across the default sections and the overview is called with `limit` 500
- **THEN** all 367 items are returned, `itemView` is `"lean"`, `truncated` is false, and every item's keys are a subset of
  `uri`, `type`, `label`, `status`, `itemDate`, `dueDate`, `refersToTime`

#### Scenario: Lean items keep values and types
- **WHEN** a lean result includes an item whose `itemDate` status value is the string `2025` and that has no `status` row
- **THEN** that item carries `"itemDate": "2025"` and `"status": null`

#### Scenario: Large limit on a small workspace keeps the compact view
- **WHEN** a workspace holds 80 open items and the overview is called with `limit` 500
- **THEN** all 80 items are returned in the compact view and `itemView` is `"compact"`

#### Scenario: 101 selected items are lean
- **WHEN** the overview is called with `limit` 101 for a workspace with 225 open tasks and `includeSections` `["task"]`
- **THEN** 101 tasks are returned, all lean, and `itemView` is `"lean"`

#### Scenario: No neighbourhood fetch for a lean result
- **WHEN** the overview returns a lean result
- **THEN** the backend received no `related-resources` request for that call and the result carries no `warnings` about related
  items

#### Scenario: Lean result points at item details
- **WHEN** the overview returns a lean result with nothing omitted
- **THEN** `nextStep` is present and names `knowledge_base_get_item_details`

#### Scenario: A failed describe fails the whole lean result
- **WHEN** 300 items are selected and the backend rejects the describe request for the second 100 of them
- **THEN** the tool returns an error result with `error` and `detail`, and no partial list of items

### Requirement: Search results keep the backend ranking and show the match
`knowledge_base_get_items` SHALL return the compact item view for the backend's semantic matches in the backend's rank order,
exclude only `deleted` items, carry `matchedText` (the backend snippet cut at 160 characters) on an item when the snippet
differs from the label, and echo `query`, `itemTypes` and `counts.returned` in the envelope.

#### Scenario: Rank order preserved
- **WHEN** the backend ranks resource B above resource A
- **THEN** B precedes A in `items`

#### Scenario: Match text distinguishes near-duplicates
- **WHEN** a match's snippet is a note body different from its label
- **THEN** the item carries `matchedText` with that body cut at 160 characters, and an item whose snippet equals its label
  carries none

### Requirement: Item details return the full view in requested order
`knowledge_base_get_item_details` SHALL return the full item view (compact fields plus `aliases`, `tags`, `changes`, all
`sources`, `related` with URIs) for the requested URIs in requested order, with `counts {requested, returned, notFound}` and
`notFound` listing the URIs the backend did not describe. It SHALL describe
at most the first 100 requested URIs, and its `context` SHALL say how many were requested when there were more.

#### Scenario: Requested order and not-found report
- **WHEN** details are requested for URIs X, Y, Z and the backend describes only Z and X
- **THEN** `items` holds X then Z, `counts` is `{requested: 3, returned: 2, notFound: ["Y"]}`

### Requirement: Strategy context defaults to every category except strategic_info
`knowledge_base_get_strategy_context` SHALL, when `categories` is absent or empty, return every strategic category the workspace
declares except the one with id `strategic_info`, and SHALL report the categories it left out as `filters.notRequested`. An
explicit `categories` list SHALL be honoured, including `strategic_info`. The tool definition's `categories` property
SHALL declare that default and its description SHALL say that `strategic_info` is returned only when requested. When
`strategic_info` is the only declared category, the default SHALL be every declared category.

#### Scenario: Default call leaves out strategic info
- **WHEN** a board workspace holds 217 current strategy items of which 109 are `strategic_info` and the tool is called with no
  `categories`
- **THEN** 108 items are returned, `summary.categoryCounts` has no `strategic_info` key, `filters.categories` lists the five
  other categories and `filters.notRequested` is `["strategic_info"]`

#### Scenario: Explicit request includes it
- **WHEN** the tool is called with `categories` `["strategic_info"]`
- **THEN** the 109 `strategic_info` items are returned and `filters.notRequested` lists the other five categories

#### Scenario: Tool definition carries the default
- **WHEN** the tool definitions are expanded for the board customization
- **THEN** the strategy tool's `categories` property has `default` `["mission", "vision", "objective", "success_criterion",
  "non_goal"]` and its description names `strategic_info` as excluded by default

### Requirement: Tool completion labels state real counts
The `context` of a completed knowledge-base tool call SHALL be a plain string stating the result counts: for the overview the
returned and open totals with the per-type breakdown (e.g. `"100 of 367 open items returned (task 60/225, risk 18/66)"`), for
search `"<n> items found"`, for details `"<returned> of <requested> items described."` followed by a notice when more than 100 were
requested.

#### Scenario: Overview label counts items, not groups
- **WHEN** the overview returns 60 tasks of 225 open and 18 risks of 66 open
- **THEN** the completion label is `"78 of 291 open items returned (task 60/225, risk 18/66)"`

### Requirement: Tool descriptions and system prompts name the result fields and the absence of paging
The expanded `knowledge_base_open_topics_overview` definition SHALL declare `limit` with minimum 1, maximum 500 and default 100,
SHALL NOT declare `timeframe` or `offset`, and its description SHALL state the newest-first ordering, that related items are
labels to be followed with `knowledge_base_get_items`, that `counts` reports omissions, that there is no next page, that a
result of more than 100 items carries only uri, type, label, status and dates per item (`itemView` `"lean"`), that
`knowledge_base_get_item_details` gives the rest for chosen items, and that a `limit` above 100 is for tasks that need the
complete list of open items. Every shipped `system-prompt.txt` SHALL refer to `itemDate`, `latestChange` and `sources`, SHALL
tell the agent to follow a related item's label with `knowledge_base_get_items`, SHALL NOT refer to `dateOfOrigin`,
`firstMentioned`, `lastMentionedInKB`, `statusSince` or `summaryAsOf`, and SHALL NOT mention paging or `offset`. A
`system-prompt.txt` that states how many items the overview returns per call SHALL state 500 as the maximum and 100 as the
default, and SHALL say that results of more than 100 items are lean.

#### Scenario: Expanded tool definition
- **WHEN** the tool definitions are expanded for the board customization
- **THEN** the overview's `input_schema.properties` has `limit` with `maximum` 500 and `default` 100 and neither `offset` nor
  `timeframe`, and its description contains `knowledge_base_get_items`, `knowledge_base_get_item_details`, `counts` and
  `lean`

#### Scenario: Prompts follow the shape
- **WHEN** every `skills/*/system-prompt.txt` is read
- **THEN** each contains `itemDate`, `latestChange` and `knowledge_base_get_items`, and none contains `dateOfOrigin`,
  `statusSince`, `summaryAsOf`, `offset` or `next page`

#### Scenario: Prompts state the maximum
- **WHEN** a `skills/*/system-prompt.txt` describes the overview's per-call item count
- **THEN** it names 500 as the maximum and the lean view above 100, and does not say the overview returns at most 100 items

### Requirement: MCP results carry a prefix for links to items
Over MCP, a successful structured tool result that holds at least one item `uri` SHALL carry the top-level string
`itemLinkPrefix`, placed before the items. Its value SHALL be `{origin}/w/{workspaceId}/resource?uri=`, with the configured
public origin of the installation and the workspace of the connection. The prefix followed by the unchanged `uri` SHALL be the
address of that item's page. The text block and the structured content SHALL carry the same value.

#### Scenario: Search result over MCP
- **GIVEN** an installation with the public origin `https://twill.example.com`
- **WHEN** an app connected to workspace `aB3xY` calls `knowledge_base_get_items` and items are found
- **THEN** the result carries `"itemLinkPrefix": "https://twill.example.com/w/aB3xY/resource?uri="` once, and no item carries a
  link of its own

#### Scenario: The joined link opens the item
- **GIVEN** a result with that prefix and an item with the `uri`
  `http://rknown.com/data/RKnownObject/cD4zW/Budget%20for%20R%26D`
- **WHEN** a signed-in member of the workspace opens
  `https://twill.example.com/w/aB3xY/resource?uri=http://rknown.com/data/RKnownObject/cD4zW/Budget%20for%20R%26D`
- **THEN** the item page shows that item

#### Scenario: Every kind of result with items
- **WHEN** the overview (compact or lean), the search, the item details or the strategy context returns at least one item over
  MCP
- **THEN** the result carries `itemLinkPrefix`

#### Scenario: Results without item URIs
- **WHEN** a tool over MCP returns an error, a date and time, a skill, a source document, or a search without hits
- **THEN** the result carries no `itemLinkPrefix`

### Requirement: No link prefix when no working link can be built
A result over MCP MUST NOT carry `itemLinkPrefix` when the connection names no workspace or the installation has no valid public
origin. The tool call SHALL otherwise return the same result as with a prefix. The origin MUST come from the configuration and
MUST NOT be taken from the request.

#### Scenario: Connection without a workspace
- **WHEN** an app calls `knowledge_base_get_items` over an MCP address without `workspace`
- **THEN** the items are returned and the result carries no `itemLinkPrefix`

#### Scenario: No public origin configured
- **GIVEN** an installation whose public origin is empty or invalid
- **WHEN** an app with a valid token calls `knowledge_base_get_items`
- **THEN** the items are returned and the result carries no `itemLinkPrefix`

#### Scenario: Forged host header
- **WHEN** a request to the MCP endpoint names a foreign host in its `Host` header
- **THEN** `itemLinkPrefix`, when present, starts with the configured public origin

### Requirement: The built-in assistant's results have no link prefix
Tool results and tool descriptions that the built-in chat assistant receives MUST NOT contain `itemLinkPrefix`. Its answers
SHALL keep linking items by their bare `uri`, which the web app opens beside the conversation.

#### Scenario: Same search in the chat
- **WHEN** the built-in chat assistant calls `knowledge_base_get_items` in the same workspace
- **THEN** neither the result nor the tool's description mentions `itemLinkPrefix`

### Requirement: External apps are told how to link items
When links can be built, the MCP description of every tool that returns items SHALL say that a link to an item is
`itemLinkPrefix` followed by the item's `uri`, that the `uri` is to be copied without decoding or encoding it, and that the bare
`uri` is not a working link. The shipped assistant skill for external apps SHALL say the same, and SHALL tell the app to name
items without a link when the result has no `itemLinkPrefix`.

#### Scenario: Tool list of a workspace connection
- **WHEN** an app connected to a workspace lists the tools
- **THEN** the descriptions of `knowledge_base_open_topics_overview`, `knowledge_base_get_items`,
  `knowledge_base_get_item_details` and, where offered, `knowledge_base_get_strategy_context` name `itemLinkPrefix`
- **AND** the descriptions of the other tools don't

#### Scenario: Tool list without a workspace
- **WHEN** an app lists the tools over an MCP address without `workspace`
- **THEN** no description names `itemLinkPrefix`

#### Scenario: Answer in an app with the skill
- **GIVEN** an app with the assistant skill and a result that carries `itemLinkPrefix`
- **WHEN** the app's answer mentions an item from that result
- **THEN** the item's name links to the prefix followed by its `uri`
