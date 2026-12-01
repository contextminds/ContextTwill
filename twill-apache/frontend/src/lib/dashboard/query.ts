/**
 * Discovery/probe query-param building, and filter-state → status-condition compilation, for the
 * knowledge-base dashboard (feature 005, US1 + US2): turns the pipeline's two
 * `GET /api/resources/fulltext` uses — per-item-type view-item discovery (research.md D-001) and
 * the mount-time KB-emptiness probe (research.md D-007) — into the exact wire query string the
 * backend expects, and compiles a view's current filter state into the `status` conditions
 * discovery folds in ({@link compileStatusConditions}, research.md D-003). Grammar and per-use
 * parameter values: contracts/backend-usage.md OP-1 ("View items (per item type)" /
 * "KB-emptiness probe" rows, and the status-condition grammar `^!?\w+:\w*$`); request-parameter
 * list: data-model.md §1.1; filter-compilation derivation rule: data-model.md §5.1. Fixed
 * transport bound: research.md D-012 (`QUERY_LIMIT = 500`).
 *
 * LEAF MODULE — zero `$lib`/`$app` imports (tasks.md "Leaf-module rule"): the only import is a
 * type-only `./types` import (erased at compile time; `./types` itself has zero imports), so this
 * module stays importable from the standalone `tests/live/vitest.config.ts` (no SvelteKit
 * runtime, no `$lib`/`$app` resolution) — mirroring `./derive`, which imports the same way.
 *
 * **`QUERY_LIMIT` ownership — reconciliation** (flagged by `query.test.ts`'s own docblock;
 * finalized here, see decisions-log.md "T015"): defined in THIS file, not in `api.ts` as
 * tasks.md's T017 text literally says. `discoveryParams` must embed `limit=QUERY_LIMIT` in its
 * own output; this module is a leaf (no `$lib` imports) and cannot import `api.ts` to borrow the
 * constant instead (`api.ts` imports `$lib/auth`, and T017 depends on T015 — importing forward
 * would also be circular). `api.ts` (T017) must import {@link QUERY_LIMIT} from here rather than
 * redefining it, so the transport bound has exactly one source of truth.
 *
 * US2 (T031, research.md D-003): {@link compileStatusConditions} compiles a view's `FilterState`
 * (`./types`) into the already-compiled `readonly string[]` `discoveryParams`'s
 * `statusConditions` parameter expects. The fold-in loop itself was already implemented at T015
 * (US1) against a RESERVED, always-empty-by-construction slot — this task only adds the
 * compiler; `discoveryParams`'s own shape and fold-in behavior are unchanged.
 */

import type { FilterState, FilterValue } from './types';

// ---------------------------------------------------------------------------------------
// Fixed transport bounds (research.md D-012) — technical safety rails, never domain
// configuration: no `limit` value is ever read from customization.json.
// ---------------------------------------------------------------------------------------

/**
 * The `limit` sent on every per-item-type view-item discovery call (contracts/backend-usage.md
 * OP-1 "View items (per item type)" row) — a fixed technical bound (research.md D-012), not a
 * domain/config value. `api.ts` (T017) imports this rather than redefining it, so the transport
 * bound has exactly one source of truth (see module docblock).
 */
export const QUERY_LIMIT = 500;

/**
 * The `limit` sent on the KB-emptiness probe (contracts/backend-usage.md OP-1 "KB-emptiness
 * probe" row; research.md D-007) — deliberately the literal `1`, never {@link QUERY_LIMIT}: the
 * probe only needs to know whether the workspace's knowledge base holds ANY item at all.
 */
const PROBE_LIMIT = 1;

// ---------------------------------------------------------------------------------------
// discoveryParams — per-item-type view-item discovery (research.md D-001). Also the exact shape
// of the unfiltered "related-structure fetch" (research.md D-005, contracts/backend-usage.md
// OP-1) once a later caller passes the related item type as `itemTypeId` and omits
// `statusConditions` — no separate function is needed for that use.
// ---------------------------------------------------------------------------------------

/**
 * Arguments to {@link discoveryParams}. `statusConditions` is a RESERVED slot for US2
 * (research.md D-003): each element is one already-compiled status condition in the
 * `^!?\w+:\w*$` grammar (contracts/backend-usage.md OP-1 "Status-condition grammar" —
 * exclusion `!{propertyId}:{valueId}`, active toggle `{propertyId}:true` + `{propertyId}:True`, active select
 * `{propertyId}:{valueId}`); this leaf only folds already-compiled conditions into the wire
 * params, it never compiles a filter state itself (that is `compileStatusConditions`, T031).
 * Omitted, or an explicit empty array, for US1's unfiltered load.
 */
interface DiscoveryParamsInput {
  /** Target workspace — becomes `scope=workspace:{workspaceId}`, verbatim. */
  workspaceId: string;
  /** The item type this call discovers — becomes the single `stag` parameter, verbatim. */
  itemTypeId: string;
  /** Already-compiled conditions (see above); each becomes one repeated `status` parameter. */
  statusConditions?: readonly string[];
}

/**
 * Builds the query parameters for one per-item-type view-item discovery call —
 * `GET /api/resources/fulltext` (contracts/backend-usage.md OP-1 "View items (per item type)"
 * row; research.md D-001: one call per item type of the view, run in parallel, each hit tagged
 * with the item type of the call that returned it). Always emits `text=''` (empty full-text
 * search — the backend documents this as filter-and-sort-only behavior), `limit` =
 * {@link QUERY_LIMIT}, `scope=workspace:{workspaceId}`, and `stag={itemTypeId}`; appends one
 * repeated `status` parameter per entry of `statusConditions`, in order — omitted or empty
 * yields NO `status` parameter at all (US1's unfiltered load). Never emits
 * `sort`/`tag`/`ntag`/`timestamp` (ordering is client-side, D-006; dateRange residue applies
 * client-side, D-003).
 *
 * Returns a fresh `URLSearchParams` instance on every call — never shared or mutated module
 * state, so independent calls (e.g. one per item type of a view) can never leak into each other.
 */
export function discoveryParams({
  workspaceId,
  itemTypeId,
  statusConditions = []
}: DiscoveryParamsInput): URLSearchParams {
  const params = new URLSearchParams({
    text: '',
    limit: String(QUERY_LIMIT),
    scope: `workspace:${workspaceId}`,
    stag: itemTypeId
  });

  for (const condition of statusConditions) {
    params.append('status', condition);
  }

  return params;
}

// ---------------------------------------------------------------------------------------
// probeParams — mount-time KB-emptiness probe (research.md D-007)
// ---------------------------------------------------------------------------------------

/** Arguments to {@link probeParams} — deliberately just the workspace; see its own TSDoc. */
interface ProbeParamsInput {
  /** Target workspace — becomes `scope=workspace:{workspaceId}`, verbatim. */
  workspaceId: string;
}

/**
 * Builds the query parameters for the mount-time KB-emptiness probe —
 * `GET /api/resources/fulltext` (contracts/backend-usage.md OP-1 "KB-emptiness probe" row;
 * research.md D-007: one unscoped-by-type, unfiltered, one-item call per dashboard mount, used
 * only to tell "nothing in the KB" apart from "the active view's filters hide everything").
 * Always emits `text=''`, `limit` = {@link PROBE_LIMIT} (the literal `1`, never
 * {@link QUERY_LIMIT}), and `scope=workspace:{workspaceId}` — and nothing else: the probe is
 * unconditionally type-and-status-blind by contract, so its input type carries no
 * `itemTypeId`/`statusConditions` field for a caller to (mis)populate in the first place.
 *
 * Returns a fresh `URLSearchParams` instance on every call (see {@link discoveryParams}).
 */
export function probeParams({
  workspaceId
}: ProbeParamsInput): URLSearchParams {
  return new URLSearchParams({
    text: '',
    limit: String(PROBE_LIMIT),
    scope: `workspace:${workspaceId}`
  });
}

// ---------------------------------------------------------------------------------------
// compileStatusConditions — filter-state compilation (US2, research.md D-003; data-model.md
// §5.1). Also covers the lifecycle-role "show history" filter (D-003/D-008): that control is an
// ordinary multiSelect bound to the lifecycle-role property, so it needs no separate compilation
// path — the generic multiSelect rule below applies verbatim, since history on/off only changes
// WHICH declared values `filterState` reports as checked (a `FilterControl`/store concern,
// T034/T035, outside this leaf).
// ---------------------------------------------------------------------------------------

/**
 * One `view.filters[]` entry, already resolved to plain structural data by the caller
 * (`context.svelte.ts`, T034) from a `ResolvedFilter` — mirrors `derive.ts`'s "plain structural
 * spec, zero `$lib/config` types" convention: {@link compileStatusConditions} never imports or
 * inspects a `ResolvedFilter`/`ResolvedView` itself. `declaredValueIds` is read only for
 * `control: 'multiSelect'`, which needs the declared-value universe to compute the
 * "declared-but-unchecked" complement — `filterState` alone only ever carries the CHECKED
 * subset.
 */
export interface CompilableFilterSpec {
  propertyId: string;
  control: 'toggle' | 'multiSelect' | 'select' | 'dateRange';
  /** Declared value ids for this property — consulted only when `control === 'multiSelect'`. */
  declaredValueIds?: readonly string[];
}

/**
 * {@link compileStatusConditions}'s second argument: the view's filters relevant to
 * status-condition compilation, in the view's declared order (data-model.md §5.1). See
 * {@link CompilableFilterSpec}.
 */
export interface FilterCompilationView {
  filters: readonly CompilableFilterSpec[];
}

/** Narrows a `FilterValue` to its multiSelect member — a genuine `Set`, never a plain object. */
function isCheckedValueSet(
  value: FilterValue | undefined
): value is ReadonlySet<string> {
  return value instanceof Set;
}

/**
 * multiSelect compilation (research.md D-003, FR-019): one `!{propertyId}:{valueId}` exclusion
 * per declared-but-UNCHECKED value, in `declaredValueIds` order — never a positive membership
 * condition. Every declared value checked (or none declared) emits nothing. This is also the
 * lifecycle-role "show history" filter's entire compilation (D-003/D-008, see the section
 * banner above): the exclusion set already differs correctly between history-off (checked = the
 * configured default selection) and history-on (checked = every declared value) with no
 * branching on which property is being compiled.
 */
function compileMultiSelectCondition(
  filter: CompilableFilterSpec,
  value: FilterValue | undefined
): string[] {
  const checked = isCheckedValueSet(value) ? value : new Set<string>();
  return (filter.declaredValueIds ?? [])
    .filter((valueId) => !checked.has(valueId))
    .map((valueId) => `!${filter.propertyId}:${valueId}`);
}

/**
 * toggle compilation (research.md D-003): ON emits the positive boolean condition in BOTH
 * casings, `{propertyId}:true` and `{propertyId}:True`; OFF (or unset) emits nothing. Never
 * compiled as an exclusion (`!{propertyId}:false`) — a toggle is deliberate opt-in narrowing,
 * not a visibility guarantee.
 *
 * Why two conditions: the backend matches a status value case-sensitively, and boolean
 * properties are stored capitalized (`"True"`/`"False"`) — a lone `{propertyId}:true` matched
 * nothing (measured on staging 2026-10-18, workspaces ALLQA and AZQPq; the earlier lowercase
 * assumption is why the toggle showed an empty dashboard). Repeated same-property positive
 * conditions combine as a union (verified live), so either casing matches; lowercase is kept for
 * any data still stored that way. The fold of the returned value is case-insensitive already
 * (`item-detail/format.ts` `parseBooleanValue`).
 */
function compileToggleCondition(
  filter: CompilableFilterSpec,
  value: FilterValue | undefined
): string[] {
  return value === true
    ? [`${filter.propertyId}:true`, `${filter.propertyId}:True`]
    : [];
}

/**
 * select compilation (research.md D-003): a chosen value emits the positive
 * `{propertyId}:{value}` condition; "all" (`null`, or unset) emits nothing.
 */
function compileSelectCondition(
  filter: CompilableFilterSpec,
  value: FilterValue | undefined
): string[] {
  return typeof value === 'string' ? [`${filter.propertyId}:${value}`] : [];
}

/**
 * Compiles one filter's current {@link FilterValue} to its status conditions, dispatched by
 * `filter.control` (research.md D-003). `dateRange` always contributes nothing here — a bound
 * range is applied client-side after describe (`derive.ts`), never as a wire condition.
 */
function compileFilterCondition(
  filter: CompilableFilterSpec,
  value: FilterValue | undefined
): string[] {
  switch (filter.control) {
    case 'multiSelect':
      return compileMultiSelectCondition(filter, value);
    case 'toggle':
      return compileToggleCondition(filter, value);
    case 'select':
      return compileSelectCondition(filter, value);
    case 'dateRange':
      return [];
    default:
      return [];
  }
}

/**
 * Compiles a view's current filter state into the ordered `status` condition list
 * {@link discoveryParams} folds into its wire request (research.md D-003;
 * contracts/backend-usage.md OP-1 "Status-condition grammar" `^!?\w+:\w*$`; data-model.md §5.1).
 * Concatenates each `view.filters` entry's compiled conditions, in `view.filters` order —
 * multiSelect exclusions within one filter stay in `declaredValueIds` order (see
 * {@link compileMultiSelectCondition}). `filterState` is looked up by `filter.propertyId`; a
 * property absent from `filterState` compiles exactly like its control's "nothing selected" case
 * (unchecked multiSelect, toggle off, select "all") — see the per-control compilers above for the
 * exact per-control rule. Never mutates `filterState` or `view`.
 */
export function compileStatusConditions(
  filterState: FilterState,
  view: FilterCompilationView
): string[] {
  const conditions: string[] = [];
  for (const filter of view.filters) {
    conditions.push(
      ...compileFilterCondition(filter, filterState.get(filter.propertyId))
    );
  }
  return conditions;
}
