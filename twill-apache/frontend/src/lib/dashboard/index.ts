/**
 * Public surface of the knowledge-base dashboard (feature 005-knowledge-base-dashboard, T007).
 *
 * Normative consumer contracts: specs/005-knowledge-base-dashboard/contracts/dashboard-page.md
 * (UI/behavior — route, view switcher, controls, view bodies, states, a11y) and
 * contracts/backend-usage.md (the backend operations this feature performs + their wire quirks).
 * This barrel is importable ONLY via `$lib/dashboard` — the internal module paths it re-exports
 * from (`./types`, `./parse`, …) are not themselves a contract, mirroring `$lib/config` /
 * `$lib/admin`. The one sanctioned exception is the leaf-module tests
 * (`src/lib/dashboard/parse.test.ts`, `tests/live/dashboard.live.test.ts`): their standalone
 * `tests/live/vitest.config.ts` has no `$lib` alias, so they import `./parse` / `./types` by
 * relative path instead (tasks.md "Leaf-module rule") — never through this barrel.
 *
 * At T007 this barrel fronted only the Foundational leaf substrate (`./types` + `./parse`). It is
 * EXTENDED, never replaced, by later phases — as of T033 (US1's T015/T017/T018, plus US2's
 * T031/T032/T033 so far) it additionally fronts:
 *
 * - `./query` (T015, LEAF; extended at T031): `discoveryParams`/`probeParams`/`QUERY_LIMIT` —
 *   the fulltext query-param builders and the shared transport-bound constant (research.md
 *   D-012) — plus `compileStatusConditions` (+ its plain structural input types
 *   `CompilableFilterSpec`/`FilterCompilationView`), which compiles a view's filter state into
 *   the `statusConditions` `discoveryParams` folds in (research.md D-003).
 * - `./derive` (T016, LEAF; extended at T032): the grouping/ordering derivation exports + their
 *   plain structural spec types (`GroupingMode`/`GroupingColumnSpec`/`GroupingSpec`/
 *   `OrderingSpec`/`DateRangeSpec`, `FALLBACK_COLUMN_KEY`/`OTHER_COLUMN_KEY`, `orderItems`,
 *   `resolveGroupingSpec`, `deriveColumns`, `deriveTableRows`, `deriveUnknownItems`,
 *   `filterByDateRange`) — `GroupingMode`/`GroupingSpec` now also cover `byRelatedItemType`
 *   (direct-path adjacency, direction-agnostic column assignment) and the mode-agnostic
 *   `minGroupSize` catch-all merge (research.md D-005/D-016).
 * - `./api` (T017 — the first member importing `$lib/auth`; extended at T033): the backend
 *   fetchers (`fetchViewItems`/`describeResources`/`probeKnowledgeBase`/`fetchRelatedStructure`/
 *   `fetchDirectPaths`), the domain-blind `assembleDashboardItems` join, `ViewItemDiscovery`,
 *   `DashboardApiError`, and `EDGE_LIMIT` (the `direct-paths` transport bound, research.md
 *   D-012).
 * - `./context.svelte` (T018 — importing `$lib/config`/`$lib/auth`/`$lib/paraglide` plus this
 *   feature's own leaves above): the `DashboardContext` page store — the per-view load pipeline,
 *   the data-model.md §4 state machine (`DashboardViewState`), `activeViewId`, and view switching.
 *   This barrel's final extension for US1 (extended again by US2/T034 and US3/T041).
 */

export type {
  // Wire model — shapes the backend returns (data-model.md §1)
  TripleText,
  Tag,
  Status,
  FulltextResource,
  DescribedResource,
  DirectPath,
  // Internal model — domain-blind, presentation-ready shapes (data-model.md §3)
  DashboardItem,
  ColumnDef,
  ViewData,
  FilterValue,
  FilterState
} from './types';

// Wire-to-internal parsers (data-model.md §1 -> §3; wire-quirk source contracts/backend-usage.md
// "Wire quirks"), each paired with its result type.
export type { ParsedDescribedResource } from './parse';
export { parseDescribed } from './parse';

export type { ParsedFulltextHit } from './parse';
export { parseFulltextHit } from './parse';

export type { ParsedDirectPath } from './parse';
export { parseDirectPaths } from './parse';

// Discovery/probe query-param builders, filter-state compilation, and the shared transport-bound
// constant (data-model.md §1.1/§5.1, research.md D-001/D-003/D-007/D-012). `discoveryParams`'s
// `statusConditions` slot is populated by `compileStatusConditions` from US2 (T031) on.
export type { CompilableFilterSpec, FilterCompilationView } from './query';
export {
  compileStatusConditions,
  discoveryParams,
  probeParams,
  QUERY_LIMIT
} from './query';

// Grouping/ordering derivation (data-model.md §3.3/§3.4/§5, research.md D-004/D-005/D-006/D-016)
// — byItemType/byNodeProperty/byRelatedItemType column building (incl. the mode-agnostic
// `minGroupSize` `__other__` catch-all merge), table rows, the unknown-view-kind list, the shared
// ordering comparator, the dateRange residue predicate, and their plain structural spec types.
export type {
  GroupingMode,
  GroupingColumnSpec,
  GroupingSpec,
  OrderingSpec,
  DateRangeSpec
} from './derive';
export {
  FALLBACK_COLUMN_KEY,
  OTHER_COLUMN_KEY,
  orderItems,
  resolveGroupingSpec,
  deriveColumns,
  deriveTableRows,
  deriveUnknownItems,
  filterByDateRange
} from './derive';

// Backend fetchers (contracts/backend-usage.md OP-1/OP-2/OP-3) + the domain-blind DashboardItem
// join (data-model.md §3.1, research.md D-001) + the `direct-paths` transport-bound constant
// (research.md D-012, mirroring `./query`'s `QUERY_LIMIT`). `fetchRelatedStructure` and
// `fetchDirectPaths` are US2 additions (T033), called by the store only when a
// byRelatedItemType grouping is active.
export type { ViewItemDiscovery } from './api';
export {
  DashboardApiError,
  fetchViewItems,
  fetchRelatedStructure,
  describeResources,
  fetchDirectPaths,
  EDGE_LIMIT,
  probeKnowledgeBase,
  assembleDashboardItems
} from './api';

// The page store (data-model.md §3.2/§4, research.md D-004/D-005/D-006/D-007/D-013/D-015/D-016):
// one `DashboardContext` instance per `Dashboard.svelte` mount (T023), not a singleton — mirrors
// `$lib/admin`'s `AdminContext` / `$lib/library`'s `LibraryContext`. Extended by US2 (T034: filter
// state, the grouping-switch control, `noMatch`) and US3 (T041: `selectedItemUri`).
export type { DashboardViewState } from './context.svelte';
export { DashboardContext } from './context.svelte';
