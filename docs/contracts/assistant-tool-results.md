# Assistant tool results (knowledge-base retrieval tools)

What `knowledge_base_open_topics_overview`, `knowledge_base_get_items` and `knowledge_base_get_item_details` return to the
[Agent](../glossary.md#agent) — the same payload over the Bedrock chat endpoint (`toolResult.content[0].json`) and over MCP
(`tools/call` JSON text + `structuredContent`), except that results over MCP also carry
`itemLinkPrefix` (see [Envelopes](#envelopes)). The `assistant-tool-results` spec has the requirements; this page is the
field reference. Implemented in `kb-item-view.php` and `tool-service.php` in `twill-apache/scripts/llm-api/tools/`, and for the
strategy context in `CM_Backend::buildKnowledgeBaseStrategyContext()` (`twill-apache/scripts/cm_backend_client.php`).

## Item view

| Field | Compact (overview up to 100 items, get_items) | Full (item details) | Source |
|---|---|---|---|
| `uri`, `type`, `label` | always | always (+ `aliases` when the item has more than one label) | resource id, semantic tag, labels |
| `status` | always (`null` = no lifecycle recorded) | always | `status` group |
| `itemDate`, `refersToTime`, `dueDate` | verbatim strings, when present | same | `itemDate`, `refersToTime`, `dueDate` (else `deadline`) groups |
| boolean importance flags (e.g. `needsBoard`) | JSON boolean, when the item carries the group | same | every boolean-typed node property of the customization |
| `properties` | every other status group, verbatim | same | domain properties (`strategicCategory`, `effectiveFrom`, `confidence`, …) |
| `summary` | summary property → `initialDescription` → first content note | same | |
| `latestChange {date, kind, text, source}` | newest of `statusChangedReason`/`summaryDiff` notes | — | `kind`: `statusChange` \| `newInformation`; text ≤ 300 chars; `date` = the source document's date, `null` without one (and then no `source`) |
| `changes[]` | — | ≤ 10, newest first | same notes |
| `sources[] {name, date}` | ≤ 3 newest + `moreSources` | all, each with `uri` (or `null`) | `srcDocument` note metadata only; `uri` from the `authoredText` neighbour with that label |
| `related {type: …}` | labels, ≤ 8 + `moreRelated` | `{label, uri}`, ≤ 40 + `moreRelated` | `related-resources` direct, typed neighbours in score order; documents excluded |
| `tags` | — | when present | plain (non-semantic) tags |
| `document {fullTextAvailable: true}` | items with an `AccessibleUrl` note | same | fetch text with `knowledge_base_get_document_text` |

**Lean view** (overview results of more than 100 items, `itemView: "lean"`): `uri`, `type`, `label`, `status` (always;
`null` = no lifecycle recorded) and `itemDate`, `dueDate`, `refersToTime` when present, in that order and with the compact
view's values. Nothing else: no `summary`, `latestChange`, `sources`, `related`, `properties`, importance flag or
`document`; `knowledge_base_get_item_details` gives those for chosen items. Items are still ordered by the importance flag
first, although the flag is not shown.

Never emitted: `S3Key`/`AccessibleUrl` bodies, `summaryUpdate` chains, and any KB-internal timestamp — `createdAt`/`firstMentioned`, `lastModified`/`lastMentionedInKB`, `itemEnteredKB`, status or summary note timestamps (`statusSince`, `summaryAsOf`).

- **Dates.** `itemDate`, `refersToTime` and `dueDate` are status values passed through as stored (`2025`, `2025-Q2`,
  `2026-07`, `2026-06-30`) and never read as epochs. `sources[].date` and `changes[].date` are the note's
  `srcDocument.timestampSec` as `YYYY-MM-DD` (UTC); the backend sends seconds or milliseconds and both are accepted, while a
  value that is not numeric or falls outside 1971 to 2200 gives `null`. These are the only dates in the view.
- **Sources and documents.** `sources[]` lists only the documents the item's notes name. A document neighbour
  (`authoredText`) contributes nothing but the full view's `sources[].uri` for a name the notes already carry; it is never
  listed under `related` and appears nowhere else.
- **Links to items.** Over MCP, the link to an item is the result's `itemLinkPrefix` followed by the item's `uri`,
  unchanged. Elsewhere, build the link from the workspace ID and the `uri`: the `workspace-resource-detail-page` spec has
  examples and says when the `uri` has to be encoded.
- **Importance.** Every boolean-typed property is rendered as a JSON boolean, but only the domain's importance-role property
  orders the overview, and only when it is boolean-typed (`needsBoard` in the `board` template). An enum importance such as
  `priority` in the `product-dev` template stays verbatim under `properties` and orders nothing.

## Envelopes

`scope` is `"workspace:<id>"` or `"user"` (the strategy context keeps its list of scopes).

Over MCP, every result below that holds at least one item `uri` starts with `itemLinkPrefix`, for example
`"https://twill.example.com/w/aB3xY/resource?uri="`: the installation's public origin (`MCP_OAUTH_PUBLIC_ORIGIN`) and the
workspace of the connection. It is absent when the connection names no workspace or no valid public origin is configured, and
from errors and results without items. Results of the chat assistant never carry it. Added in `mcp.php`.

- overview: `{type: "KnowledgeBaseOpenItemsOverview", scope, statusFilter, ordering, limit, itemView, counts: {<type>: {open, returned, omitted}}, truncated, warnings?, nextStep?, items: {<type>: [...]}}`.
  `limit` (1–500, default 100; larger values are treated as 500) is shared round-robin across the requested types, newest `createdAt` first; closed lifecycle
  values and `deleted` are excluded, items without a lifecycle (`status: null`) are included. `open`/`omitted` are integers,
  `"1000+"` when the listing was full, `null` when that type's listing failed. `counts` names every requested type, `items`
  only the types with returned items, keyed by type id. Within a type: the boolean importance flag true first (when the
  domain has one), then newest `itemDate` (precision-honest dates compared by the start of their period), then newest
  `createdAt`; `ordering` says which applies (it ends `needsBoard first, then newest itemDate` on the board model and
  `newest itemDate first` without a boolean importance flag). There is no paging: when `truncated`, `nextStep` points at
  narrowing `includeSections` or searching with `knowledge_base_get_items`. `itemView` is `"compact"` for up to
  100 selected items and `"lean"` above that; a lean result is described without its related items (no `related-resources`
  call, so no related warning) and always carries a `nextStep` naming `knowledge_base_get_item_details`. Context label: `"<returned> of <open> open items returned (<type> a/b, …)"`
  (`?` for a failed listing).
- get_items: `{type: "KnowledgeBaseRelatedItems", scope, query (≤200 chars), itemTypes: "all" | [...], ordering, counts: {returned, limit}, warnings?, nextStep?, items: [...]}`,
  items in backend rank order (at most `limit` = 40 hits, `deleted` excluded, a repeated hit kept once), `matchedText` (the
  backend snippet, ≤ 160 chars) when the snippet differs from the label; `nextStep` when any item is returned. Context:
  `"<n> items found"`.
- item details: `{type: "KnowledgeBaseItemDetails", scope, ordering, counts: {requested, returned, notFound: [...]}, warnings?, items: [...]}`
  in requested order; URIs are matched exactly as requested (percent-encoded ids included). Context:
  `"<returned> of <requested> items described."` (+ the 100-URI cap notice).
- `warnings?` (the three envelopes above): a list of one-sentence strings about a degraded result that is not an error,
  placed before `items`; today only the failed related fetch described under Errors. Absent when there is nothing to warn
  about.
- strategy context: `{type: "KnowledgeBaseStrategyContext", description, scope: [...], filters: {categories, detail, includeHistorical,
  notRequested}, summary: {totalItems, categoryCounts}, items: {<category>: [...]}}`. `filters.categories` lists the categories returned (default: every declared category
  except `strategic_info`, or every declared category when `strategic_info` is the only one) and `filters.notRequested` the
  declared categories left out (`[]` when none). An explicit `categories` list is honoured, `strategic_info` included.

## Errors

A failed listing, search or describe call is a tool error, never an empty result: `{error, detail: {httpCode, message}}`,
context `"Error <error>"`, over MCP `isError: true`; a transport failure's message never carries the backend address.
`error` is `Failed to list open items` or `Failed to describe open items` (overview), `Failed to search matching items` or `Failed to describe matching
items` (get_items), `Failed to describe items` (item details), `Failed to list strategy items` or `Failed to fetch strategy
items` (strategy context). One failed per-type listing in the overview is not an error: that type reports `open: null`. The call fails only when every
listing fails.
A failed `related-resources` fetch is not an error either: the items are returned without
`related`/`moreRelated` (and, in the full view, with `sources[].uri` `null`) under a normal context label, and the envelope
carries `warnings: ["Related items unavailable for <n> of <returned> items (the related-resources fetch failed): a missing
related list there does not mean the item has no neighbours."]`. The per-item fallback (run when the batch call fails or
groups nothing) stops at the first call that fails (transport-level, i.e. no response, or non-2xx) and keeps the
neighbourhoods fetched before it, so an outage costs one timeout per tool call instead of one per item; `<n>` counts the
item whose call failed and every item after it. `warnings` is absent when every neighbourhood was fetched.

## Examples

The data is made up. Long strings are cut at `…`, and lists are shortened.

**Overview** (`counts` and `items` show two of the requested types):

```json
{
  "type": "KnowledgeBaseOpenItemsOverview",
  "scope": "workspace:aB3xY",
  "statusFilter": "open lifecycle statuses (draft, proposed, active, mitigating…",
  "ordering": "newest first (round-robin across the requested types); within a type: needsBoard first, then newest itemDate",
  "limit": 100,
  "itemView": "compact",
  "counts": {
    "task": {"open": 225, "returned": 21, "omitted": 204},
    "decision": {"open": 17, "returned": 17, "omitted": 0}
  },
  "truncated": true,
  "nextStep": "Some open items were omitted (see counts); there is no next page. To see more of…",
  "items": {
    "task": [
      {
        "uri": "http://rknown.com/data/RKnownObject/cD4zW/Move%20the%20archive%20to%20the%20new%20building",
        "type": "task",
        "label": "Move the archive to the new building",
        "status": "active",
        "itemDate": "2026-06-30",
        "refersToTime": "2026-07",
        "needsBoard": false,
        "summary": "The archive moves to the new building in July…",
        "latestChange": {
          "date": "2026-06-30",
          "kind": "statusChange",
          "text": "The movers are booked for 21 July.",
          "source": "2026-06-30_team-meeting.pdf"
        },
        "sources": [{"name": "2026-06-30_team-meeting.pdf", "date": "2026-06-30"}],
        "related": {
          "event": ["Opening of the new building"],
          "entity": ["Example Movers"]
        }
      }
    ],
    "decision": [
      {
        "uri": "http://rknown.com/data/RKnownObject/eF5vU/Keep%20the%20old%20lease%20until%20the%20end%20of%202026",
        "type": "decision",
        "label": "Keep the old lease until the end of 2026",
        "status": null,
        "itemDate": "2025",
        "summary": "Earlier board decision to keep the old lease…",
        "sources": [{"name": "2025-10-21_lease-proposal.pdf", "date": "2025-10-21"}],
        "related": {"topic": ["Office space"]}
      }
    ]
  }
}
```

**Search** (one of 29 items; `moreSources` and `moreRelated` count what the tool left out):

```json
{
  "type": "KnowledgeBaseRelatedItems",
  "scope": "workspace:aB3xY",
  "query": "water damage in the archive",
  "itemTypes": "all",
  "ordering": "by semantic relevance to the query, best match first",
  "counts": {"returned": 29, "limit": 40},
  "nextStep": "Related items are labels only: to follow one, call knowledge_base_get_items with…",
  "items": [
    {
      "uri": "http://rknown.com/data/RKnownObject/gH6tS/Water%20damage%20in%20the%20basement",
      "type": "risk",
      "label": "Water damage in the basement",
      "status": "resolved",
      "itemDate": "2026-06-30",
      "summary": "The basement flooded twice in 2025…",
      "latestChange": {
        "date": "2026-05-19",
        "kind": "statusChange",
        "text": "The risk is closed after the repair of the drains.",
        "source": "2026-05-19_team-meeting.pdf"
      },
      "sources": [{"name": "2026-06-30_half-year-report.pdf", "date": "2026-06-30"}],
      "moreSources": 5,
      "related": {"topic": ["Building maintenance"]},
      "moreRelated": 1,
      "matchedText": "The basement, where the archive is stored, flooded twice…"
    }
  ]
}
```

**Item details:**

```json
{
  "type": "KnowledgeBaseItemDetails",
  "scope": "workspace:aB3xY",
  "ordering": "as requested; related items grouped by type in relevance order, capped per item (moreRelated = not shown); changes newest first",
  "counts": {"requested": 1, "returned": 1, "notFound": []},
  "items": [
    {
      "uri": "http://rknown.com/data/RKnownObject/cD4zW/Example%20Movers",
      "type": "entity",
      "label": "Example Movers",
      "status": "active",
      "itemDate": "2026-06-30",
      "needsBoard": false,
      "summary": "Example Movers is the company that moves the archive…",
      "changes": [
        {
          "date": "2026-04-07",
          "kind": "statusChange",
          "text": "The company confirmed its offer.",
          "source": "2026-04-07_team-meeting.pdf"
        }
      ],
      "sources": [
        {
          "name": "2026-06-30_team-meeting.pdf",
          "date": "2026-06-30",
          "uri": "http://rknown.com/data/RKnownObject/cD4zW/2026-06-30_team-meeting.pdf"
        }
      ],
      "related": {
        "task": [
          {
            "label": "Move the archive to the new building",
            "uri": "http://rknown.com/data/RKnownObject/cD4zW/Move%20the%20archive%20to%20the%20new%20building"
          }
        ]
      },
      "moreRelated": 29
    }
  ]
}
```

**Strategy context** (one of 108 items):

```json
{
  "type": "KnowledgeBaseStrategyContext",
  "description": "Long-term strategic context from the knowledge graph.",
  "scope": ["workspace:aB3xY"],
  "filters": {
    "categories": ["mission", "vision", "objective", "success_criterion", "non_goal"],
    "detail": "standard",
    "includeHistorical": false,
    "notRequested": ["strategic_info"]
  },
  "summary": {
    "totalItems": 108,
    "categoryCounts": {"mission": 4, "vision": 6, "objective": 54, "success_criterion": 21, "non_goal": 23}
  },
  "items": {
    "mission": [
      {
        "uri": "http://rknown.com/data/RKnownObject/jK7rQ/Preserve%20the%20history%20of%20the%20town",
        "label": "Preserve the history of the town",
        "strategicCategory": "mission",
        "status": "active",
        "description": "The archive exists to preserve the history of the town…",
        "validFrom": null,
        "validTo": null,
        "provenance": {"source": "inferred", "confidence": 0.4}
      }
    ]
  }
}
```
