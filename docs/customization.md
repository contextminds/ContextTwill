# Customizing ContextTwill: `customization.json`, prompts and skills

ContextTwill turns documents into a knowledge graph and then lets people and an AI assistant
work with that graph. What the graph contains, how it is shown, and what the assistant offers
are not hard-coded for one domain. They come from a
[Customization Bundle](glossary.md#customization-bundle): a
[Customization File](glossary.md#customization-file) (`customization.json`, the workspace
template), a folder of extraction prompts and a folder of assistant skills, all selected by one
id, `model.typeId`.

The repository ships five bundles in [`customizations/`](../customizations/): `board`,
`product-dev`, `personal`, `school` and `clinic-rules-compliance-2`. The same platform code serves
a supervisory board, a product team, a personal planner and a school compliance office, because
everything domain-specific lives in the bundle.

This document explains the format of the Customization File and how each part of a bundle is
used at run time. [Authoring a customization](customization-authoring.md) is the step-by-step
reference for writing and checking a bundle. The extraction pipeline itself is described in
[extraction-pipeline.md](extraction-pipeline.md), and a comparison with other GraphRAG approaches
in [graphrag-comparison.md](graphrag-comparison.md).

- [1. The bundle at a glance](#1-the-bundle-at-a-glance)
- [2. Top-level fields](#2-top-level-fields)
- [3. The domain schema: `model`](#3-the-domain-schema-model)
- [4. How the schema reaches extraction](#4-how-the-schema-reaches-extraction)
- [5. Views](#5-views)
- [6. Item detail: `presentation`](#6-item-detail-presentation)
- [7. Assistant tasks: `aiTasks`](#7-assistant-tasks-aitasks)
- [8. Validation and fallbacks](#8-validation-and-fallbacks)
- [9. Writing a new customization](#9-writing-a-new-customization)
- [10. Known gaps](#10-known-gaps)

## 1. The bundle at a glance

| Part | What reads it | When it is read |
| --- | --- | --- |
| Customization File (`customization.json`) | Frontend, PHP middleware | Copied into the workspace when the workspace is created or a template is applied to it, then read from the workspace's settings |
| Extraction prompts (`prompts/*.txt`, `*-schema.json`) | Python ML service (`twill-ml`) | On every extraction request, per file |
| Assistant skills and persona (`skills/*.md`, `system-prompt.txt`) | PHP assistant (`llm-api`) | On every assistant request |

An installation keeps its bundles in `data/customizations/<typeId>/`. The bundles that come with
ContextTwill are in `customizations/<typeId>/` of the repository, with the same layout. On startup
the services copy missing bundled files into `data/customizations/` and never overwrite what is
there. [Authoring a customization](customization-authoring.md#the-parts) gives the exact paths,
how the files reach the running services, and what applies when a part is missing.

```mermaid
flowchart LR
  T["data/customizations/typeId/"] --> CJ[customization.json]
  T --> P["prompts/"]
  T --> S["skills/"]
  CJ -- "copied when a workspace is created<br/>or a template is applied" --> WS[("workspace settings<br/>GET/PUT /api/workspace/{id}/settings")]
  WS --> FE["Frontend<br/>views, item detail, task chips"]
  WS --> PHP["PHP middleware<br/>graph writer, assistant tools"]
  PHP -- "prompts_folder = prompts/typeId<br/>language, company_name" --> ML["twill-ml<br/>extraction pipeline"]
  P --> ML
  S --> PHP
```

Two consequences of this split matter in practice:

- **The Customization File is a snapshot per workspace, by design.** A workspace owns its
  configuration, so improving a template never changes a running workspace under its users. The
  workspace-creation screen fetches the template (`/scripts/customizations.php?t=<typeId>`),
  overrides `workspaceName` and `companyName`, validates it and stores it with
  `PUT /api/workspace/{id}/settings`. Editing the template file later changes new workspaces
  only. To bring an existing workspace up to date, or to move it to another template, an owner or
  admin opens the workspace settings and applies the template. That replaces the workspace's
  configuration, keeps its `workspaceName`, `companyName`, `interfaceLanguage` and `kbLanguage`,
  and warns that some items may disappear from the views.
- **Prompts and skills are live and shared by every workspace of that `typeId`.** They are looked
  up by `typeId` on each request, so a prompt edit affects all existing workspaces of the type at
  their next extraction.

## 2. Top-level fields

```json
{
  "schemaVersion": "1.0.0",
  "modelVersion": "product-dev-2026-09-30",
  "workspaceName": "contextminds-product-dev",
  "companyName": "Brightfurrow",
  "kbKind": "organizational",
  "interfaceLanguage": { "available": ["en", "cs"], "default": "en" },
  "kbLanguage": { "available": ["English", "Czech"], "default": "English" },
  "model": { },
  "views": [ ],
  "presentation": { },
  "aiTasks": [ ],
  "features": { "documentGraphView": true }
}
```

(Abridged from `product-dev`; `kbKind` and `features` are optional and shown for illustration.)

| Field | Required | Meaning |
| --- | --- | --- |
| `schemaVersion` | yes | Version of the file format (semver). Only major version `1` is supported; another major makes the workspace configuration invalid. |
| `modelVersion` | yes | Free-form revision of the domain content. Informational, never checked. Bump it when you change the model. |
| `workspaceName` | yes | Internal workspace name. Overwritten at workspace creation. |
| `companyName` | yes | Name of the organization or person. Passed to prompts as `{{ company_name }}` and to the assistant's system prompt as `${clientName}`. Overwritten at workspace creation. |
| `kbKind` | no | `organizational` (default) or `personal`. Changes the wording of the assistant's tool descriptions and fallbacks, for example "the company knowledge graph" versus "the personal knowledge graph". An unknown value is read as `organizational` and logged. |
| `interfaceLanguage` | yes | UI locales (two-letter codes). `default` is the locale a plain-string label belongs to. |
| `kbLanguage` | yes | Content languages (English names). `default` is the language extraction writes in. |
| `model` | yes | The domain schema, see [section 3](#3-the-domain-schema-model). |
| `views` | yes, may be empty | Boards and tables, see [section 5](#5-views). |
| `presentation` | yes | Item detail layout and the fallback style, see [section 6](#6-item-detail-presentation). |
| `aiTasks` | yes, may be empty | Assistant task chips and skill routing, see [section 7](#7-assistant-tasks-aitasks). |
| `features` | no | Product switches. Today only `documentGraphView` (absent means on). |
| `migrations` | no | History of renamed ids (`aliases[]` with `kind`, `id`, `previousIds`). Accepted and not used yet. |
| `instanceId` | no | Reserved. Never read at run time. |
| `$schema` | no | Editor hint pointing at the JSON Schema, [`twill-apache/lifecycle/customization.schema.json`](../twill-apache/lifecycle/customization.schema.json). Never read at run time. |

Every user-visible string (`label`, `name`, `displayName.singular`, `prompt`, ...) is a
**localized text**: either a plain string in the default interface locale, or an object keyed by
locale that must contain the default locale, for example `{"en": "Decision", "cs": "Rozhodnutí"}`.
`description` fields of item types and properties are plain English strings meant for authors and
prompts, not for the UI.

## 3. The domain schema: `model`

```json
"model": {
  "typeId": "product-dev",
  "itemTypes": [ ],
  "nodeProperties": [ ],
  "nodeNotes": [ ],
  "relationshipTypes": [ ]
}
```

`typeId` selects the prompt and skill folders and must match `^[A-Za-z0-9_-]+$` and the bundle's
folder name.

### 3.1 Item types

An **item type** is a node type of the domain. In the graph it is stored as the node's semantic
tag.

```json
{
  "id": "feature",
  "kind": "transactional",
  "displayName": {
    "singular": { "en": "Feature", "cs": "Funkce" },
    "plural": { "en": "Features", "cs": "Funkce" }
  },
  "description": "A capability of a product, whether proposed, in development or already released: what it lets users do. ...",
  "color": "#6366f1",
  "icon": "puzzle",
  "properties": ["summary", "status", "priority", "targetVersion", "dueDate", "itemDate", "itemEnteredKB", "refersToTime"]
}
```

| Field | Meaning |
| --- | --- |
| `id` | Stable identifier, never translated. `default` is reserved. |
| `kind` | `structuralKnowledge` (the domain's things and knowledge) or `transactional` (work that opens and closes). Transactional types are the default sections of the assistant's open-items overview; if the file declares none, all types are used. |
| `displayName` | Singular and plural UI names. |
| `description` | What the type means. Used by authors when writing prompts. |
| `color`, `icon` | `#rrggbb` color and a generic icon token. |
| `properties` | Ordered ids of the node properties this type carries. Also the default order in the item detail. |

The bundled `product-dev` template, for example, has 13 structural types (`topic`, `entity`,
`event`, `fact`, `claim`, `goal`, `product`, `service`, `audience`, `useCase`, `pitch`,
`feedback`, `authoredText`) and 8 transactional ones (`question`, `task`, `problem`, `decision`,
`risk`, `project`, `feature`, `bug`).

### 3.2 Node properties

A **node property** is a data property that item types can carry. In the graph each property is
stored as a status group with values, so a property's history is kept per source document.

```json
{
  "id": "status",
  "label": { "en": "Status", "cs": "Stav" },
  "description": "The lifecycle state of the item. Open values are current; closed values are terminal. ...",
  "datatype": "enum",
  "role": "lifecycle",
  "values": [
    { "id": "proposed",  "label": { "en": "Proposed",  "cs": "Navrženo" },  "color": "#3b82f6", "phase": "open",
      "description": "Formally put forward and under discussion, not yet decided ..." },
    { "id": "active",    "label": { "en": "Active",    "cs": "Aktivní" },   "color": "#22c55e", "phase": "open" },
    { "id": "completed", "label": { "en": "Completed", "cs": "Dokončeno" }, "color": "#166534", "phase": "closed" },
    { "id": "deleted",   "label": { "en": "Deleted",   "cs": "Smazáno" },   "color": "#334155", "phase": "closed" }
  ]
}
```

| Field | Meaning |
| --- | --- |
| `id` | Stable identifier. `createdAt` and `lastModified` are reserved (see below). |
| `label`, `description` | UI label; plain-English meaning for authors and prompts. |
| `datatype` | `enum`, `array`, `string`, `number`, `boolean` or `timestamp`. `enum` and `array` require `values`. |
| `role` | Optional special meaning, see below. |
| `appliesToKinds` | Optional. Restricts the property to item types of these kinds, for example `["structuralKnowledge"]`. |
| `values[]` | For `enum`/`array`: `id`, `label`, optional `description` and `color`, and `phase` (`open`/`closed`) when the property has role `lifecycle`. |

**Roles** let platform code find a property without knowing its name:

| Role | Cardinality | Used for |
| --- | --- | --- |
| `lifecycle` | at most one | The item's state. Values must have a `phase`. Open values define "open items" for the assistant's overview and the default "show history" filter. An item with no lifecycle value, or with a value the file does not declare, counts as open. The graph writer stores status changes under this property, with the reason as a note. A value with id `deleted` lets a later document mark an item deleted. |
| `summary` | at most one | Receives the item summary, which the summary step rewrites when new documents mention the item. |
| `importance` | any | Priority-like properties. A boolean one (`needsBoard` in `board`, `needsAttention` in `school`) puts the flagged items first in the assistant's open-items overview. An enum such as `priority` is shown like any other property and orders nothing. |
| `dateTime` | any | Dates. Item dates are derived from `itemDate` and `itemEnteredKB`. |

Some behaviour is still keyed to an **id** rather than a role: the properties `itemDate`,
`itemEnteredKB` and `strategicCategory`, and the lifecycle value `deleted`.
[Conventions the code relies on](customization-authoring.md#conventions-the-code-relies-on) lists
them with their effects.

**Inherent timestamps.** Every node has `createdAt` and `lastModified`, maintained by the backend.
They are never declared in `nodeProperties`, but views and item detail may reference them in
`orderBy`, `cardLayout.datePropertyId` and `propertyOrder`.

### 3.3 Node notes

Node notes are free-text annotations attached to an item, identified by URI. Extraction emits
them as metadata keys equal to the last path segment of the URI.

```json
{ "uri": "http://rknown.com/data/DataProperty/statusChangedReason",
  "visible": true,
  "label": { "en": "Status change context", "cs": "Okolnosti změny stavu" },
  "description": "Explanation why the status (lifecycle state) changed." }
```

The bundled templates declare `initialDescription` (hidden), `statusChangedReason`, `summaryDiff`
(what changed in the real world, written by the summary step) and `summaryUpdate`. `visible:
false` hides a note from users. Each note keeps a link to the document it came from.

### 3.4 Relationship types

```json
{ "id": "productHasFeature", "label": { "en": "has feature" },
  "description": "The product offers or will offer the feature.",
  "sourceType": "product", "targetType": "feature" }
```

`relationshipTypes` is parsed and its `sourceType`/`targetType` are checked against declared item
types, but **nothing else uses it**. Relations in the graph are named by the relation-extraction
prompts in free text (in the content language), guided by a catalog of suggested relations
written into the prompt. Treat this section as documentation of intended relations.

This is a deliberate position rather than a missing feature. LLMs do not comply reliably with a
closed relationship vocabulary, and strict validation (dropping triples that do not fit an
allowed pattern) loses knowledge. ContextTwill
keeps relation names open and relies on typed, described, stateful nodes instead. The direction
being considered is to go further the same way: store the explanation of a relationship as a
`fact` item linked to both its subject and object, so the meaning lives in a node that can be
summarized, dated and searched, not in an edge label. Enforcing `relationshipTypes` is not
planned; it may be used in future experiments.

## 4. How the schema reaches extraction

The extraction service never reads `customization.json`. For each document the PHP worker adds
three options to the request (`DocumentMapper::withBundleOptions`):

| Option | Source |
| --- | --- |
| `prompts_folder` | `prompts/<typeId>` |
| `language` | `kbLanguage.default` |
| `additional_prompt_vars.company_name` | `companyName` |

The pipeline steps are described in [extraction-pipeline.md](extraction-pipeline.md). Each step
loads its prompt by file name: the file in the bundle's `prompts/` folder if it exists, otherwise
the default prompt of the same name in `twill-ml/prompts/`. The fallback is **per file and
silent**.

| Prompt file | Pipeline step | Domain-specific? |
| --- | --- | --- |
| `kg-extraction.txt` | entity extraction | yes: lists the item types and extracted properties |
| `kg-relations-extraction.txt` | relation extraction within the document | yes: relation catalog |
| `kg-relations-extraction-with-context.txt` | relation extraction against existing graph items | yes |
| `status-extraction.txt` | lifecycle and other enum property assessment | yes: lists values and when to use them |
| `summary-extraction.txt` | item summary and change summary | yes |
| `doc-summary-extraction.txt` | document summary | yes |
| `kg-mapping.txt` | entity resolution (is this the same item as an existing one?) | normally left to the default |
| `compress.txt`, `merge-and-compress.txt` | compression of long documents | normally left to the default |

Each prompt may have a companion `<name>-schema.json` that declares template variables and which
existing property values are shown to the model (for example `includeMetadata` in
`status-extraction-schema.json`, so the model sees an item's current status before changing it).

The default prompts in `twill-ml/prompts/` are written for the board domain (meeting minutes,
board documents). A bundle that omits a domain-specific prompt file extracts that step with board
instructions.

### Names that must agree

Because nothing at run time compares the prompts with the Customization File, keeping them in
agreement is the author's job. The ids of item types, of properties and of their enum values must
be spelled the same way in the file and in the prompt that produces them. The same holds for each
note key in the prompt that writes the note, and for each agent-facing task id, which is the name
of its skill file.
[Names that must agree](customization-authoring.md#names-that-must-agree) in the authoring
reference lists every name with the exact form it takes, and `check-customization.py` reports
where a bundle breaks the list (see [Checks](customization-authoring.md#checks)).

What happens when they disagree:

- **An item type or value the prompt emits but the file does not declare** is still stored.
  The UI shows it with `presentation.fallback` styling and cannot offer it in filters.
- **An item type or value the file declares but no prompt mentions** is never produced. Its
  views stay empty.

## 5. Views

`views[]` defines the boards and tables on the workspace dashboard. Every view has:

| Field | Meaning |
| --- | --- |
| `id`, `name`, `description` | Identity and localized title. |
| `type` | `kanbanColumns` or `table`. An unknown type is kept and shown as unsupported, not rejected. |
| `itemTypes` | Which item types the view shows. |
| `orderBy` | `{ "propertyId": ..., "direction": "asc" \| "desc" }`. May use `createdAt`/`lastModified`. |
| `filters[]` | Optional controls: `propertyId`, `control` (`toggle`, `multiSelect`, `select`, `dateRange`), `label`, `default`. |

### Kanban views

```json
{
  "id": "productBoard",
  "name": { "en": "Product board", "cs": "Produktová nástěnka" },
  "type": "kanbanColumns",
  "itemTypes": ["feature", "bug", "task", "project"],
  "orderBy": { "propertyId": "createdAt", "direction": "desc" },
  "columnGrouping": {
    "userControl": true,
    "default": "byItemType",
    "options": [
      { "id": "byItemType", "label": { "en": "By type" }, "mode": "byItemType" },
      { "id": "byProduct", "label": { "en": "By product" }, "mode": "byRelatedItemType",
        "relatedItemTypeId": "product", "minGroupSize": 2 },
      { "id": "byStatus", "label": { "en": "By status" }, "mode": "byNodeProperty",
        "propertyId": "status", "minGroupSize": 1 }
    ]
  },
  "filters": [
    { "propertyId": "status", "control": "multiSelect", "label": { "en": "Show history" },
      "default": ["draft", "proposed", "planned", "active", "blocked", "postponed", "monitoring"] }
  ],
  "cardLayout": { "chipPropertyId": "status", "datePropertyId": "itemDate" }
}
```

`columnGrouping.options[].mode`:

| Mode | Columns are | Extra field |
| --- | --- | --- |
| `byItemType` | one per item type | none |
| `byRelatedItemType` | one per related item of the given type, for example features grouped by the product they belong to | `relatedItemTypeId` |
| `byNodeProperty` | one per value of an enum property | `propertyId` |

`default` names the option applied on open. `userControl: true` lets users switch options and
needs at least two. `minGroupSize` merges groups smaller than the given size into one fallback
column, which keeps a "by product" board readable when most products have one card.

`cardLayout` picks the property shown as the card's chip and the date shown on the card.

A filter on the lifecycle property whose default lists only open values gives the common "show
history" behaviour: closed items are hidden until the user adds closed values.

### Table views

```json
{
  "id": "decisionLog",
  "name": { "en": "Decision log", "cs": "Přehled rozhodnutí" },
  "type": "table",
  "itemTypes": ["decision"],
  "orderBy": { "propertyId": "createdAt", "direction": "desc" },
  "filters": [
    { "propertyId": "status", "control": "multiSelect", "label": { "en": "Show history" },
      "default": ["draft", "proposed", "planned", "active", "blocked", "postponed", "monitoring", "approved"] }
  ],
  "columns": ["status", "priority", "itemDate", "refersToTime"]
}
```

`columns` is the ordered list of property ids shown as table columns.

## 6. Item detail: `presentation`

```json
"presentation": {
  "itemDetail": {
    "default": { "propertyOrder": ["summary", "status", "priority", "itemDate", "itemEnteredKB"] },
    "feature": {
      "propertyOrder": ["summary", "status", "priority", "targetVersion", "dueDate", "itemDate"],
      "primaryStatusPropertyId": "status",
      "defaultRelatedItemTypes": ["product", "bug", "feedback", "project"]
    }
  },
  "fallback": { "color": "#64748b", "icon": "circle" }
}
```

- `itemDetail` is keyed by item type id, plus the reserved key `default`. For each item type the
  sidebar uses the keyed entry, else `default`, else the type's own `properties` order. A keyed
  entry replaces `default`; they are not merged.
- `propertyOrder` lists properties to show. Ids the item type does not carry are skipped, so a
  `default` entry can list the union of all common properties.
- `primaryStatusPropertyId` is the property shown as the item's main status (defaults to the
  lifecycle property).
- `defaultRelatedItemTypes` pre-selects which neighbouring item types are shown in the related
  items panel.
- `fallback` styles item types that the file does not declare (see
  [section 4](#4-how-the-schema-reaches-extraction)).

## 7. Assistant tasks: `aiTasks`

```json
{
  "id": "meetingBrief",
  "label": { "en": "Meeting brief", "cs": "Podklad pro poradu" },
  "prompt": { "en": "Based on the knowledge base and current open items, write a comprehensive brief for the upcoming team meeting ..." },
  "agentDescription": "Use when the user asks for a brief, summary or preparation for an upcoming team meeting. ...",
  "availableTo": ["user"]
}
```

A task has two audiences:

- **`user`**: the task appears as a one-click suggestion in a new chat. Clicking it sends
  `prompt` as the user's message.
- **`agent`**: the task points to the skill file `<id>.md` in the bundle's `skills/` folder, which
  the assistant can activate by name. The skill file is the workflow the agent follows; `prompt` is not used as the
  skill body. The skill's description comes from the file's frontmatter, else from
  `agentDescription`, else from the label and prompt. A task available to agents without its file
  is logged and left out.

`availableTo` absent means both audiences; `[]` parks the task. The bundled `product-dev` and
`personal` templates offer their tasks to users only; `school` and `clinic-rules-compliance-2`
offer theirs to both, with matching skill files. Skill files that no task names are
always available to the agent. `toolsToUse` is a request default in the frontend, not an
allow-list; every tool call is authorized independently.

The assistant's persona is `system-prompt.txt` in the same folder. Its tool definitions are filled
in from the workspace's Customization File at request time: item type ids and display names, open lifecycle values,
strategy categories, the skill catalog and `kbKind` wording.

The system prompt reaches the built-in assistant only. An app connected over MCP gets the same
knowledge-base tools and the same skill catalog, but not the system prompt, so the instructions
it should follow have to be installed in the app separately, as a client skill. See
[Agent tools and the MCP server](mcp-tools.md#instructions-for-the-app-the-client-skill).

## 8. Validation and fallbacks

The readers are deliberately different in how strict they are:

| Reader | On a problem |
| --- | --- |
| **Authoring** (schema and two scripts) | `twill-apache/lifecycle/customization.schema.json` (JSON Schema, draft 2020-12) checks the structure in an editor; the bundled templates reference it through `$schema`. `validate-customization.py` checks a file against the schema and the cross-references the schema cannot express. `check-customization.py` compares a file with the prompts and skills of its bundle. None of them runs at run time. See [Checks](customization-authoring.md#checks). |
| **Template list** (`customizations.php`) | Offers a type only when its folder holds a readable `customization.json`, and serves a template only when it is usable and its `model.typeId` equals the folder name. Otherwise the frontend reports the template as invalid. |
| **Workspace creation** (frontend) | Parses and validates the template; refuses to create the workspace from an invalid one. |
| **Frontend at run time** | Two layers: structure (required fields, datatypes, conditional fields) and cross-references (unique ids, every referenced id declared, at most one `lifecycle` and `summary` property, `phase` on lifecycle values, `appliesToKinds` respected, default locale present, grouping defaults valid). Any finding shows a configuration error screen listing all findings at once. The workspace settings stay available, so an owner or admin can apply a working template. A file that passes the schema and `validate-customization.py` is accepted. Unknown top-level keys and unknown view types are accepted too. |
| **PHP middleware** | Checks only that `model.itemTypes` and `model.nodeProperties` are non-empty and the schema major version is `1`. Otherwise it logs the problem and **falls back to the bundled `board` defaults** (`twill-apache/scripts/default.customization.json`) for that request. |
| **Extraction** | Never sees the file. Missing prompt files fall back per file to the board-flavoured defaults. |

Because the middleware and extraction fall back silently, a broken or mismatched bundle can
show up as board vocabulary in the assistant or in extracted items rather than as an error. Check
the PHP logs for `WorkspaceCustomization:` and `SkillCatalog:` lines when a new type behaves
unexpectedly.

## 9. Writing a new customization

[Authoring a customization](customization-authoring.md) is the reference for this work: where the
files go, which names must agree, the conventions the code relies on, and the two scripts that
check a bundle. The README section
[Workspace templates and customizations](../README.md#workspace-templates-and-customizations)
covers the folders of an installation. In outline:

1. **Copy a bundle.** Copy the folder of a bundled type in `data/customizations/` under a new
   name and set `model.typeId` to that name. `product-dev` is the most complete one.
2. **Edit the Customization File.** Define item types first, then the properties they carry, then
   views and item detail. Keep one property with role `lifecycle` (with `phase` on every value)
   and one with role `summary`; most of the platform's behaviour hangs on those two. Bump
   `modelVersion`.
3. **Rewrite the prompts, the persona and the skills** for the new domain, with the same ids as
   the file (see [Names that must agree](#names-that-must-agree)).
4. **Check and try it.** Run `validate-customization.py` and `check-customization.py`, restart the
   ML and Apache services, create a workspace of the new type and upload two or three
   representative documents. Check that the item types you expect appear, views fill, statuses
   move when a later document changes them, and nothing is shown in the neutral fallback style.

## 10. Known gaps

These are honest limitations of the current implementation, worth knowing before you build on it.

- **`relationshipTypes` is declarative only**, by choice (see
  [section 3.4](#34-relationship-types)). Relationship names in the graph are free text in the
  content language.
- **No run-time check that prompts and file agree.** The JSON Schema and the frontend
  validator cover `customization.json` alone. Comparing it with the prompt and skill files is
  an authoring-time step: `check-customization.py` reports the mismatches (see
  [Authoring a customization](customization-authoring.md#checks)).
- **The schema is not enforced on extracted data.** This is a design choice (record rather than
  reject), but it means a typo in a prompt creates a new, undeclared item type.
- **Default prompts are board-specific.** A bundle that omits a domain-specific prompt file
  inherits board wording for that step.
- **Some behaviour is keyed to ids, not roles** (`strategicCategory`, `itemDate`,
  `itemEnteredKB`, the `deleted` lifecycle value).
- **External apps do not get the system prompt from the connection.** An app connected over MCP
  needs the assistant's instructions installed separately (see
  [section 7](#7-assistant-tasks-aitasks)).
- **Prompt and skill edits apply to every workspace of the type at once**, while the
  Customization File is per workspace (intended, see [section 1](#1-the-bundle-at-a-glance)).
  A prompt change that introduces a new item type or value therefore needs the template applied
  again in each existing workspace.
