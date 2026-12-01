/**
 * Wire and internal type vocabulary for the item-detail sidebar (feature 006):
 * `twill-test/contracts/openapi.yaml`-shaped wire types the backend actually returns (data-model.md §1)
 * and the domain-blind internal model the panel renders from once wire responses are parsed
 * (`parse.ts`) and joined (data-model.md §2), plus the panel's own state-machine unions
 * (data-model.md §4). Configuration shapes (`ResolvedItemType`, `ResolvedConfig`, …) are
 * feature 004's — consumed read-only via `$lib/config` elsewhere in this feature and never
 * redefined here. No item-type id, note-kind id, status value, icon token, or color literal
 * appears in this file (Constitution I): every field below is either a raw wire value or a
 * structural container typed generically, keyed by ids that are looked up against `$lib/config`
 * elsewhere.
 *
 * A SEPARATE leaf from `src/lib/dashboard/types.ts` (feature 005) — despite near-identical wire
 * shapes (`Tag`, `TripleText`/`TripleTextWire`, `Status`/`StatusWire`), this file defines its own
 * copies rather than importing 005's, per this feature's task breakdown ("mirror them; do NOT
 * re-import 005's — this is a separate leaf"). The `Wire` suffix on this feature's names
 * (`TripleTextWire`, `StatusWire`, …) distinguishes them at a glance from 005's unsuffixed
 * originals in code paths where both modules are ever in scope together.
 *
 * LEAF MODULE — zero `$lib`/`$app` imports (tasks.md "Leaf-module rule"): this file has no
 * imports at all, so every sibling leaf module (`parse.ts`, `source.ts`, `format.ts`,
 * `notes.ts`) that imports only from `./types` stays importable from the standalone
 * `tests/live/vitest.config.ts` (no SvelteKit runtime, no `$lib`/`$app` resolution) — mirroring
 * `src/lib/dashboard/types.ts` and `src/lib/config/types.ts`.
 *
 * Only types live here — no parsing/derivation logic (that is `parse.ts` / `source.ts` /
 * `format.ts` / `notes.ts`). Wire interfaces mirror `twill-test/contracts/openapi.yaml` field-for-field
 * except where a documented wire quirk (contracts/backend-usage.md) requires tolerance beyond
 * the schema (e.g. `TripleTextWire.lang` typed optional, not merely nullable — quirk 9/D-017).
 */

// ---------------------------------------------------------------------------------------
// Wire model — shapes the backend returns for this feature's two read operations
// (data-model.md §1; contracts/backend-usage.md OP-1/OP-2; source of truth
// `twill-test/contracts/openapi.yaml`). Deliberately mutable (no `readonly`), mirroring the wire-layer
// types in `src/lib/dashboard/types.ts` / `src/lib/config/types.ts` — these shapes are read once
// at the `parse.ts` boundary and never held onto afterwards.
// ---------------------------------------------------------------------------------------

/**
 * An RDF text literal as the backend serializes it (`twill-test/contracts/openapi.yaml` `TripleText`;
 * data-model.md §1.1). Used for resource labels — an item legitimately carries several, across
 * languages. `lang` is typed OPTIONAL (`?`), not merely nullable: the live backend OMITS the key
 * entirely on every endpoint (contracts/backend-usage.md wire quirk 9, research.md D-017 — an
 * inherited, still-OPEN escalation this feature does not resolve or absorb), diverging from
 * `twill-test/contracts/openapi.yaml`'s `required: [value, lang]`. The name-resolution chain (`parse.ts`)
 * treats an omitted key the same as an explicit `lang: null`.
 */
export interface TripleTextWire {
  value: string;
  lang?: string | null;
}

/**
 * One resource status value as the backend returns it — a node-property value in its wire
 * envelope (`twill-test/contracts/openapi.yaml` `Status`; data-model.md §1.1, contracts/backend-usage.md
 * wire quirk 7 "already reduced to latest value per group"). `group` is the `nodeProperty` id;
 * `value` is ALWAYS a string whatever the configured datatype (wire quirk 2) — booleans arrive as
 * both `"true"`/`"false"` and capitalized `"True"`/`"False"`, so trust neither spelling (D-012).
 * `timestamp` is integer SECONDS (wire quirk 1, research.md D-002); this feature never reads it
 * directly (the backend has already reduced repeats to the latest per group).
 */
export interface StatusWire {
  value: string;
  group: string;
  timestamp: number;
  /**
   * Note metadata carried on the status — a status IS a Note internally, so this is the same
   * `metadata[]` mechanism `NoteWire.value.metadata` uses (`../bm-docs/contracts/node-note-
   * metadata.md`): an array of JSON objects SERIALIZED INTO STRINGS.
   *
   * OPTIONAL and typed `unknown` on purpose. `../bm-docs/contracts/entity-dates.md` §5.1 records
   * that the backend STORES this metadata but does **not emit it yet** — its absence is the
   * normal, current state, not an error, and `/api/resources` today returns statuses as
   * `{value, group, timestamp}` alone. When emission lands (a filed backend ticket), an
   * `itemDate` status will carry `{dateSource, srcDocument, inputSource}` provenance (§5.2), and
   * `parse.ts` already reads it defensively without any change to this shape.
   */
  metadata?: unknown;
}

/**
 * One resource tag as the backend returns it (`twill-test/contracts/openapi.yaml` `Tag`; data-model.md
 * §1.1, contracts/backend-usage.md wire quirk 8 "`tags` is a union"). A plain **string** is a
 * simple user-defined tag (never a domain concept, never an item type); the two object shapes are
 * semantic tags — one of which is how this feature resolves the DISPLAYED item's own
 * `Item.itemTypeId` (decisions-log.md D-IMPL-1: the first object-shaped `tags[].tag` whose `name`
 * is a configured item-type id). Callers must tolerate all three shapes. `uri` on the
 * `{name, uri}` form is typed OPTIONAL here — unlike `twill-test/contracts/openapi.yaml`'s
 * `required: [name, uri]` — because D-IMPL-1's resolution reads only `name`, so this leaf does
 * not need to assume `uri` is always present.
 */
export type Tag =
  string | { name: string; uri?: string } | { type: 'semantic'; name: string };

/**
 * One entry of `DescribedResourceWire.tags` — the wire's `ScopedTag` aggregation envelope
 * (`twill-test/contracts/openapi.yaml` `ScopedTag`; data-model.md §1.1). Exported (unlike 005's private,
 * unread `DescribedResourceTag`) because `Item.itemTypeId` resolution (decisions-log.md D-IMPL-1)
 * reads `tag` directly in `parse.ts`; `score`/`scopes` are carried for completeness but read by
 * no parser in this feature.
 */
export interface ScopedTagWire {
  tag: Tag;
  score: number;
  scopes: string[];
}

/**
 * One `NoteWire.value.metadata[]` entry, once `JSON.parse`d (data-model.md §1.4, research.md
 * D-001, contracts/backend-usage.md wire quirk 4) — the ONLY documented channel from a note to
 * its source document (`ScopedNoteWire.scopes[]` bottoms out at a workspace/folder scope, never a
 * graph id). This interface documents the WELL-FORMED target shape; `parse.ts` must still
 * tolerate a `metadata[]` entry that fails to parse as JSON, or that parses to something without
 * this shape, rather than assume it (an absent/malformed entry is normal, not an error — the
 * `noSource` disabled-link path, FR-011).
 */
export interface NoteMetadataEntry {
  srcDocument: {
    /** The original upload name — the source-link's display label (FR-008). */
    name: string;
    /** ABSOLUTE, and names the responding backend host (wire quirk 5) — never followed
     *  verbatim; validated and rebuilt same-origin by `source.ts`'s `parseSourceUrl()`
     *  (research.md D-008). */
    url: string;
    /** Seconds when known; observed `null` throughout live data (data-model.md §1.4). Not
     *  currently read by this feature — the note's own `timestamp` is the date shown. */
    timestampSec: number | null;
  };
}

/**
 * `NoteWire.value` — the note's content and its provenance/join fields (data-model.md §1.1). Not
 * exported: consumed only embedded in {@link NoteWire}; `Partial<NoteWire['value']>` (the
 * indexed-access form) is how `src/lib/item-detail/parse.test.ts` overrides individual fields
 * per case.
 */
interface NoteValueWire {
  /** The note's KIND, and the join key to `ResolvedConfig.nodeNotes[].uri` (research.md D-003)
   *  — `null` when the note carries no subject at all (defensive, never invented; live plumbing
   *  note kinds such as `S3Key`/`AccessibleUrl` carry a `uri` but `label: null`). */
  subject: { uri: string; label: string | null } | null;
  body: string;
  /** `string | null` per `twill-test/contracts/openapi.yaml` `Note.value.lang` — unlike
   *  {@link TripleTextWire.lang}, this key is not documented as omitted live, so it stays
   *  required-but-nullable rather than optional. */
  lang: string | null;
  /** Integer SECONDS (contracts/backend-usage.md wire quirk 1, research.md D-002) — converted
   *  once, at the `parse.ts` boundary; used to order notes newest-first (FR-008). */
  timestamp: number;
  /**
   * Each entry is a JSON object SERIALIZED INTO A STRING (wire quirk 4, research.md D-001) —
   * `JSON.parse` each one and tolerate an entry that fails to parse or carries no `srcDocument`
   * key, rather than failing the note. See {@link NoteMetadataEntry}. An empty array is normal,
   * not an error — it is the `noSource` disabled-link path (FR-011).
   */
  metadata: string[];
}

/**
 * One node note as the backend returns it (`twill-test/contracts/openapi.yaml` `Note`; data-model.md
 * §1.1). Modeled here for the FIRST TIME in this codebase — feature 005 received `notes` as an
 * untyped `unknown[]` and never read it (research.md D-015).
 */
export interface NoteWire {
  /**
   * `'text'` for the notes this feature renders — but NOT a closed set, and NOT previously
   * modeled truthfully: this field was typed as the literal `'text'` until 2026-07-22, when a
   * read-only staging probe found `type: 'image'` notes whose {@link NoteWire.value} is a bare
   * `{url}` carrying no `subject`/`body`/`timestamp`/`metadata` at all (decisions-log.md). No
   * parser in this feature branches on this field; it is widened to `string` so the type stops
   * asserting an exhaustiveness the wire does not honor — and so nothing reads
   * {@link NoteValueWire}'s fields as guaranteed.
   */
  type: string;
  /**
   * The TEXT-note shape, which a non-`'text'` note does NOT satisfy (see {@link NoteWire.type}) —
   * `parse.ts`'s `parseNote` therefore reads every field here defensively, exactly as it does the
   * seconds timestamps, rather than trusting this declaration (data-model.md §2 "every field is
   * total"; Constitution II).
   */
  value: NoteValueWire;
}

/**
 * One entry of `DescribedResourceWire.notes` — the wire's `ScopedNote` aggregation envelope
 * (`twill-test/contracts/openapi.yaml` `ScopedNote`; data-model.md §1.1). `score` is the merge count; live
 * data is always `1`, so the merged-note case (one note, several sources) is unobserved — do not
 * build speculative multi-source UI for it (Constitution/Principle III).
 */
export interface ScopedNoteWire {
  note: NoteWire;
  score: number;
  scopes: string[];
}

/**
 * One aggregated item description from `POST /api/resources`
 * (`twill-test/contracts/openapi.yaml` `DescribedResource`; data-model.md §1.1, contracts/backend-usage.md
 * OP-1). Every field is required by the schema, and this feature reads all seven — unlike
 * feature 005, which never read `notes`/`tags` (research.md D-015).
 */
export interface DescribedResourceWire {
  /** The resource URI — stable identity, the describe join key, and the drill-down target. */
  id: string;
  labels: TripleTextWire[];
  notes: ScopedNoteWire[];
  /** The union lives at `tags[].tag` (see {@link Tag}), not at `tags` itself — read only to
   *  resolve `Item.itemTypeId` (decisions-log.md D-IMPL-1). */
  tags: ScopedTagWire[];
  /** Already reduced by the backend to the latest value per group (wire quirk 7) — no
   *  client-side recency reduction needed or wanted. */
  statuses: StatusWire[];
  /** Integer SECONDS (wire quirk 1, research.md D-002) — convert once, at the `parse.ts`
   *  boundary (`× 1000`); nothing downstream of that boundary ever sees seconds. */
  createdAt: number;
  /** Integer SECONDS (wire quirk 1, research.md D-002) — see
   *  {@link DescribedResourceWire.createdAt}. */
  lastModified: number;
}

/**
 * `RelatedResourceWire.data` — optional additional context about a related result
 * (`twill-test/contracts/openapi.yaml` `RelatedResourceAdditionalData`; data-model.md §1.2). The schema
 * declares NO required properties, so every field here is optional even when `data` itself is
 * non-null (contracts/backend-usage.md wire quirk 6). The wire also carries a `graph` field
 * (owner/workspace); it is never read by this feature and is intentionally not modeled here.
 */
export interface RelatedResourceData {
  /** Item type id(s) — `stag` == `itemType.id`. Reach it as `data?.stags?.[0]` (two optional
   *  hops); live data includes a result with no `stags` at all, which resolves to the configured
   *  fallback presentation, not an error (research.md D-019). */
  stags?: string[];
  /** `'Direct' | 'TwoHops'` live; DELIBERATELY IGNORED (research.md D-018,
   *  contracts/backend-usage.md OP-2) — `model.relationshipTypes` is inert in v1, so no
   *  configuration could name or translate the distinction. Typed here only so its presence on
   *  the wire is documented; no parser in this feature reads it. */
  relationType?: 'Direct' | 'TwoHops';
}

/**
 * One `POST /api/related-resources` result (`twill-test/contracts/openapi.yaml` `RelatedResource`;
 * data-model.md §1.2, contracts/backend-usage.md OP-2). Carries NO `statuses`, `createdAt`, or
 * `lastModified` — FR-012's chip and date are simply not in it, which is the entire reason this
 * feature issues a second describe batch for related URIs (research.md D-009).
 *
 * **⚠️ NAMING TRAP (contracts/backend-usage.md wire quirk 6).** The two URI fields are inverted
 * from the intuitive reading:
 *
 * - `resource` is the RELATED RESULT's own URI — the describe join key and drill-down target.
 * - `relatedResource` is the array of URIs that were SUBMITTED to produce this result (the
 *   request's own input, echoed back) — NOT the related item's identity.
 *
 * Reading `relatedResource` as "the related one" silently returns the caller's own input as if
 * it were a related item.
 */
export interface RelatedResourceWire {
  /** The RELATED RESULT's URI — see the naming-trap note above. NOT the submitted input. */
  resource: string;
  /** The SUBMITTED URIs that led to this result — see the naming-trap note above. An echo of
   *  the request, never the related item's own identity. */
  relatedResource: string[];
  labels: TripleTextWire[];
  /** Required by the schema but nullable (`oneOf: [RelatedResourceAdditionalData, null]`) —
   *  see {@link RelatedResourceData}. */
  data: RelatedResourceData | null;
  scopes: string[];
}

// ---------------------------------------------------------------------------------------
// Internal model — the domain-blind, presentation-ready shapes the panel renders from, once
// wire responses are parsed (`parse.ts`) and, for related items, joined against a second
// describe batch (`parse.ts`, US3) (data-model.md §2). Every field is TOTAL: a value this
// feature could not resolve is `null` and renders absent — never a placeholder, never an error
// (Constitution II; data-model.md §2 "Every field is total"). No domain vocabulary appears here
// either — `itemTypeId`/`kindUri` are opaque ids resolved against `$lib/config` by callers
// outside this leaf.
// ---------------------------------------------------------------------------------------

/**
 * One aggregated knowledge-base item, ready to render (data-model.md §2). Produced by
 * `parseDescribed()` (`parse.ts`) from a single {@link DescribedResourceWire}.
 */
export interface Item {
  /** `DescribedResourceWire.id` — the item's stable reference, the drill-down key, and the
   *  `Map<uri, Item>` session-cache key (research.md D-014). */
  uri: string;
  /** Display name via the locale-preference chain (research.md D-011-of-005, inherited by this
   *  feature): active-locale `lang` match -> `lang: null` -> first label -> last URI path
   *  segment when `labels` is empty (a truthful identifier, never invented). */
  name: string;
  /**
   * Resolved per decisions-log.md D-IMPL-1, corrected by T055: the first OBJECT-SHAPED
   * `tags[].tag` (see {@link Tag}) whose `name` is one of the workspace's CONFIGURED item-type
   * ids, else the RAW `name` of the first object-shaped tag, preserved VERBATIM — never
   * discarded — so FR-016's "raw value as plain text" fallback half has something to render (the
   * icon/color half degrades via the configured fallback presentation regardless of which branch
   * resolves). `null` is reserved for the case where NO object-shaped tag exists at all;
   * plain-string tags (user tags) are never types and contribute no candidate. Mirrors
   * {@link RelatedItem.itemTypeId} (D-019), which preserves an undeclared `stags[0]` verbatim
   * with no membership check at all — this field additionally prefers a LATER, configured tag
   * over an earlier undeclared one (config-intersection), since the origin item may carry several
   * object-shaped tags where a related result carries at most one. Resolution happens in
   * `parse.ts`, which takes the configured ids as an injected `knownItemTypeIds: readonly
   * string[]` parameter so this leaf itself stays config-blind (Constitution I, mirrors the
   * `activeLocale` injection pattern) — this field only DECLARES the slot that resolution fills.
   */
  itemTypeId: string | null;
  /**
   * The `roles.summary` property's value. Declared here per data-model.md §2's `Item` shape,
   * but data-model.md §3 classifies the rendered "Summary block" as a DERIVED value — "read out
   * of `values` by a config-aware caller, never by this zero-`$lib` leaf"
   * (`src/lib/item-detail/parse.test.ts` module header). `parse.ts`'s `parseDescribed()`
   * accordingly does not populate this field from the wire (it has no configured
   * `roles.summary` id to look up); a config-aware caller should prefer deriving the summary
   * directly from `values` rather than relying on this field being populated. `null` when
   * absent or not yet derived.
   */
  summary: string | null;
  /** `DescribedResourceWire.createdAt`, converted seconds -> ms at the `parse.ts` boundary
   *  (research.md D-002); `null` when the wire value was missing/unparseable. */
  createdAt: number | null;
  /** `DescribedResourceWire.lastModified`, converted the same way; `null` when
   *  missing/unparseable. */
  lastModified: number | null;
  /** `StatusWire[]` folded to `group -> value`, one entry per property the item has a value
   *  for; every value stays a raw wire STRING (wire quirk 2) — the configured datatype is
   *  applied only at render time (`format.ts`, research.md D-011/D-012). */
  values: Map<string, string>;
  /**
   * `group -> ` {@link ValueProvenance}, for the subset of statuses that actually carried
   * parseable provenance metadata (`../bm-docs/contracts/entity-dates.md` §5.2). USUALLY EMPTY:
   * §5.1 records that the backend does not emit status metadata yet, so an empty map is the
   * normal, current state — a consumer reads it with `.get(propertyId)` and renders the extra
   * origin ONLY on a hit, never a placeholder on a miss (FR-015-4a: "the value is then rendered
   * on its own, with no placeholder, no empty row, and no error").
   *
   * A status whose metadata is absent, non-array, non-JSON, or JSON without a `dateSource`
   * simply contributes no entry — a malformed entry never fails the status, the record, or the
   * describe response.
   */
  valueProvenance: Map<string, ValueProvenance>;
  /**
   * UNFILTERED, in wire order (data-model.md §2) — the declared-`visible` presentation
   * allowlist is applied downstream by `notes.ts`'s `visibleNotes()` (research.md D-003), never
   * by this parser. Related items are fetched separately and are not part of `Item`.
   */
  notes: ItemNote[];
}

/**
 * One node note, parsed from a {@link ScopedNoteWire} (data-model.md §2). UNFILTERED as produced
 * by `parse.ts` — the declared-`visible` presentation allowlist is applied downstream by
 * `notes.ts`'s `visibleNotes()` (research.md D-003), never here (this filters a presentation
 * channel, never an item — the Configuration-robustness exception).
 */
export interface ItemNote {
  /** `note.value.subject.uri` — the allowlist join key to `ResolvedConfig.nodeNotes[].uri`
   *  (research.md D-003); `null` when the note carries no subject (defensive, never invented). */
  kindUri: string | null;
  body: string;
  /** `note.value.timestamp`, converted seconds -> ms at the `parse.ts` boundary (research.md
   *  D-002); `null` when the wire value was missing/unparseable. */
  date: number | null;
  /** Parsed from the note's JSON-serialized `metadata[]` entry (wire quirk 4, research.md
   *  D-001) via `source.ts`'s URL guard (research.md D-008); `null` -> the `noSource`
   *  disabled-link path (FR-011), which is NORMAL, not an error. */
  source: SourceDocument | null;
}

/**
 * The note -> source-document link (data-model.md §2, §1.4). `name` is the link label
 * (`srcDocument.name`); `graphId`/`fileName` are parsed out of `srcDocument.url` by
 * `source.ts`'s pattern guard (research.md D-008) — never the absolute wire URL, which names the
 * responding backend host and must never be followed verbatim (wire quirk 5).
 */
export interface SourceDocument {
  name: string;
  graphId: string;
  fileName: string;
}

/**
 * Where a date-valued property's current value came from — the `itemDate` provenance metadata of
 * `../bm-docs/contracts/entity-dates.md` §5.2, parsed off a status's own note metadata
 * ({@link StatusWire.metadata}) and keyed by property id in {@link Item.valueProvenance}.
 *
 * The four `dateSource` values, in the contract's own precedence order (highest first):
 * `userCorrected` > `extractedFromText` > `confirmedDocDate` > `clientPrefill`. Kept as a plain
 * `string` rather than a union: the value arrives from the wire, an UNRECOGNIZED one must not
 * fail the record (contract: "tolerate an entry that ... carries an unknown key"), and no
 * consumer here branches on it — a display that ever does can map the four known values and fall
 * back to showing nothing for anything else.
 *
 * `inputSource` is the `docCreatedDateSource` the client sent at ingest (§6), when it sent one.
 * `srcDocument` is the same shape the existing note metadata carries, resolved through the same
 * `parseSourceUrl` guard; `null` when the entry carried none or its URL failed that guard.
 *
 * ABSENCE IS THE NORMAL STATE (§5.1: the backend stores this metadata but does not emit it yet).
 * Consumers must render the value alone in that case — no placeholder, no empty row, no error.
 */
export interface ValueProvenance {
  /** Required by §5.2 — an entry without it is not provenance and is skipped entirely. */
  dateSource: string;
  /** The `docCreatedDateSource` reported at ingest, when the client sent one. */
  inputSource: string | null;
  /** The source document this value was asserted from, when the entry names a resolvable one. */
  srcDocument: SourceDocument | null;
}

/**
 * One related item, parsed from a {@link RelatedResourceWire} joined against a second describe
 * batch (data-model.md §2; contracts/backend-usage.md OP-2, research.md D-009). Populated by
 * US3's `parse.ts` extension (tasks.md T040) — declared here so the type is available to every
 * consumer ahead of that implementation.
 */
export interface RelatedItem {
  /** `RelatedResourceWire.resource` (the RESULT's URI, NOT `relatedResource` — the naming-trap
   *  inversion, wire quirk 6) — the drill-down target. */
  uri: string;
  name: string;
  /** `data?.stags?.[0]` — two optional hops; often UNDECLARED or absent altogether (e.g. the
   *  source-document item itself), which resolves to the configured fallback presentation, not
   *  an error (research.md D-019). Unlike {@link Item.itemTypeId}, this needs no configured-id
   *  matching — the wire already names the type directly. */
  itemTypeId: string | null;
  /** Truncated `roles.summary` value, display-only, from the describe join (research.md D-010). */
  snippet: string | null;
  /** The `roles.lifecycle` property's value from the describe join (research.md D-010). */
  chipValue: string | null;
  /** The describe join's `lastModified` — doubles as the ordering key made visible (research.md
   *  D-010); the list itself is never re-sorted client-side, the server's `sort=-modified` order
   *  is preserved verbatim (research.md D-009). */
  date: number | null;
}

// ---------------------------------------------------------------------------------------
// Panel state machine (data-model.md §4). Declared here, in the LEAF types module, per this
// feature's task breakdown, rather than inline in `context.svelte.ts` (contrast
// `src/lib/dashboard/context.svelte.ts`'s `DashboardViewState`, defined in that non-leaf store
// file) — `context.svelte.ts` (tasks.md T019/T042) is the only place these are constructed or
// mutated. Tagged by `status` (mirrors the two existing state-machine unions in this codebase:
// `$lib/config`'s `ConfigState` and `$lib/dashboard`'s `DashboardViewState`).
// ---------------------------------------------------------------------------------------

/**
 * The panel's primary fetch-and-navigation state (data-model.md §4):
 *
 * ```text
 * idle -mount(itemUri)-> loading -describe ok-> ready
 *                          |
 *                          +- describe fails / unresolvable / no access -> unavailable (FR-015)
 *                          +- transport error --------------------------> error (+ retry)
 * ```
 *
 * `ready` -> `loading` again on drill-down (`select`, pushing the current item onto the back
 * stack, FR-013) and on origin reset (the mounted `itemUri` prop changing, research.md D-007);
 * `back` returns straight to a cached `ready` with ZERO requests (research.md D-014) — it never
 * revisits `loading`.
 */
export type PanelState =
  | { status: 'idle' }
  | { status: 'loading' }
  | { status: 'ready'; item: Item }
  /** The item is unresolvable (unknown URI) or the user lacks access to it — indistinguishable
   *  on the wire, since both yield an empty describe response (contracts/backend-usage.md wire
   *  quirk 11, row-level scope filtering rather than a 403), so ONE explanatory `reason` covers
   *  both causes (FR-015). Distinct from `error`: this is a terminal, non-retryable outcome, not
   *  a transient failure. `reason` is an internal description, never rendered verbatim — the
   *  user-facing text is always the `item_detail_unavailable_*` Paraglide keys. */
  | { status: 'unavailable'; reason: string }
  /** A transport/describe failure — retryable, unlike `unavailable`. `message` is a truthful,
   *  non-placeholder description of the failure (mirrors `DashboardViewState`'s
   *  identically-named field, research.md D-013-of-005); `retry` re-runs the exact fetch that
   *  failed (contracts/item-detail-panel.md "States": "message + retry"). */
  | { status: 'error'; message: string; retry: () => void };

/**
 * The related-items list's SECONDARY, independent async state (data-model.md §4, §3 "Related
 * order"/"Truncated?"; contracts/item-detail-panel.md "Related items"). Resolves strictly after
 * the item (once {@link PanelState} reaches `ready`) and never blocks it — a failure here
 * degrades only this section; the item itself stays readable (Constitution II: a partial panel
 * must be truthful about which part failed, never fail whole). No `idle` variant: the slot
 * starts at `loading` the moment its item is known.
 *
 * WIDENED by the `related-items-filter-and-lazy-load` change (openspec, design.md D2/D3/D10) —
 * Task 6 — from a single fixed-size fetch to a description of a GROWABLE, FILTERABLE window:
 * `ready` now additionally carries the window's own `limit` (the size that was REQUESTED for it,
 * `related-window.ts`'s `RELATED_PAGE_SIZE`/`nextLimit`), the active type-filter `selection`
 * (`null` = unfiltered, every configured type — design.md D9 "unset resolves to All"), a nested
 * {@link RelatedGrowth} for the independent "load more" sub-state, and a nested
 * {@link RelatedBaseline} for the separate unfiltered window the filter dropdown's per-type
 * counts/options are derived from (design.md D2/D6/D10). See {@link ReadyRelated} for this arm
 * narrowed on its own — a convenience alias `context.svelte.ts`'s `growRelated()` and this
 * feature's own tests use to avoid repeating the `Extract<...>` at every narrowing site.
 */
export type RelatedItemsState =
  | { status: 'loading' }
  /**
   * The server returned zero related items for the CURRENTLY-APPLIED `selection` — an explicit
   * "no related items" state, never conflated with `ready` plus an empty array
   * (contracts/item-detail-panel.md edge case).
   *
   * Carries `selection` (added by the `related-items-filter-and-lazy-load` change, Task 6) so a
   * caller can render two different messages from the SAME status instead of one that quietly
   * covers both: `selection === null` means this item truly has no related items at all; a
   * non-null `selection` means some related items exist but NONE match the applied filter, which
   * additionally needs a clear-filter action the first wording does not (FR-028: "MUST say so
   * distinctly from an item that has no related items at all, and MUST offer to clear the
   * filter").
   */
  | { status: 'empty'; selection: ReadonlySet<string> | null }
  /**
   * The window currently on screen (design.md D3). `items` stays in the server's own
   * `sort=-modified` order (research.md D-009), never re-sorted client-side, regardless of
   * `limit`/`selection`. `truncated: true` when the response length equals the REQUESTED `limit`
   * — a truthful, non-blocking notice alongside the (still fully usable) list (research.md
   * D-020), never a reason to hide or discard items — and, together with `limit <
   * RELATED_MAX_LIMIT`, exactly what `related-window.ts`'s `canGrow` reads to decide whether a
   * further "load more" step is offered (FR-018/FR-021).
   *
   * `selection` is the active type filter (`null` = unfiltered). `growth` ({@link
   * RelatedGrowth}) is the independent "load more" sub-state: growing the window NEVER demotes
   * this whole variant to a sibling status — only `growth` itself moves, so `items`/`limit`/
   * `truncated` stay EXACTLY as they were while a grow step is in flight or has failed
   * (FR-020/FR-022, design.md D3/D11). `baseline` ({@link RelatedBaseline}) is the separate
   * unfiltered window the filter dropdown's per-type counts and option list are derived from
   * (design.md D2/D6/D10) — independent of both `growth` and of whichever `selection` is
   * currently displayed.
   */
  | {
      status: 'ready';
      items: RelatedItem[];
      limit: number;
      truncated: boolean;
      selection: ReadonlySet<string> | null;
      growth: RelatedGrowth;
      baseline: RelatedBaseline;
      /**
       * True while a new type-filter window is being requested. The ready shell remains mounted
       * so only the related-items list presents a loading state.
       */
      refreshing?: boolean;
    }
  /**
   * A transport/related-fetch failure — retryable, an EXACT mirror of {@link PanelState}'s own
   * `error` variant (widened by tasks.md T054, FR-012/Constitution II: "the knowledge base is
   * never a black box"). `message` is a truthful, non-placeholder description of the failure;
   * `retry` re-runs the exact `relatedResources` call that failed, touching only this slot —
   * never the main item ({@link PanelState}) or a fresh describe.
   *
   * **Deliberately never cached** by `context.svelte.ts`'s `#relatedCache`, unlike the `ready`/
   * `empty` outcomes above: caching a failure here would silently blank this section for the rest
   * of the panel session — including across `back()` or re-selecting the same item — with no
   * visible signal and no recovery short of unmounting the whole panel, which is exactly the
   * black-box failure Constitution II forbids. A later resolve for the same uri (`mount()`,
   * `select()`, or `back()`) therefore always MISSES the cache for a previously-failed uri and
   * re-attempts `relatedResources`, which is the intended recovery path.
   *
   * **This same "never cached" rule extends to a FAILED GROWTH step** (`related-items-filter-
   * and-lazy-load`, Task 6, FR-022: "MUST NOT be remembered — a later attempt MUST re-request
   * rather than replay the failure") — but a failed growth does NOT reach this whole-section
   * `error` variant at all. It is reported through the NESTED {@link RelatedGrowth}'s own
   * `error` arm instead, leaving `RelatedItemsState.status` at `ready` with the previously-loaded
   * `items` untouched: after a failed "load more" there are still perfectly good, already-read
   * rows on screen, and discarding them to announce that MORE of them could not be loaded would
   * destroy a working partial result to report a partial failure (design.md D11). This
   * whole-section `error` is reached only when there is NO valid list to fall back on at all —
   * the initial resolution for a uri, or (a later task's `setRelatedTypes`) a filter change,
   * since a new selection has nothing of its own to preserve on failure (design.md D11).
   */
  | { status: 'error'; message: string; retry: () => void };

/**
 * The related-items window's "load more" sub-state, nested inside {@link RelatedItemsState}'s
 * `ready` variant (`related-items-filter-and-lazy-load`, Task 6; design.md D3/D5/D11; FR-018
 * through FR-022, `specs/item-detail-sidebar/spec.md` of that change). Nested rather than a
 * sibling top-level `RelatedItemsState` status because growing the window is an action available
 * FROM `ready`, never a replacement for it (design.md D3 "rendered rows stay put") — the whole
 * section never leaves `ready` while a grow step is in flight or has failed; only this field
 * moves.
 *
 * `idle` is the default, and the state a successful grow step (or a successful `retry`) returns
 * to. `loading` means a grow request is in flight; per FR-020 ("already displayed MUST remain
 * visible... MUST NOT be replaced by a loading placeholder"), {@link RelatedItemsState}'s own
 * `items`/`limit`/`truncated` stay exactly as they were before the request started — nothing
 * about the displayed list changes except this field. `error` means the grow request failed;
 * `message` is the rejection's own truthful text, `retry` re-invokes the SAME grow step.
 * **Deliberately never cached** — see {@link RelatedItemsState}'s own `error` variant above for
 * the full rationale, extended here to growth (FR-022): a failed "load more" must never be
 * remembered, so retrying always re-requests rather than replaying the failure.
 */
export type RelatedGrowth =
  | { status: 'idle' }
  | { status: 'loading' }
  | { status: 'error'; message: string; retry: () => void };

/**
 * The type-filter dropdown's per-type counts/options source, nested inside
 * {@link RelatedItemsState}'s `ready` variant (`related-items-filter-and-lazy-load`, Task 6;
 * design.md D2/D6/D10) — the UNFILTERED related-items window, fetched and cached SEPARATELY from
 * the (possibly filtered) displayed `items`. `related-window.ts`'s `typeCounts`/`typeOptions`/
 * `countsAreExact` all read from a baseline's `items`/`truncated`, never from the displayed list.
 *
 * `idle` means not yet fetched (design.md D2's "lazy when filtered" — also the value used while
 * unfiltered, until a later task's `loadRelatedBaseline` reuses the displayed response as the
 * baseline for free rather than issuing an identical second request). `ready` means fetched;
 * `items`/`truncated` are the unfiltered window used for counts/options and, per design.md D6,
 * count exactness (`related-window.ts`'s `countsAreExact`). `error` means the baseline fetch
 * itself failed — retryable, but (design.md D11) this NEVER replaces or blocks the displayed
 * list: a baseline failure degrades only the dropdown's counts, not the section itself.
 *
 * Declared here (Task 6) as part of the widened `ready` shape; actually POPULATING it (resolving
 * the initial filter selection, issuing the lazy fetch on first dropdown open) is a later task's
 * job — Task 6's own code leaves every `ready` state's `baseline` at `{status:'idle'}`.
 */
export type RelatedBaseline =
  | { status: 'idle' }
  | { status: 'loading' }
  | { status: 'ready'; items: RelatedItem[]; truncated: boolean }
  | { status: 'error'; message: string; retry: () => void };

/**
 * {@link RelatedItemsState}'s `ready` arm narrowed on its own (`related-items-filter-and-lazy-
 * load`, Task 6) — a convenience alias for callers that need it at multiple points within one
 * scope (`context.svelte.ts`'s `growRelated()`; this feature's own tests), mirroring how
 * `context.svelte.test.ts`'s pre-existing `assertError` spells out the equivalent
 * `Extract<PanelState, {status:'error'}>` inline for `PanelState` rather than aliasing it — an
 * alias earns its keep here specifically because `growRelated()` narrows to this same shape
 * repeatedly in one method body.
 */
export type ReadyRelated = Extract<RelatedItemsState, { status: 'ready' }>;

/**
 * {@link RelatedItemsState}'s `empty` arm narrowed on its own (`related-items-filter-and-lazy-
 * load`, Task 7) — mirrors {@link ReadyRelated}'s identical convenience-alias rationale, for
 * callers narrowing to the filtered-empty shape (FR-028: "MUST say so distinctly... and MUST
 * offer to clear the filter") to read `selection` off, e.g. this feature's own tests.
 */
export type EmptyRelated = Extract<RelatedItemsState, { status: 'empty' }>;
