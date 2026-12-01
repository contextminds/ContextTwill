/**
 * Wire and internal type vocabulary for the knowledge-base dashboard (feature 005):
 * `twill-test/contracts/openapi.yaml`-shaped wire types the backend actually returns
 * (data-model.md §1) and the domain-blind internal model the dashboard renders from once
 * wire responses are parsed and merged (data-model.md §3). Configuration shapes
 * (`ResolvedView`, `ResolvedFilter`, `ResolvedGroupingOption`, …) are feature 004's —
 * consumed read-only via `$lib/config` elsewhere in this feature and never redefined here
 * (data-model.md §2, tasks.md "Read-only, consume-don't-redefine 004"). No item-type id,
 * status value, icon token, or color literal appears in this file (Constitution I): every
 * field below is either a raw wire value or a structural container typed generically, keyed
 * by ids that are looked up against `$lib/config` elsewhere.
 *
 * LEAF MODULE — zero `$lib`/`$app` imports (tasks.md "Leaf-module rule"): this file has no
 * imports at all, so every sibling leaf module (`parse.ts`, `query.ts`, `derive.ts`) that
 * imports only from `./types` stays importable from the standalone
 * `tests/live/vitest.config.ts` (no SvelteKit runtime, no `$lib`/`$app` resolution) —
 * mirroring `src/lib/config/types.ts`.
 *
 * Only types live here — no parsing/derivation logic (that is `parse.ts` / `query.ts` /
 * `derive.ts`).
 */

// ---------------------------------------------------------------------------------------
// Wire model — shapes the backend returns, mirrored as closely as this feature's use of
// them requires (data-model.md §1; source of truth `twill-test/contracts/openapi.yaml`). Fields this
// feature never reads are still typed (never `any`) because a real response always carries
// them; where the exact sub-shape is irrelevant to every dashboard use, the field is typed
// loosely (`DescribedResource.notes`) rather than modeling schema this feature never
// consumes.
// ---------------------------------------------------------------------------------------

/**
 * An RDF text literal as the backend serializes it (`twill-test/contracts/openapi.yaml` `TripleText`;
 * data-model.md §1.2). Used for resource labels — an item legitimately carries several,
 * across languages; `lang` is `null` when the backend has no language tag for the literal
 * (contracts/backend-usage.md wire quirk 2).
 */
export interface TripleText {
  value: string;
  lang: string | null;
}

/**
 * One resource tag as the backend returns it (`twill-test/contracts/openapi.yaml` `Tag`; data-model.md
 * §1.2, contracts/backend-usage.md wire quirk 3 "`tags` is a union"). A plain **string** is a
 * simple user-defined tag (never a domain concept); the two object shapes are semantic tags
 * (= item types) and both must be tolerated — callers cannot assume which object shape a
 * given semantic tag uses.
 */
export type Tag =
  string | { name: string; uri: string } | { type: 'semantic'; name: string };

/**
 * One resource status value as the backend returns it — a node-property value in its wire
 * envelope (`twill-test/contracts/openapi.yaml` `Status`; data-model.md §1.2, contracts/backend-usage.md
 * wire quirk 1 "property values are statuses"). `group` is the nodeProperty id; `value` is
 * the raw value (an enum value id, the string `"true"`/`"false"` for boolean-datatype
 * properties — contracts/backend-usage.md wire quirk 5 — or free text for string-datatype
 * properties such as summaries and vague dates); the backend has already reduced repeats to
 * the latest `timestamp` per `group` before this shape reaches the frontend.
 */
export interface Status {
  value: string;
  group: string;
  timestamp: number;
}

/**
 * One `GET /api/resources/fulltext` discovery hit (`twill-test/contracts/openapi.yaml`
 * `FulltextResource`; data-model.md §1.1). Only `resource` is read by this feature —
 * `labels` and `scopes` are ignored (the batched describe response is the single display
 * source, research.md D-001) but still typed, since a real response always carries them.
 */
export interface FulltextResource {
  resource: string;
  labels: TripleText[];
  scopes: string[];
}

/**
 * One entry of `DescribedResource.tags` — the wire's `ScopedTag` aggregation envelope
 * (`twill-test/contracts/openapi.yaml` `ScopedTag`). Not exported: this feature only ever consumes it
 * embedded in {@link DescribedResource}, and `score`/`scopes` are irrelevant to every
 * dashboard use — the tag's semantic-tag shape is a cross-check only, discovery provenance
 * is authoritative (data-model.md §1.2, research.md D-001).
 */
interface DescribedResourceTag {
  tag: Tag;
  score: number;
  scopes: string[];
}

/**
 * One aggregated item description from `GET|POST /api/resources`
 * (`twill-test/contracts/openapi.yaml` `DescribedResource`; data-model.md §1.2). `createdAt` /
 * `lastModified` are integer milliseconds (contracts/backend-usage.md wire quirk 4) and, per
 * the schema, always present — `parse.ts` (T005) still guards against a malformed value
 * defensively when producing `DashboardItem.createdAt` / `.lastModified`
 * (`number | null`, data-model.md §3.1). `notes` is received (required by the schema) but
 * never read by this feature — item detail / 006 territory (data-model.md §1.2) — so it is
 * typed loosely (`unknown[]`, wire shape `ScopedNote[]`) rather than modeling a sub-schema
 * this feature never consumes.
 */
export interface DescribedResource {
  id: string;
  labels: TripleText[];
  notes: unknown[];
  tags: DescribedResourceTag[];
  statuses: Status[];
  createdAt: number;
  lastModified: number;
}

/**
 * One edge from `POST /api/direct-paths` (`twill-test/contracts/openapi.yaml` `DirectPath`;
 * data-model.md §1.3). Only `source`/`target` are read — assignment is direction-agnostic
 * (research.md D-005); `edgeUri`/`edgeLabel` are ignored (no typed-relationship semantics in
 * v1, contracts/backend-usage.md OP-3) but still typed, since a real response always carries
 * them.
 */
export interface DirectPath {
  source: string;
  target: string;
  edgeUri: string;
  edgeLabel: string;
}

// ---------------------------------------------------------------------------------------
// Internal model — the domain-blind, presentation-ready shapes the dashboard renders from,
// once wire responses are parsed (`parse.ts`) and merged/derived (`query.ts` / `derive.ts`)
// (data-model.md §3). Every domain-specific value is a lookup into these shapes by a
// configured property id from `$lib/config`, resolved by callers outside this leaf — this
// file names no domain vocabulary itself (Constitution I).
// ---------------------------------------------------------------------------------------

/**
 * One aggregated knowledge-base item, ready to render (data-model.md §3.1). Assembled by
 * `query.ts` / `context.svelte.ts` from a `parseDescribed` result plus the item-type
 * provenance `parseFulltextHit` supplies across the (possibly several) discovery calls that
 * surfaced it. Every domain-specific value (summary, chip, date, grouping/sort keys) is a
 * **lookup into `values`** by a configured property id from `$lib/config` — the item itself
 * carries no domain vocabulary — except the dedicated inherent-id case (research.md D-016):
 * when a lookup's property id is the platform constant `createdAt`/`lastModified`, the
 * caller reads the matching field on this interface instead of `values`.
 */
export interface DashboardItem {
  /** The item's resource URI (`DescribedResource.id`) — stable identity and dedupe/sort key. */
  readonly uri: string;
  /**
   * Which per-item-type discovery queries returned this item (research.md D-001) — at least
   * one entry. The sole authoritative source of an item's item type(s); the `semanticTags`
   * a `parseDescribed` result carries are a cross-check only and never merged in here
   * (contracts/backend-usage.md wire quirk 3).
   */
  readonly itemTypeIds: readonly string[];
  /** Display name, chosen by the locale-preference chain (research.md D-011). */
  readonly name: string;
  /** `Status[]` folded to `group -> value`, one entry per property the item has a value for. */
  readonly values: ReadonlyMap<string, string>;
  /** `DescribedResource.createdAt`, or `null` when the wire value was missing/unparseable. */
  readonly createdAt: number | null;
  /** `DescribedResource.lastModified`, or `null` when the wire value was missing/unparseable. */
  readonly lastModified: number | null;
}

/**
 * One derived kanban column (data-model.md §3.3, research.md D-005/D-016). `key` identifies
 * the column (an item-type id, a declared value id, a related-item URI, or one of the two
 * reserved bucket keys `'__fallback__'` / `'__other__'`) without being domain vocabulary
 * itself — it is opaque data threaded through from grouping, never branched on by name in
 * presentation code. `items` is the exact array whose length the column's rendered count is
 * (research.md D-006) — there is no separate count source.
 */
export interface ColumnDef {
  readonly key: string;
  readonly title: string;
  /** `null` when the underlying type/value/related-item declares no color (neutral header). */
  readonly color: string | null;
  /** Icon token for the registry, or `null` for a plain dot (byNodeProperty columns). */
  readonly icon: string | null;
  /** Ordered per the view's `orderBy` (research.md D-006). */
  readonly items: readonly DashboardItem[];
  /**
   * `true` for the `'__fallback__'` ("no value" / "no related item") and `'__other__'`
   * (`minGroupSize` catch-all, research.md D-016) buckets — both render only when non-empty,
   * unlike regular structural columns which always render, including at count 0.
   */
  readonly fallback: boolean;
}

/**
 * One view's derivation result — the shape `derive.ts` (later phases) produces per
 * `viewKind` (data-model.md §3.4). Kanban views produce `columns`, table views produce
 * URI-deduplicated `rows` (research.md D-011), and views of an unrecognized kind fall back
 * to a plain `items` list (spec FR-017). `truncated` is common to all three variants:
 * `true` when any request behind this view hit its transport limit (research.md D-012),
 * rendered as a non-blocking notice regardless of which variant is active. The three
 * variants are told apart structurally (which key is present) — there is no discriminant tag.
 */
export type ViewData =
  | { readonly columns: readonly ColumnDef[]; readonly truncated: boolean } // kanban
  | { readonly rows: readonly DashboardItem[]; readonly truncated: boolean } // table
  | { readonly items: readonly DashboardItem[]; readonly truncated: boolean }; // unknown-kind fallback list

/**
 * The stored value of one filter control (data-model.md §3.2, research.md D-008). Which
 * member is in play for a given property id depends on that filter's configured `control`
 * kind (`$lib/config` `ResolvedFilter.control`), looked up by the caller — never by this
 * leaf: `toggle` -> `boolean`; `multiSelect` -> the `ReadonlySet` of CHECKED declared value
 * ids; `select` -> the chosen declared value id, or `null` for "all"; `dateRange` -> the
 * `{ from, to }` bound pair, either side `null` when unbounded (research.md D-003).
 */
export type FilterValue =
  | boolean // toggle: on/off
  | ReadonlySet<string> // multiSelect: the CHECKED declared value ids
  | string // select: the chosen declared value id
  | null // select: "all" (no value chosen)
  | { readonly from: string | null; readonly to: string | null }; // dateRange bounds

/**
 * One view's filter state — property id -> that filter's current {@link FilterValue}
 * (data-model.md §3.2 `filterState[viewId]`). Initialized from each filter's configured
 * `default` (research.md D-008); the page store (`context.svelte.ts`, later phases) keeps
 * one `FilterState` per view for the lifetime of the visit, so switching views and back
 * preserves it (research.md D-015).
 */
export type FilterState = Map<string, FilterValue>;
