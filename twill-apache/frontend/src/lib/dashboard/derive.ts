/**
 * Grouping/ordering derivation for the knowledge-base dashboard (feature 005, US1 + US2): turns a
 * described, provenance-tagged `DashboardItem[]` plus a plain grouping/ordering/dateRange
 * configuration into the kanban columns, table rows, or flat "unknown view kind" list a view
 * renders (data-model.md §3.3/§3.4/§5; research.md D-004 kanban-without-columnGrouping implicit
 * byItemType, D-005 column building per grouping mode — including US2's byRelatedItemType direct-
 * path adjacency, D-006 client-side datatype-aware ordering + counts = list length, D-011 table
 * rows URI-deduplicated, D-016 inherent createdAt/lastModified ordering branch + the mode-agnostic
 * `minGroupSize` catch-all merge); contracts/dashboard-page.md "Kanban" / "Table" / "Unknown" /
 * "Ordering" sections.
 *
 * LEAF MODULE — zero `$lib`/`$app` imports (tasks.md "Leaf-module rule"): only a relative
 * `./types` import, so this module stays importable from the standalone
 * `tests/live/vitest.config.ts` (no SvelteKit runtime, no `$lib`/`$app` resolution), mirroring
 * `./parse` / `./query`. **Plain structural specs, zero `$lib/config` types**: the caller
 * (`query.ts` / `context.svelte.ts`, later phases) maps `ResolvedView` / `ResolvedGroupingOption`
 * / `resolveText(...)` output into {@link GroupingSpec} / {@link OrderingSpec} /
 * {@link DateRangeSpec} BEFORE calling into this leaf — every `title` / `color` / `icon` here is
 * already-resolved, plain text; this module resolves no `LocalizedText`, i18n key, or config
 * accessor itself. The active locale is always a plain trailing parameter, never read from
 * Paraglide (mirrors `parseDescribed(resource, activeLocale)` / `resolveText(text, activeLocale,
 * defaultLocale)`).
 *
 * US2 additions (T028/T032, this task): {@link GroupingMode} gains `'byRelatedItemType'` and
 * {@link GroupingSpec} gains `edges` (the direct-path adjacency) + `other` (the `'__other__'`
 * catch-all presentation); {@link deriveColumns} gains the `byRelatedItemType` column-building
 * branch ({@link deriveByRelatedItemTypeColumns}) and, mode-agnostically, the `minGroupSize`
 * below-threshold merge ({@link applyMinGroupSizeMerge}); the new, independent
 * {@link filterByDateRange} export applies the dateRange filter's residue predicate upstream of
 * grouping (data-model.md §5 rule 2, BEFORE rule 3 "Grouping" — no test/caller here composes it
 * with `deriveColumns`).
 */

import type { ColumnDef, DashboardItem } from './types';

// ---------------------------------------------------------------------------------------
// Plain structural input types (data-model.md §5, research.md D-004/D-005/D-016) — see module
// docblock "Plain structural specs, zero $lib/config types".
// ---------------------------------------------------------------------------------------

/**
 * Which matching mechanism a grouping's columns use (data-model.md §5.3, research.md D-005):
 * `byItemType`/`byNodeProperty` match via a per-item field lookup (`itemTypeIds` /
 * `values.get(propertyId)`); `byRelatedItemType` (US2/T032) matches via direct-path adjacency
 * instead — see {@link GroupingSpec.edges} and {@link deriveByRelatedItemTypeColumns}.
 */
export type GroupingMode =
  'byItemType' | 'byNodeProperty' | 'byRelatedItemType';

/**
 * One structural (declared) grouping column, already resolved to plain display values by the
 * caller (`itemTypePresentation` / `valueDisplay` / `resolveText` — never a `LocalizedText` or
 * i18n key reaching this leaf).
 */
export interface GroupingColumnSpec {
  /** Membership key: an item-type id (`byItemType`) or a declared property value id (`byNodeProperty`). */
  key: string;
  title: string;
  /** `null` when the underlying type/value declares no color (neutral header). */
  color: string | null;
  /** Icon token for the registry, or `null` for a plain dot. */
  icon: string | null;
}

/**
 * A fully-resolved grouping configuration for one column-derivation call (data-model.md §5.3,
 * research.md D-004/D-005/D-016). The caller maps a `ResolvedGroupingOption` (feature 004) — or,
 * per D-004, an implicit byItemType fallback via {@link resolveGroupingSpec} — into this shape.
 */
export interface GroupingSpec {
  mode: GroupingMode;
  /** The `DashboardItem.values` lookup key for `byNodeProperty` grouping — required iff `mode === 'byNodeProperty'`. */
  propertyId?: string;
  /**
   * Declared/structural columns, in the CALLER's order — never re-sorted by this leaf, EXCEPT
   * `byRelatedItemType` (research.md D-005), which re-sorts by `title` itself (see
   * {@link deriveByRelatedItemTypeColumns}) since the columns are data (the related items) with
   * no config order to preserve. For `byRelatedItemType`, one entry per FETCHED related item:
   * `key` = the related item's URI, `title` = its already-resolved display label, `color`/`icon`
   * = the related TYPE's presentation (shared verbatim by every related-item column).
   */
  columns: readonly GroupingColumnSpec[];
  /** The "no value" (`byNodeProperty`) / "no related item" (`byRelatedItemType`) bucket presentation; unused by `byItemType`, which never produces a fallback bucket. */
  fallback?: {
    title: string;
    color: string | null;
    icon: string | null;
  } | null;
  /** The `minGroupSize` below-threshold catch-all merge's threshold (research.md D-016, data-model.md §5 rule 4) — mode-agnostic, applied by {@link applyMinGroupSizeMerge}; 0/absent is a no-op ("always render, including empty structural columns"). */
  minGroupSize?: number;
  /**
   * The direct-path adjacency for `byRelatedItemType` grouping (`twill-test/contracts/openapi.yaml`
   * `DirectPath`, data-model.md §1.3) — required iff `mode === 'byRelatedItemType'`; unused by the
   * other two modes. Assignment is direction-agnostic: a view item joins a related-item column
   * when `edges` contains `{source: item.uri, target: column.key}` OR `{source: column.key,
   * target: item.uri}` (research.md D-005) — see {@link deriveByRelatedItemTypeColumns}.
   */
  edges?: readonly { source: string; target: string }[];
  /**
   * The `'__other__'` `minGroupSize` catch-all bucket's presentation (research.md D-016) —
   * applies under ANY `mode`, since the merge step itself is mode-agnostic (data-model.md §5 rule
   * 4). Unused (and the merge itself a no-op) when `minGroupSize` is absent or `0`.
   */
  other?: {
    title: string;
    color: string | null;
    icon: string | null;
  } | null;
}

/**
 * The value-datatype vocabulary shared by {@link OrderingSpec} and {@link DateRangeSpec}
 * (data-model.md `Datatype` union, research.md D-006) — dispatches
 * {@link parseValueByDatatype}'s per-datatype parse rule, reused verbatim by ordering, dateRange
 * bounds, and the dateRange-filtered item's own value alike.
 */
type ValueDatatype = 'number' | 'timestamp' | 'string' | 'enum' | 'boolean';

/**
 * The ordering configuration composed by every derivation export below (data-model.md §5.5,
 * research.md D-006/D-016).
 */
export interface OrderingSpec {
  /** A declared property id, or the inherent id `'createdAt'` / `'lastModified'` (D-016). */
  propertyId: string;
  /** IGNORED when `propertyId` is an inherent id (D-016) — read, but never consulted, in that branch. */
  datatype: ValueDatatype;
  direction: 'asc' | 'desc';
  /** Required iff `datatype === 'enum'` — the declared values' sort order, index 0 first. */
  declaredOrder?: readonly string[];
}

/**
 * The dateRange filter's residue configuration (data-model.md §5 rule 2, research.md
 * D-003/D-006, spec FR-019 spirit) — consumed by {@link filterByDateRange}, independent of
 * grouping/ordering. `propertyId` is always a DECLARED property id: dateRange never binds to an
 * inherent id (`createdAt`/`lastModified` stay declared-only — D-016 "Inherent ids never apply to
 * filters"). `from`/`to` are given in the SAME raw format as the property's own values, parsed by
 * the IDENTICAL per-datatype rule {@link orderItems} already uses for ordering (via
 * {@link parseValueByDatatype}) — for `timestamp`, numeric-ms text, not calendar/`Date.parse`
 * text; a UI-format conversion, if any, is a caller concern upstream of this leaf.
 */
export interface DateRangeSpec {
  propertyId: string;
  datatype: ValueDatatype;
  /** Required iff `datatype === 'enum'` — mirrors {@link OrderingSpec.declaredOrder}. */
  declaredOrder?: readonly string[];
  /** Inclusive lower bound, or `null` for unbounded below. */
  from: string | null;
  /** Inclusive upper bound, or `null` for unbounded above. */
  to: string | null;
}

// ---------------------------------------------------------------------------------------
// FALLBACK_COLUMN_KEY / OTHER_COLUMN_KEY — the two reserved bucket keys (data-model.md §3.3,
// research.md D-016)
// ---------------------------------------------------------------------------------------

/**
 * The reserved {@link ColumnDef.key} for the "no value" (`byNodeProperty`) / "no related item"
 * (`byRelatedItemType`) bucket (data-model.md §3.3). Distinct from {@link OTHER_COLUMN_KEY}, the
 * `minGroupSize` catch-all key (research.md D-016) — the two stay separate columns even when both
 * are non-empty.
 */
export const FALLBACK_COLUMN_KEY = '__fallback__';

/**
 * The reserved {@link ColumnDef.key} for the `minGroupSize` below-threshold catch-all bucket
 * (data-model.md §3.3, research.md D-016) — see {@link applyMinGroupSizeMerge}. Distinct from
 * {@link FALLBACK_COLUMN_KEY}.
 */
export const OTHER_COLUMN_KEY = '__other__';

// ---------------------------------------------------------------------------------------
// orderItems — the shared datatype-aware ordering comparator (data-model.md §5.5, research.md
// D-006/D-016), composed by resolveGroupingSpec's caller-facing siblings below.
// ---------------------------------------------------------------------------------------

/**
 * One item's resolved comparison key for a given {@link OrderingSpec}: either absent (always
 * sorts last) or a comparable `number`/`string`. `string`-valued keys compare via
 * `localeCompare`; every other datatype reduces to a `number` (see {@link resolveSortKey}).
 */
type SortKey = { present: false } | { present: true; value: number | string };

const MISSING_SORT_KEY: SortKey = { present: false };

/**
 * Parses one raw string value per `datatype` into a {@link SortKey} — the per-datatype parse rule
 * shared by every reader of a raw `values` entry in this module (research.md D-006):
 * `number`/`timestamp` -> `Number(raw)`, only when finite; `string` -> `raw` verbatim; `enum` ->
 * its index within `declaredOrder`, only when present there; `boolean` -> `1` for `'true'`, `0`
 * for `'false'` (case-insensitive — the backend stores `"True"`/`"False"`). `raw === undefined` (the property is absent from `values`), or a present value
 * that fails its datatype's parse, both resolve to {@link MISSING_SORT_KEY}. Composed by
 * {@link resolveSortKey} (ordering — after its inherent-id branch, D-016) and
 * {@link filterByDateRange} (the dateRange bounds AND the item's own value, D-003).
 */
function parseValueByDatatype(
  raw: string | undefined,
  datatype: ValueDatatype,
  declaredOrder: readonly string[] | undefined
): SortKey {
  if (raw === undefined) {
    return MISSING_SORT_KEY;
  }

  switch (datatype) {
    case 'number':
    case 'timestamp': {
      const parsed = Number(raw);
      return Number.isFinite(parsed)
        ? { present: true, value: parsed }
        : MISSING_SORT_KEY;
    }
    case 'string':
      return { present: true, value: raw };
    case 'enum': {
      const index = (declaredOrder ?? []).indexOf(raw);
      return index === -1 ? MISSING_SORT_KEY : { present: true, value: index };
    }
    case 'boolean': {
      // Case-insensitive: the backend stores booleans capitalized ("True"/"False").
      const folded = raw.toLowerCase();
      if (folded === 'true') {
        return { present: true, value: 1 };
      }
      if (folded === 'false') {
        return { present: true, value: 0 };
      }
      return MISSING_SORT_KEY;
    }
    default:
      return MISSING_SORT_KEY;
  }
}

/**
 * Resolves one item's {@link SortKey} for `ordering` (research.md D-006/D-016). The inherent-id
 * branch runs FIRST: when `ordering.propertyId` is `'createdAt'`/`'lastModified'`, the matching
 * field is read directly off `item`, bypassing `values` entirely and ignoring `ordering.datatype`
 * — the item's `values` map is never consulted even if it happens to carry a same-named entry.
 * Otherwise delegates to {@link parseValueByDatatype} against
 * `item.values.get(ordering.propertyId)` — see {@link compareByOrdering} for how a missing key
 * (property absent, or present-but-unparseable) sorts.
 */
function resolveSortKey(item: DashboardItem, ordering: OrderingSpec): SortKey {
  if (
    ordering.propertyId === 'createdAt' ||
    ordering.propertyId === 'lastModified'
  ) {
    const inherent = item[ordering.propertyId];
    return inherent === null
      ? MISSING_SORT_KEY
      : { present: true, value: inherent };
  }

  return parseValueByDatatype(
    item.values.get(ordering.propertyId),
    ordering.datatype,
    ordering.declaredOrder
  );
}

/**
 * Compares two RESOLVED, present values (research.md D-006): `string` values compare via
 * `localeCompare(activeLocale)`; every other datatype has already reduced to a `number` (see
 * {@link parseValueByDatatype}) and compares by subtraction. Always in ascending sense — direction
 * and the missing-last rule are the CALLER's concern ({@link compareByOrdering} for ordering,
 * {@link filterByDateRange} for range-bound comparison).
 */
function compareResolvedValues(
  a: number | string,
  b: number | string,
  activeLocale: string
): number {
  return typeof a === 'string' && typeof b === 'string'
    ? a.localeCompare(b, activeLocale)
    : (a as number) - (b as number);
}

/**
 * Compares two items per `ordering` (research.md D-006): a missing {@link SortKey} (see
 * {@link resolveSortKey}) ALWAYS sorts last, regardless of `direction`. When both keys are
 * present, `direction` flips ONLY this present-vs-present comparison ({@link
 * compareResolvedValues}) — never the missing-last rule above. Returns `0` for a genuine tie
 * (equal values, or both missing); {@link orderItems} breaks that tie by ascending `uri`, itself
 * independent of `direction`.
 */
function compareByOrdering(
  a: DashboardItem,
  b: DashboardItem,
  ordering: OrderingSpec,
  activeLocale: string
): number {
  const aKey = resolveSortKey(a, ordering);
  const bKey = resolveSortKey(b, ordering);

  if (!aKey.present && !bKey.present) {
    return 0;
  }
  if (!aKey.present) {
    return 1;
  }
  if (!bKey.present) {
    return -1;
  }

  const comparison = compareResolvedValues(
    aKey.value,
    bKey.value,
    activeLocale
  );

  return ordering.direction === 'asc' ? comparison : -comparison;
}

/**
 * The shared datatype-aware ordering comparator (data-model.md §5.5, research.md D-006/D-016),
 * composed by {@link deriveColumns}, {@link deriveTableRows}, and {@link deriveUnknownItems}, and
 * independently testable. Sorts `items` per `ordering` — see {@link resolveSortKey} for the
 * inherent-id-first / datatype-dispatched key resolution and {@link compareByOrdering} for the
 * missing-last / direction / tie-break rules. Returns a NEW array; `items` is never mutated.
 */
export function orderItems(
  items: readonly DashboardItem[],
  ordering: OrderingSpec,
  activeLocale: string
): DashboardItem[] {
  return [...items].sort((a, b) => {
    const primary = compareByOrdering(a, b, ordering, activeLocale);
    if (primary !== 0) {
      return primary;
    }
    return a.uri < b.uri ? -1 : a.uri > b.uri ? 1 : 0;
  });
}

// ---------------------------------------------------------------------------------------
// resolveGroupingSpec — D-004 implicit-byItemType degradation
// ---------------------------------------------------------------------------------------

/**
 * D-004's defensive degradation: a kanban view configured with no `columnGrouping` derives as
 * implicit byItemType grouping, one column per `view.itemTypes` entry, in config order, with no
 * runtime switching. Returns `activeGrouping` unchanged when the caller has one (the view's
 * active/default/user-selected grouping option, already mapped to a {@link GroupingSpec}); else
 * builds `{ mode: 'byItemType', columns: implicitItemTypeColumns }` from the caller-supplied
 * implicit columns.
 */
export function resolveGroupingSpec(
  activeGrouping: GroupingSpec | null,
  implicitItemTypeColumns: readonly GroupingColumnSpec[]
): GroupingSpec {
  if (activeGrouping !== null) {
    return activeGrouping;
  }
  return { mode: 'byItemType', columns: implicitItemTypeColumns };
}

// ---------------------------------------------------------------------------------------
// deriveColumns — D-005 column building (byItemType, byNodeProperty, byRelatedItemType) + the
// D-016 mode-agnostic minGroupSize catch-all merge
// ---------------------------------------------------------------------------------------

/**
 * Defensively URI-dedupes `items` (data-model.md §3.3 "URI-deduped within a column" / §3.4
 * "rows... URI-deduplicated"): on a duplicate `uri`, the LATER array entry wins (mirrors
 * `parse.ts` `foldStatuses`'s documented natural `Map.set` overwrite convention). The upstream
 * query-assembly layer is expected to already guarantee one `DashboardItem` per URI — this leaf
 * does not trust that invariant.
 */
function dedupeByUri(items: readonly DashboardItem[]): DashboardItem[] {
  const byUri = new Map<string, DashboardItem>();
  for (const item of items) {
    byUri.set(item.uri, item);
  }
  return [...byUri.values()];
}

/** Builds one {@link ColumnDef}: URI-dedupes `matched` (see {@link dedupeByUri}), then orders it per `ordering`. */
function buildColumn(
  spec: {
    readonly key: string;
    readonly title: string;
    readonly color: string | null;
    readonly icon: string | null;
  },
  matched: readonly DashboardItem[],
  ordering: OrderingSpec,
  activeLocale: string,
  fallback: boolean
): ColumnDef {
  return {
    key: spec.key,
    title: spec.title,
    color: spec.color,
    icon: spec.icon,
    items: orderItems(dedupeByUri(matched), ordering, activeLocale),
    fallback
  };
}

/**
 * `byItemType` column building (research.md D-005): one column per `grouping.columns` entry, in
 * the caller-supplied order, always rendered (including empty, at `minGroupSize` 0/absent). An
 * item joins the column of EVERY item type it matches (`item.itemTypeIds.includes(column.key)`)
 * — a multi-type item appears in each such column, it IS each type — and this mode never produces
 * a fallback bucket: every item, by construction, matches at least one of the view's own item
 * types.
 */
function deriveByItemTypeColumns(
  items: readonly DashboardItem[],
  grouping: GroupingSpec,
  ordering: OrderingSpec,
  activeLocale: string
): ColumnDef[] {
  return grouping.columns.map((columnSpec) =>
    buildColumn(
      columnSpec,
      items.filter((item) => item.itemTypeIds.includes(columnSpec.key)),
      ordering,
      activeLocale,
      false
    )
  );
}

/**
 * `byNodeProperty` column building (research.md D-005): one column per declared value of
 * `grouping.propertyId`, in the caller-supplied order, always rendered (including empty, at
 * `minGroupSize` 0/absent). Single membership: an item joins the ONE column whose key equals
 * `item.values.get(grouping.propertyId)`. Items whose value for the property is absent, or does
 * not match any declared column key, join a trailing `'__fallback__'` column
 * (`grouping.fallback` presentation, carried through unmodified) — appended AFTER every declared
 * column, regardless of declaration position, and rendered ONLY when non-empty.
 */
function deriveByNodePropertyColumns(
  items: readonly DashboardItem[],
  grouping: GroupingSpec,
  ordering: OrderingSpec,
  activeLocale: string
): ColumnDef[] {
  const propertyId = grouping.propertyId ?? '';
  const declaredKeys = new Set(
    grouping.columns.map((columnSpec) => columnSpec.key)
  );

  const columns = grouping.columns.map((columnSpec) =>
    buildColumn(
      columnSpec,
      items.filter((item) => item.values.get(propertyId) === columnSpec.key),
      ordering,
      activeLocale,
      false
    )
  );

  const fallbackItems = items.filter((item) => {
    const value = item.values.get(propertyId);
    return value === undefined || !declaredKeys.has(value);
  });

  if (fallbackItems.length > 0) {
    const fallback = grouping.fallback ?? {
      title: '',
      color: null,
      icon: null
    };
    columns.push(
      buildColumn(
        {
          key: FALLBACK_COLUMN_KEY,
          title: fallback.title,
          color: fallback.color,
          icon: fallback.icon
        },
        fallbackItems,
        ordering,
        activeLocale,
        true
      )
    );
  }

  return columns;
}

/**
 * Direction-agnostic membership test for `byRelatedItemType` grouping (research.md D-005): `true`
 * when `edges` contains an entry connecting `itemUri` and `columnKey` in EITHER direction
 * (`{source: itemUri, target: columnKey}` OR `{source: columnKey, target: itemUri}`) — mirrors the
 * backend's own direct-path assignment being direction-agnostic (data-model.md §1.3 `DirectPath`).
 */
function hasDirectEdge(
  itemUri: string,
  columnKey: string,
  edges: readonly { source: string; target: string }[]
): boolean {
  return edges.some(
    (edge) =>
      (edge.source === itemUri && edge.target === columnKey) ||
      (edge.source === columnKey && edge.target === itemUri)
  );
}

/**
 * `byRelatedItemType` column building (research.md D-005, data-model.md §5 rule 3): one column
 * per `grouping.columns` entry (one per FETCHED related item, by the caller's construction) —
 * but, unlike the other two modes, RE-SORTED by `title` via `localeCompare(activeLocale)` before
 * building: the columns are data (the related items), so label order is the only non-arbitrary
 * choice, there being no config order to preserve. A view item joins the column of EVERY related
 * item it shares a direct edge with, in either direction ({@link hasDirectEdge}) — multi-
 * membership, mirroring {@link deriveByItemTypeColumns}. A view item with NO edge to ANY column in
 * (the re-sorted) `grouping.columns` joins the trailing `'__fallback__'` bucket — the SAME
 * reserved bucket {@link deriveByNodePropertyColumns} uses for "no value", repurposed here as "no
 * related item" (`grouping.fallback` presentation, unchanged plumbing) — appended after every
 * related-item column, rendered only when non-empty.
 */
function deriveByRelatedItemTypeColumns(
  items: readonly DashboardItem[],
  grouping: GroupingSpec,
  ordering: OrderingSpec,
  activeLocale: string
): ColumnDef[] {
  const edges = grouping.edges ?? [];
  const sortedColumnSpecs = [...grouping.columns].sort((a, b) =>
    a.title.localeCompare(b.title, activeLocale)
  );

  const columns = sortedColumnSpecs.map((columnSpec) =>
    buildColumn(
      columnSpec,
      items.filter((item) => hasDirectEdge(item.uri, columnSpec.key, edges)),
      ordering,
      activeLocale,
      false
    )
  );

  const fallbackItems = items.filter(
    (item) =>
      !sortedColumnSpecs.some((columnSpec) =>
        hasDirectEdge(item.uri, columnSpec.key, edges)
      )
  );

  if (fallbackItems.length > 0) {
    const fallback = grouping.fallback ?? {
      title: '',
      color: null,
      icon: null
    };
    columns.push(
      buildColumn(
        {
          key: FALLBACK_COLUMN_KEY,
          title: fallback.title,
          color: fallback.color,
          icon: fallback.icon
        },
        fallbackItems,
        ordering,
        activeLocale,
        true
      )
    );
  }

  return columns;
}

/**
 * The mode-agnostic `minGroupSize` below-threshold catch-all merge (research.md D-016,
 * data-model.md §5 rule 4, spec FR-006a) — the final step of {@link deriveColumns}, applied
 * whenever `grouping.minGroupSize` is a number `>= 1` (0/absent is a no-op: `columns` is returned
 * as-is, preserving "always render, including empty" at threshold 0). Runs over the already-built
 * regular `ColumnDef[]` from ANY mode, EXCLUDING `'__fallback__'` (never a merge candidate — it is
 * not a configured group and is exempt from the threshold, kept in place unchanged): every regular
 * column whose `items.length` is STRICTLY below the threshold (an exact match does NOT merge) is
 * removed and its items pooled; a 0-count column is also removed and contributes nothing. The pool
 * is URI-deduped and RE-ORDERED per `ordering` (via {@link buildColumn}'s own
 * {@link dedupeByUri}/{@link orderItems} — concatenating several already-ordered sources does not
 * itself yield a globally sorted array) and appended as one {@link OTHER_COLUMN_KEY} column
 * (`grouping.other` presentation, defensively defaulted like `grouping.fallback`; `fallback:
 * true`) — but ONLY when >= 1 group actually fell below threshold. Column order: surviving regular
 * columns -> `'__fallback__'` (unchanged, when present) -> `'__other__'` (when >= 1 group merged).
 * Boundary: if EVERY regular column falls below threshold, the result is ONLY `'__other__'`,
 * holding every displayed item — items are re-columned, never hidden (spec Edge Cases "All groups
 * below the minimum group size").
 */
function applyMinGroupSizeMerge(
  columns: readonly ColumnDef[],
  grouping: GroupingSpec,
  ordering: OrderingSpec,
  activeLocale: string
): ColumnDef[] {
  const threshold = grouping.minGroupSize;
  if (threshold === undefined || threshold < 1) {
    return [...columns];
  }

  const fallbackColumn = columns.find(
    (column) => column.key === FALLBACK_COLUMN_KEY
  );
  const survivors: ColumnDef[] = [];
  const pooled: DashboardItem[] = [];
  let mergedAny = false;

  for (const column of columns) {
    if (column.key === FALLBACK_COLUMN_KEY) {
      continue;
    }
    if (column.items.length < threshold) {
      mergedAny = true;
      pooled.push(...column.items);
    } else {
      survivors.push(column);
    }
  }

  const result = [...survivors];
  if (fallbackColumn) {
    result.push(fallbackColumn);
  }

  if (mergedAny) {
    const other = grouping.other ?? { title: '', color: null, icon: null };
    result.push(
      buildColumn(
        {
          key: OTHER_COLUMN_KEY,
          title: other.title,
          color: other.color,
          icon: other.icon
        },
        pooled,
        ordering,
        activeLocale,
        true
      )
    );
  }

  return result;
}

/**
 * Builds this view's kanban columns from `items` (data-model.md §3.3/§5.3, research.md D-005):
 * `byItemType`, `byNodeProperty`, or `byRelatedItemType` per `grouping.mode` — see
 * {@link deriveByItemTypeColumns} / {@link deriveByNodePropertyColumns} /
 * {@link deriveByRelatedItemTypeColumns} for the per-mode membership and fallback-bucket rules.
 * Every `grouping.columns` entry always renders, including empty (byRelatedItemType re-sorted by
 * label, the other two in the caller-supplied order); each column's items are URI-deduped (later
 * entry wins) and ordered per `ordering` via {@link orderItems}; a column's count is
 * `items.length` — no separate count source (D-006). Finally applies the mode-agnostic
 * `minGroupSize` catch-all merge ({@link applyMinGroupSizeMerge}, research.md D-016).
 */
export function deriveColumns(
  items: readonly DashboardItem[],
  grouping: GroupingSpec,
  ordering: OrderingSpec,
  activeLocale: string
): ColumnDef[] {
  const columns =
    grouping.mode === 'byItemType'
      ? deriveByItemTypeColumns(items, grouping, ordering, activeLocale)
      : grouping.mode === 'byNodeProperty'
        ? deriveByNodePropertyColumns(items, grouping, ordering, activeLocale)
        : deriveByRelatedItemTypeColumns(
            items,
            grouping,
            ordering,
            activeLocale
          );

  return applyMinGroupSizeMerge(columns, grouping, ordering, activeLocale);
}

// ---------------------------------------------------------------------------------------
// deriveTableRows / deriveUnknownItems — the other two ViewData variants (data-model.md §3.4)
// ---------------------------------------------------------------------------------------

/**
 * Builds this view's table rows from `items` (data-model.md §3.4, research.md D-011): the whole
 * list URI-deduped (later entry wins, see {@link dedupeByUri}), then ordered per `ordering` via
 * {@link orderItems}. An item appearing under multiple item types (D-005 kanban multi-membership)
 * still renders exactly one row here.
 */
export function deriveTableRows(
  items: readonly DashboardItem[],
  ordering: OrderingSpec,
  activeLocale: string
): DashboardItem[] {
  return orderItems(dedupeByUri(items), ordering, activeLocale);
}

/**
 * Builds the flat, ordered item list for a `kind: 'unknown'` view (spec FR-017,
 * contracts/dashboard-page.md "Unknown"): every item, ordered per `ordering` via
 * {@link orderItems}, with no grouping/column structure and — unlike {@link deriveTableRows} —
 * no URI-dedupe (this view kind carries no documented per-item-identity guarantee to defend).
 */
export function deriveUnknownItems(
  items: readonly DashboardItem[],
  ordering: OrderingSpec,
  activeLocale: string
): DashboardItem[] {
  return orderItems(items, ordering, activeLocale);
}

// ---------------------------------------------------------------------------------------
// filterByDateRange — the dateRange filter's residue predicate (data-model.md §5 rule 2,
// research.md D-003/D-006, spec FR-019 spirit), independent of grouping/ordering
// ---------------------------------------------------------------------------------------

/**
 * The dateRange filter's residue predicate (data-model.md §5 rule 2 — applied UPSTREAM of
 * grouping/rule 3, research.md D-003/D-006, spec FR-019 spirit): keeps every item whose value for
 * `range.propertyId` parses, per {@link parseValueByDatatype}, within `[range.from, range.to]`
 * (inclusive; a `null` bound is unbounded on that side) — bounds compared via
 * {@link compareResolvedValues}, so `from`/`to` are parsed by the IDENTICAL per-datatype rule
 * {@link orderItems} already uses for ordering, not independent calendar/`Date.parse` logic. An
 * item **missing** `range.propertyId`, or carrying a value that fails to parse per
 * `range.datatype`, always PASSES regardless of the range — a bound never hides a gap item
 * (mirrors {@link orderItems}'s missing-sorts-last defensiveness, extended here to
 * missing-never-hides). Returns a NEW array; `items` is never mutated.
 */
export function filterByDateRange(
  items: readonly DashboardItem[],
  range: DateRangeSpec,
  activeLocale: string
): DashboardItem[] {
  const fromKey =
    range.from === null
      ? MISSING_SORT_KEY
      : parseValueByDatatype(range.from, range.datatype, range.declaredOrder);
  const toKey =
    range.to === null
      ? MISSING_SORT_KEY
      : parseValueByDatatype(range.to, range.datatype, range.declaredOrder);

  return items.filter((item) => {
    const valueKey = parseValueByDatatype(
      item.values.get(range.propertyId),
      range.datatype,
      range.declaredOrder
    );
    if (!valueKey.present) {
      return true;
    }
    if (
      fromKey.present &&
      compareResolvedValues(valueKey.value, fromKey.value, activeLocale) < 0
    ) {
      return false;
    }
    if (
      toKey.present &&
      compareResolvedValues(valueKey.value, toKey.value, activeLocale) > 0
    ) {
      return false;
    }
    return true;
  });
}
