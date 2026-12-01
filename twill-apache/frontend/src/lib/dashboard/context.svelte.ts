/**
 * The knowledge-base dashboard page store (feature 005-knowledge-base-dashboard):
 * `DashboardContext` — a per-page runes-class instance (`new DashboardContext()`, e.g. from
 * `Dashboard.svelte`, T023), NOT a module-scope singleton (mirrors `src/lib/admin/context.svelte.ts`'s
 * `AdminContext` / `src/lib/library/context.svelte.ts`'s `LibraryContext`, unlike `$lib/shell`'s
 * `shell` or `$lib/config`'s `config`).
 *
 * Normative sources: data-model.md §3.2 ("Per-view runtime state") and §4 ("State machine");
 * research.md D-001 (discovery -> describe -> join pipeline), D-003 (filter compilation), D-004
 * (kanban-without-columnGrouping implicit byItemType), D-005 (column building per grouping mode,
 * incl. byRelatedItemType), D-006 (client-side datatype-aware ordering), D-007 (the mount-time
 * KB-emptiness probe + its state disambiguation, now three-way: kbEmpty / noViews / noMatch),
 * D-012 (truncation), D-013 (load/error state machine + session handling), D-014 (the 006 seam —
 * this file owns only `selectedItemUri`/`selectionEpoch`/{@link DashboardContext.select}/
 * {@link DashboardContext.clearSelection}, never the sidebar's content), D-015 (uniform refetch,
 * per-view/per-visit control state, and — since T041 — the single current-selection field), D-016
 * (inherent-timestamp ordering, `minGroupSize` catch-all, byRelatedItemType real columns);
 * contracts/dashboard-page.md "Route & mounting" / "View switcher" / "Controls row" / "Item
 * selection -> detail sidebar" / "States". `assembleDashboardItems` is deliberately called here
 * but IMPLEMENTED in `./api` — see that module's own docblock and decisions-log.md "T017" for why.
 *
 * NOT a leaf module (tasks.md "Leaf-module rule"): imports `$lib/config` (the `config` store,
 * narrowed to `status: 'active'`, plus the `itemTypePresentation`/`resolveText`/`viewKind`
 * accessors — this is the ONLY module that translates `ResolvedView`/`ResolvedFilter`/
 * `ResolvedGroupingOption` into the plain structural `GroupingSpec`/`OrderingSpec`/
 * `DateRangeSpec`/`FilterCompilationView` shapes `derive.ts`/`query.ts` consume), `$lib/auth`
 * (`SessionExpiredError`, to let a session-expiry redirect propagate unchanged), `svelte/reactivity`
 * (`SvelteMap`, for the per-view control-state maps below), and `$lib/paraglide/runtime` +
 * `$lib/paraglide/messages` (the active locale, and the net-new i18n keys this file introduces —
 * see "New i18n keys" below). This feature's own sibling leaves (`./api`, `./derive`, `./query`,
 * `./parse`, `./types`) are imported by RELATIVE path, never through the `$lib/dashboard` barrel
 * this file is itself part of — mirroring `admin/context.svelte.ts`'s `./api` and
 * `library/context.svelte.ts`'s `./api`/`./parse`/`./tree`/`./types` same-feature convention (never
 * self-importing a feature's own barrel).
 *
 * Deliberately does NOT import `$lib/shell`: `workspaceId` is threaded in as an explicit
 * {@link DashboardContext.load} parameter, mirroring `AdminContext.load(workspaceId)` exactly. The
 * hosting component (`Dashboard.svelte`, T023) is expected to read `shell.current.workspace.id`
 * itself and re-invoke `.load(workspaceId)` from its own `$effect` tracking that value — the same
 * wiring `AdminPage.svelte`/`DocumentLibrary.svelte` already use for `AdminContext`/`LibraryContext`
 * (`$effect` in the CALLING component, not inside this store). A workspace switch is a fresh
 * `workspaceId`, so that effect re-invokes `load` automatically, and {@link DashboardContext.load}
 * resets every per-visit field itself (D-015).
 *
 * STATE MACHINE (data-model.md §4, research.md D-013): `loading -> ready { kbEmpty | noViews |
 * noMatch | populated } | error { retry }`. The `kind` literals match `DashboardState.svelte`'s
 * own `kind` prop values (T022/T036) so `Dashboard.svelte` can thread `viewState.kind` straight
 * through. `noMatch` (probe non-empty, the active view's own displayed set empty after filtering)
 * is now modeled: {@link DashboardContext.#loadActiveView} enters it whenever the assembled,
 * date-filtered item set for the active view is empty — see that method's own TSDoc.
 *
 * PER-VIEW CONTROL STATE (US2, data-model.md §3.2, research.md D-008/D-015): `filterState` and
 * `groupingId` are per-view, per-visit state — populated for EVERY `resolved.views` entry at
 * {@link DashboardContext.load} ({@link DashboardContext.#initializeControlState}) from each
 * view's configured defaults, then mutated ONLY by {@link DashboardContext.setFilterValue} /
 * {@link DashboardContext.setGroupingId} (both scoped to the currently ACTIVE view — the only
 * view whose controls can ever be mounted). Unlike per-view load RESULTS (see below), this
 * control state DOES persist across a {@link DashboardContext.setActiveView} call for the whole
 * visit (D-015 "switching views and back preserves it") — it is reset only by the NEXT
 * {@link DashboardContext.load} (a workspace switch or page re-mount). Exposed read-only via the
 * {@link DashboardContext.activeFilterState} / {@link DashboardContext.activeGroupingId} /
 * {@link DashboardContext.activeFilters} getters (all scoped to {@link DashboardContext.activeViewId}
 * — there is no cross-view public accessor, since only the active view's controls are ever
 * rendered).
 *
 * Per-view load RESULTS ({@link DashboardContext.viewState}'s `data`) are STILL not cached across
 * a {@link DashboardContext.setActiveView} call, nor across a control-state change — every
 * (re)selection and every control edit re-enters `loading` and refetches (D-015's uniform
 * refetch). The ONE exception remains the mount-time KB-emptiness probe itself
 * ({@link DashboardContext.load}'s `hasItems` call): its result is a whole-knowledge-base fact
 * (D-007), so it IS cached for the mount and short-circuits every subsequent
 * {@link DashboardContext.setActiveView}/control edit with no further network round-trip.
 *
 * ITEM SELECTION (US3, T041, data-model.md §3.2, research.md D-014/D-015): {@link
 * DashboardContext.selectedItemUri} is a SINGLE current selection for the whole visit — unlike
 * {@link DashboardContext.activeFilterState}/{@link DashboardContext.activeGroupingId} it is NOT
 * per-view state, and it is mutated ONLY by {@link DashboardContext.select} /
 * {@link DashboardContext.clearSelection}. INVARIANT (the US3 SC-004 "restore guarantee"):
 * NEITHER of those two methods ever reads or writes {@link DashboardContext.activeViewId} /
 * {@link DashboardContext.activeFilterState} / {@link DashboardContext.activeGroupingId}, and
 * NEITHER ever triggers a refetch/pipeline run — opening/closing the detail sidebar changes ONLY
 * the selection, so the dashboard behind it is always exactly as the user left it.
 * {@link DashboardContext.selectedItem} looks {@link DashboardContext.selectedItemUri} up in the
 * ACTIVE view's ALREADY-LOADED populated {@link DashboardContext.viewState} data — no refetch, no
 * describe call (D-014 "reuses data the dashboard already holds"); `null` when unselected.
 *
 * **Retain-through-loading (US3 review fix)**: a filter/grouping edit ({@link
 * DashboardContext.setFilterValue}/{@link DashboardContext.setGroupingId}) re-enters
 * `viewState: 'loading'` for the SAME uniform-refetch round-trip described above — naively, that
 * made {@link DashboardContext.selectedItem} fall to `null` for the WHOLE window (its `status !==
 * 'ready'` branch), so `Dashboard.svelte` (which mounts `ItemDetailPanel` on `selectedItem !==
 * null`) unmounted-then-remounted it on every control edit made while it was open: a visible
 * 340px reflow plus a focus yank (the panel's own mount-time focus effect re-running). Instead,
 * {@link DashboardContext.#loadActiveView} snapshots the CURRENTLY-resolved item into the private
 * {@link DashboardContext.#lastResolvedSelectedItem} cache immediately before flipping to
 * `loading`, and {@link DashboardContext.selectedItem} returns that retained snapshot for as long
 * as `viewState.status === 'loading'` — the sidebar stays mounted and stable, showing the
 * pre-edit item, for the whole round-trip. Once the load SETTLES `ready`,
 * {@link DashboardContext.#loadActiveView}'s own tail
 * ({@link DashboardContext.#reconcileSelectionAfterSettle} — a pipeline step, deliberately NOT a
 * side effect inside the getter, which stays pure) re-checks presence: the URI still in the
 * settled result -> selection (and the retained cache) survive untouched, and
 * {@link DashboardContext.selectedItem} goes back to reading the fresh data live; the URI
 * genuinely gone (including a `noMatch` settle, where nothing at all survived) -> the selection
 * is cleared outright, so `ItemDetailPanel` unmounts exactly once, cleanly, instead of lingering on
 * stale data. Reset to `null` (selection AND the retained cache) by
 * {@link DashboardContext.load} and {@link DashboardContext.setActiveView} — see their own
 * TSDoc — but deliberately NOT by {@link DashboardContext.setFilterValue}/
 * {@link DashboardContext.setGroupingId} themselves (a filter/grouping edit is not a selection
 * event; only its eventual settle can clear one, per the above). {@link DashboardContext.select}/
 * {@link DashboardContext.clearSelection} still touch {@link DashboardContext.selectedItemUri}
 * alone among THIS retained-cache/view/filter/grouping bookkeeping (SC-004, unchanged) — it lives
 * entirely in the load pipeline, never in those two methods. ({@link DashboardContext.select}'s
 * own narrow {@link DashboardContext.selectionEpoch} bump, immediately below, is a separate,
 * purely-UI-remount signal — not more state for THIS bookkeeping to track.)
 *
 * **Same-uri origin reset (T052, FR-014, spec.md:98 edge case)**: {@link DashboardContext.select}
 * additionally bumps {@link DashboardContext.selectionEpoch} — but ONLY when `uri` already equals
 * the current {@link DashboardContext.selectedItemUri} — because a same-value reassignment to a
 * `$state` primitive notifies nothing (Svelte's own equality-check-and-skip behavior, the exact
 * thing {@link DashboardContext.selectedItemUri} itself is subject to). Without this, re-clicking
 * the dashboard card that is ALREADY the panel's origin, while the panel itself is drilled into a
 * related item (a drill-down lives entirely in `$lib/item-detail`'s `ItemDetailContext`, which this
 * store never reads or writes), would be a silent no-op: `Dashboard.svelte`'s `detailPanelItemUri`
 * derivation of {@link DashboardContext.selectedItemUri} never recomputes, so `ItemDetailPanel`'s
 * own `itemUri`-tracking mount effect never re-runs, and the panel stays on the drilled-into item
 * with its back stack intact — exactly the T052 regression. `Dashboard.svelte` wraps
 * `ItemDetailPanel`'s mount in `{#key context.selectionEpoch}`, so a bump here forces Svelte to
 * fully destroy and recreate that component — a fresh `ItemDetailContext` whose own `mount()`
 * unconditionally resets its back stack to the new origin (contracts/item-detail-panel.md
 * "Navigation"), satisfying FR-014's "history discarded" for a reselect the raw uri value alone
 * cannot signal, without widening `ItemDetailPanel`'s frozen 3-prop seam (D-013) to carry this
 * signal itself. A genuinely DIFFERENT uri is deliberately EXCLUDED from this bump: it already
 * propagates correctly through {@link DashboardContext.selectedItemUri} itself
 * (`detailPanelItemUri` recomputes to the new value, so `ItemDetailPanel`'s effect re-runs
 * naturally on the SAME long-lived instance), and forcing an unconditional remount for every
 * selection would needlessly discard that instance's per-session describe cache (D-014,
 * `$lib/item-detail/context.svelte.ts`'s own module header) for a selection that never needed
 * resetting.
 *
 * **KNOWN ACCEPTED TRADE-OFF (documented 2026-07-19, review of T052/T053): the same-uri bump
 * cannot tell "drilled elsewhere" from "already showing, undrilled" apart, and remounts for BOTH.**
 * {@link select}'s guard is only "is `uri` the CURRENT origin again" — it has no way to also ask
 * "...and is the panel actually drilled into something else right now", because drill-down state
 * lives entirely inside `$lib/item-detail`'s `ItemDetailContext` (a separate, per-mount store this
 * class never reads or writes, same layering discipline as this class never importing `$lib/shell`
 * — module header above), and `ItemDetailPanel`'s frozen 3-prop seam (D-013) carries no "reset in
 * place, only if needed" signal `select` could pass down instead of forcing a remount unconditionally.
 * So re-clicking a card that is ALREADY the panel's origin ALWAYS bumps {@link selectionEpoch} and
 * forces the `{#key}` remount (`Dashboard.svelte`) — including the common case where the panel is
 * already showing exactly that origin item, undrilled, where the remount is a pure no-op from the
 * user's point of view. The visible cost of that no-op case: `ItemDetailPanel` is destroyed and
 * recreated (a replayed T051 slide-in transition), its per-session describe cache (D-014) is
 * discarded, and its mount pipeline re-fetches (describe + related + direct-paths — 3 requests)
 * for data the panel already had. This is a DELIBERATE trade-off, not a defect: the alternative —
 * teaching this store to distinguish the two cases — would require either widening the frozen seam
 * (ruled out by D-013) or having this store reach into `ItemDetailContext`'s internals (breaking
 * the layering the module header above establishes, and the exact kind of coupling D-014's
 * "reusable by 011" seam design exists to prevent). FR-014 is still fully satisfied either way (the
 * case that actually needs a reset always gets one); the cost is bounded to one interaction
 * (re-clicking an already-selected card) rather than, say, every render or every distinct
 * selection. Flagged here for feature 011 (which mounts this same `ItemDetailPanel`): this is a
 * pre-existing characteristic of the shared seam, not something to "fix" locally when it recurs.
 *
 * **byRelatedItemType is no longer defensively degraded** (decisions-log.md "T018 REVISIT NOW"):
 * US1 built implicit-byItemType columns for a kanban view whose grouping DEFAULT option was
 * itself `byRelatedItemType`, because `derive.ts` could not build the real thing yet. `derive.ts`
 * has built real byRelatedItemType columns since T032, so {@link buildGroupingSpec} now builds
 * them for real whenever that mode is the active one (default OR user-switched) —
 * {@link DashboardContext.#loadActiveView} fetches the related structure + direct-paths ONLY when
 * that mode is active (research.md D-015 "fetched only when that grouping is active").
 *
 * **`fetchViewItems` (`./api`) gained a `statusConditions` parameter as part of THIS task** — a
 * necessary completion this file's own pipeline depends on, not merely a consuming change:
 * `fetchItemTypeHits`/`fetchViewItems` (T017/T033) never actually threaded a `statusConditions`
 * argument into `discoveryParams` despite decisions-log.md "T015" describing the reserved slot as
 * fully wired; `fetchRelatedStructure`'s own unfiltered behavior is unaffected (it still calls
 * `fetchItemTypeHits` with no third argument). See `./api`'s own docblock and this task's
 * DEVIATIONS report for the full rationale.
 *
 * New i18n keys (`messages/en.json`/`messages/cs.json`): `dashboard_column_fallback_title` was
 * already added at T018 (byNodeProperty's `__fallback__` bucket title; also reused here, verbatim,
 * as the byRelatedItemType `__fallback__` bucket's "no related item" title — the SAME reserved
 * bucket, repurposed, per `derive.ts`'s own `deriveByRelatedItemTypeColumns` TSDoc). **This file
 * additionally adds `dashboard_column_other`** (the `minGroupSize` catch-all `'__other__'`
 * column's title, D-016) ahead of T035, because {@link buildGroupingSpec} genuinely needs
 * already-resolved plain text NOW for every mode's `GroupingSpec.other` (never a blank title,
 * Constitution II) and this store runs before T035 in dependency order — flagged in this task's
 * report so T035 REUSES this key rather than re-adding it (mirrors the T018/T022 precedent for
 * `dashboard_column_fallback_title` exactly).
 */

import { SvelteMap } from 'svelte/reactivity';

import { SessionExpiredError } from '$lib/auth';
import {
  config,
  itemTypePresentation,
  resolveText,
  viewKind
} from '$lib/config';
import type {
  Datatype,
  ResolvedConfig,
  ResolvedFilter,
  ResolvedGroupingOption,
  ResolvedOrderBy,
  ResolvedView
} from '$lib/config';
import { m } from '$lib/paraglide/messages';
import { getLocale } from '$lib/paraglide/runtime';

import {
  assembleDashboardItems,
  describeResources,
  fetchDirectPaths,
  fetchRelatedStructure,
  fetchViewItems,
  probeKnowledgeBase,
  EDGE_LIMIT
} from './api';
import type { ViewItemDiscovery } from './api';
import {
  deriveColumns,
  deriveTableRows,
  deriveUnknownItems,
  filterByDateRange,
  resolveGroupingSpec
} from './derive';
import type {
  DateRangeSpec,
  GroupingColumnSpec,
  GroupingSpec,
  OrderingSpec
} from './derive';
import type { ParsedDirectPath } from './parse';
import { compileStatusConditions } from './query';
import type { CompilableFilterSpec, FilterCompilationView } from './query';
import type {
  DashboardItem,
  FilterState,
  FilterValue,
  ViewData
} from './types';

/**
 * {@link DashboardContext.viewState}'s discriminated union (data-model.md §4, research.md D-013).
 * `loading` is also the value before {@link DashboardContext.load} is ever called, and again at the
 * start of every `load`/`setActiveView`/control-edit call (the same synchronous-prefix reset
 * `AdminState`'s own variants use). The `kind` literals (`'kbEmpty'` / `'noViews'` / `'noMatch'`)
 * intentionally match `DashboardState.svelte`'s own `kind` prop values (T022/T036) so
 * `Dashboard.svelte` can thread `viewState.kind` straight through for those cases.
 */
export type DashboardViewState =
  | { readonly status: 'loading' }
  | { readonly status: 'ready'; readonly kind: 'kbEmpty' }
  | { readonly status: 'ready'; readonly kind: 'noViews' }
  /** Probe non-empty, the active view's OWN displayed set (post status-filter,
   *  post-dateRange-residue) empty (FR-015) — distinct from `kbEmpty`/`noViews`. Names of the
   *  narrowing filters, for the UI to explain WHY, come from {@link DashboardContext.activeFilters}
   *  (a separate getter, not carried on this variant — meaningful at any time, not just here). */
  | { readonly status: 'ready'; readonly kind: 'noMatch' }
  | {
      readonly status: 'ready';
      readonly kind: 'populated';
      /** `data.truncated` (data-model.md §3.4) is the D-012 non-blocking-notice signal — no
       *  separate top-level `truncated` flag is kept here to avoid two sources of truth. */
      readonly data: ViewData;
    }
  | {
      readonly status: 'error';
      /** A truthful, non-empty message (research.md D-013) — never a generic placeholder. */
      readonly message: string;
      /** Re-runs the step that failed (the whole mount pipeline for a probe failure, or just
       *  the active view's pipeline for a per-view failure) — see {@link DashboardContext.load}
       *  and {@link DashboardContext.#loadActiveView}'s own TSDoc. Declared `() => void` (callers
       *  don't have to await it); the closures assigned here return `void` directly (mirrors
       *  `AdminState.retry`'s documented assignability, without needing its Promise-return
       *  case). */
      readonly retry: () => void;
    };

/** Truthful failure message for any thrown value (research.md D-013) — the `Error`/
 *  `DashboardApiError` message when there is one, else the value's string form. Mirrors
 *  `AdminContext`'s identically-named private helper. */
function toErrorMessage(err: unknown): string {
  return err instanceof Error ? err.message : String(err);
}

// ---------------------------------------------------------------------------------------
// Filter-state defaults (research.md D-008, data-model.md §3.2) — US2/T034
// ---------------------------------------------------------------------------------------

/**
 * Narrows an arbitrary value to a plain, non-`Set` object record — used to recognize the
 * `{from, to}` dateRange shape both in a raw `filter.default` (`unknown`, {@link
 * initialFilterValue}) and in an already-typed {@link FilterValue} ({@link filterValuesEqual}).
 * A `Set` is excluded explicitly first since it is ALSO `typeof === 'object'`.
 */
function asPlainRecord(value: unknown): Record<string, unknown> | null {
  return typeof value === 'object' && value !== null && !(value instanceof Set)
    ? (value as Record<string, unknown>)
    : null;
}

/**
 * One filter's DEFAULT {@link FilterValue}, derived from `filter.default` per its `control`
 * (research.md D-008, data-model.md §3.2): toggle -> `filter.default === true` (anything else,
 * including absent, -> `false`); multiSelect -> `new Set(filter.default)` when declared as an
 * array, else EVERY declared value id checked (`resolved.propertiesById.get(filter.propertyId)`
 * — mirrors `FilterControl.svelte.test.ts`'s pinned "default-ABSENT multiSelect" contract,
 * T029/T035); select -> `filter.default` when it is a string, else `null` ("all"); dateRange ->
 * `{from, to}` read off `filter.default` when it is itself shaped that way (each side defaults to
 * `null` when not itself a string), else `{from: null, to: null}`. Used both to SEED
 * {@link DashboardContext}'s per-view {@link FilterState} at `load()` ({@link initialFilterState})
 * and, later, as the "at default" comparison baseline {@link DashboardContext.activeFilters}
 * diffs the CURRENT value against (FR-015) — see {@link filterValuesEqual}.
 */
function initialFilterValue(
  resolved: ResolvedConfig,
  filter: ResolvedFilter
): FilterValue {
  switch (filter.control) {
    case 'toggle':
      return filter.default === true;
    case 'multiSelect': {
      if (Array.isArray(filter.default)) {
        return new Set(filter.default as string[]);
      }
      const property = resolved.propertiesById.get(filter.propertyId);
      return new Set((property?.values ?? []).map((value) => value.id));
    }
    case 'select':
      return typeof filter.default === 'string' ? filter.default : null;
    case 'dateRange': {
      const raw = asPlainRecord(filter.default);
      return {
        from: typeof raw?.from === 'string' ? raw.from : null,
        to: typeof raw?.to === 'string' ? raw.to : null
      };
    }
    default:
      // Defensive: `control` is a closed union enforced by 004's schema/validator — never
      // actually reached on a validated config.
      return null;
  }
}

/**
 * Builds one view's initial {@link FilterState} (data-model.md §3.2 `filterState[viewId]`): one
 * entry per `view.filters[]`, in config order, via {@link initialFilterValue}. Called once per
 * view by {@link DashboardContext.#initializeControlState} at {@link DashboardContext.load}.
 */
function initialFilterState(
  resolved: ResolvedConfig,
  view: ResolvedView
): FilterState {
  // A throwaway per-view snapshot, immediately stored (as one opaque value) into the reactive
  // #filterStateByView by the caller; never itself read/mutated again in place (see that
  // field's own doc) — hence the plain (non-Svelte) Map.
  // eslint-disable-next-line svelte/prefer-svelte-reactivity
  const state = new Map<string, FilterValue>();
  for (const filter of view.filters) {
    state.set(filter.propertyId, initialFilterValue(resolved, filter));
  }
  return state;
}

/**
 * Structural equality between two {@link FilterValue}s, regardless of control kind — the SAME
 * "has this filter been changed" test `FilterControl`'s own count-badge/history-switch-position
 * logic is keyed on (D-008, T029/T035's pinned contract: "the badge renders ONLY when the current
 * value differs (Set content, order independent) from the default set"). `Set`s compare by
 * content (order-independent); dateRange objects compare `from`/`to` individually; everything else
 * (`boolean`/`string`/`null`) compares by `===`. Used by {@link DashboardContext.activeFilters} to
 * decide which filters are "non-default" (FR-015).
 */
function filterValuesEqual(
  a: FilterValue | undefined,
  b: FilterValue | undefined
): boolean {
  if (a instanceof Set && b instanceof Set) {
    return a.size === b.size && [...a].every((id) => b.has(id));
  }
  const aRange = asPlainRecord(a);
  const bRange = asPlainRecord(b);
  if (aRange !== null && bRange !== null) {
    return aRange.from === bRange.from && aRange.to === bRange.to;
  }
  return a === b;
}

// ---------------------------------------------------------------------------------------
// ResolvedView -> OrderingSpec (research.md D-006/D-016)
// ---------------------------------------------------------------------------------------

/** Maps a declared property's `Datatype` to `OrderingSpec.datatype`. Undeclared property
 *  (defensive; never expected of a validated config) or the one `Datatype` `OrderingSpec` has no
 *  branch for (`'array'` — not a single sortable value) both degrade to `'string'` (a verbatim
 *  passthrough compare, research.md D-006's `resolveSortKey`) rather than throwing. Reused
 *  verbatim by {@link toDateRangeSpec} (`DateRangeSpec.datatype` shares the exact same vocabulary
 *  and per-datatype parse rule as `OrderingSpec.datatype`, research.md D-006).
 */
function toOrderingDatatype(
  datatype: Datatype | undefined
): OrderingSpec['datatype'] {
  switch (datatype) {
    case 'number':
    case 'timestamp':
    case 'string':
    case 'enum':
    case 'boolean':
      return datatype;
    default:
      return 'string';
  }
}

/**
 * Builds the {@link OrderingSpec} `derive.ts` needs from a view's declared `orderBy`
 * (research.md D-006/D-016). The inherent ids (`createdAt`/`lastModified`) take a dedicated
 * branch — `derive.ts`'s `resolveSortKey` never consults `datatype`/`declaredOrder` for them, so
 * the placeholder `datatype: 'string'` here is inert, never read. Otherwise resolves the declared
 * property's datatype ({@link toOrderingDatatype}) and, only for `enum`, the values' declared
 * order (`declaredOrder`, index 0 first).
 */
function buildOrderingSpec(
  resolved: ResolvedConfig,
  orderBy: ResolvedOrderBy
): OrderingSpec {
  if (
    orderBy.propertyId === 'createdAt' ||
    orderBy.propertyId === 'lastModified'
  ) {
    return {
      propertyId: orderBy.propertyId,
      datatype: 'string',
      direction: orderBy.direction
    };
  }

  const property = resolved.propertiesById.get(orderBy.propertyId);

  if (property?.datatype === 'enum') {
    return {
      propertyId: orderBy.propertyId,
      datatype: 'enum',
      direction: orderBy.direction,
      declaredOrder: property.values.map((value) => value.id)
    };
  }

  return {
    propertyId: orderBy.propertyId,
    datatype: toOrderingDatatype(property?.datatype),
    direction: orderBy.direction
  };
}

// ---------------------------------------------------------------------------------------
// ResolvedView -> GroupingSpec (research.md D-004/D-005/D-016)
// ---------------------------------------------------------------------------------------

/** One `view.itemTypes` entry -> a byItemType {@link GroupingColumnSpec}: title = the type's
 *  plural display name (`resolveText`), color/icon via `itemTypePresentation` (its own generic
 *  fallback for an undeclared type, defensive). Shared by the D-004 implicit-byItemType
 *  degradation and an explicit `mode: 'byItemType'` grouping option — both derive the identical
 *  column set from `view.itemTypes` (D-005). */
function itemTypeColumnSpec(
  resolved: ResolvedConfig,
  itemTypeId: string,
  activeLocale: string
): GroupingColumnSpec {
  const presentation = itemTypePresentation(resolved, itemTypeId);
  const itemType = resolved.itemTypesById.get(itemTypeId);
  // Defensive: no display name to resolve for an undeclared type — echo the raw id verbatim,
  // mirroring itemTypePresentation's own "name" fallback (never fabricate).
  const title = itemType
    ? resolveText(
        itemType.displayNamePlural,
        activeLocale,
        resolved.defaultInterfaceLocale
      )
    : itemTypeId;

  return {
    key: itemTypeId,
    title,
    color: presentation.color,
    icon: presentation.icon
  };
}

/**
 * Resolves a kanban view's ACTIVE {@link ResolvedGroupingOption}: the store's current per-view
 * `groupingId` (data-model.md §3.2) when given, else `columnGrouping.default` (D-004/D-015).
 * `null` when the view has no `columnGrouping` at all, or the resolved id names no declared
 * option (defensive; never expected once {@link DashboardContext.#initializeControlState} has
 * seeded `groupingId` from `columnGrouping.default` for every kanban view at
 * {@link DashboardContext.load}). Shared by {@link DashboardContext.#loadActiveView} (to decide
 * whether a byRelatedItemType fetch is needed THIS load) and {@link buildGroupingSpec} (to build
 * the resulting spec) so both read the exact same "which option is active" rule — never two
 * independent lookups that could disagree.
 */
function resolveActiveGroupingOption(
  view: ResolvedView,
  groupingId: string | null
): ResolvedGroupingOption | null {
  const columnGrouping = view.columnGrouping;
  if (!columnGrouping) {
    return null;
  }
  const id = groupingId ?? columnGrouping.default;
  return columnGrouping.options.find((option) => option.id === id) ?? null;
}

/**
 * The generic, mode-agnostic `minGroupSize` catch-all presentation (research.md D-016,
 * contracts/dashboard-page.md "faint-dot neutral header") — identical regardless of which
 * grouping mode produced the merge, so every {@link GroupingSpec} this file builds carries the
 * SAME `other` descriptor. Only ever consulted by `derive.ts`'s `applyMinGroupSizeMerge` when the
 * active option's `minGroupSize >= 1` — attached unconditionally here anyway (cheap) so every
 * mode is ready for a `minGroupSize` the config declares on it, not just the `byRelatedItemType`
 * option the canonical fixtures happen to put it on.
 */
function otherColumnPresentation(): {
  title: string;
  color: null;
  icon: null;
} {
  return { title: m.dashboard_column_other(), color: null, icon: null };
}

/**
 * Builds a `byNodeProperty` {@link GroupingSpec} from a resolved grouping option (research.md
 * D-005): one column per the property's declared values, in declared order (label via
 * `resolveText`, color from the value's own `color` — equivalent to, but simpler than, routing
 * through `valueDisplay` for a value already in hand while iterating `property.values`, which
 * `valueDisplay` exists to classify an arbitrary RUNTIME value against, not to re-describe an
 * already-declared one); `icon: null` throughout (byNodeProperty columns render a color dot, never
 * an icon — contracts/dashboard-page.md "Kanban" / KanbanColumn.svelte.test.ts "Dot mode"). The
 * fallback bucket (items with no/undeclared value for the property) gets `color: null, icon: null`
 * too — KanbanColumn.svelte.test.ts's own pinned "the fallback/valueless case" convention, which
 * lets that component's CSS render the neutral "faint dot" (tokens.md) — and its title is the
 * `dashboard_column_fallback_title` i18n key (see the module header). `other` (the mode-agnostic
 * `minGroupSize` catch-all presentation) is attached unconditionally — see
 * {@link otherColumnPresentation}.
 */
function buildNodePropertyGroupingSpec(
  resolved: ResolvedConfig,
  option: ResolvedGroupingOption,
  activeLocale: string
): GroupingSpec {
  // Defensive: required-iff-byNodeProperty at the config layer (rule S7), never actually
  // absent on a validated document.
  const propertyId = option.propertyId ?? '';
  const property = resolved.propertiesById.get(propertyId);
  const columns: GroupingColumnSpec[] = (property?.values ?? []).map(
    (value) => ({
      key: value.id,
      title: resolveText(
        value.label,
        activeLocale,
        resolved.defaultInterfaceLocale
      ),
      color: value.color,
      icon: null
    })
  );

  return {
    mode: 'byNodeProperty',
    propertyId,
    columns,
    fallback: {
      title: m.dashboard_column_fallback_title(),
      color: null,
      icon: null
    },
    minGroupSize: option.minGroupSize,
    other: otherColumnPresentation()
  };
}

/**
 * The byRelatedItemType grouping's fetched inputs (research.md D-005), assembled by
 * {@link DashboardContext.#loadActiveView} and threaded through {@link buildGroupingSpec} /
 * {@link buildRelatedItemTypeGroupingSpec} into the {@link GroupingSpec} `derive.ts` consumes.
 * `items` are the related item type's OWN items (`DashboardItem[]`, assembled from the SAME
 * batched describe call the view's own items go through, contracts/backend-usage.md OP-2) — their
 * `.name` supplies each related-item column's title (D-011). `edges` is the parsed `direct-paths`
 * adjacency (D-005), passed straight through to {@link GroupingSpec.edges}.
 */
interface RelatedGroupingData {
  readonly items: readonly DashboardItem[];
  readonly edges: readonly ParsedDirectPath[];
}

/**
 * Builds a `byRelatedItemType` {@link GroupingSpec} from the fetched related structure
 * (research.md D-005; T018's earlier defensive implicit-byItemType degradation for this mode is
 * REMOVED — see the module header "byRelatedItemType is no longer defensively degraded"): one
 * {@link GroupingColumnSpec} per fetched related item (`key` = its URI, `title` = its
 * already-resolved display name from the SAME batched describe call the view's own items go
 * through, `color`/`icon` = the related item type's SHARED presentation via
 * `itemTypePresentation` — every related-item column looks the same because they are all
 * instances of one configured item type, contracts/dashboard-page.md "Column headers use the
 * related type's icon+color"); `edges` = the parsed direct-path adjacency; `fallback` reuses the
 * SAME "no value" bucket i18n text {@link buildNodePropertyGroupingSpec} uses, repurposed as "no
 * related item" (mirrors `derive.ts`'s own `deriveByRelatedItemTypeColumns` TSDoc: "the SAME
 * reserved bucket... repurposed here"); `other` per {@link otherColumnPresentation}.
 * `relatedStructure` is `null` only when the caller determined this option is NOT the active one
 * — defensively degrades to zero columns/edges rather than throwing (never expected to actually
 * happen: this function is only ever called for an option {@link DashboardContext.#loadActiveView}
 * already decided IS active, hence DID fetch for).
 */
function buildRelatedItemTypeGroupingSpec(
  resolved: ResolvedConfig,
  option: ResolvedGroupingOption,
  relatedStructure: RelatedGroupingData | null
): GroupingSpec {
  const relatedItemTypeId = option.relatedItemTypeId ?? '';
  const presentation = itemTypePresentation(resolved, relatedItemTypeId);

  const columns: GroupingColumnSpec[] = (relatedStructure?.items ?? []).map(
    (item) => ({
      key: item.uri,
      title: item.name,
      color: presentation.color,
      icon: presentation.icon
    })
  );

  return {
    mode: 'byRelatedItemType',
    columns,
    edges: relatedStructure?.edges ?? [],
    fallback: {
      title: m.dashboard_column_fallback_title(),
      color: null,
      icon: null
    },
    minGroupSize: option.minGroupSize,
    other: otherColumnPresentation()
  };
}

/**
 * Builds the {@link GroupingSpec} for a kanban view's ACTIVE grouping option — the store's
 * current per-view `groupingId` (data-model.md §3.2) when set, else `columnGrouping.default`
 * (D-004/D-015; see {@link resolveActiveGroupingOption}). `byItemType` derives columns from
 * `view.itemTypes` ({@link itemTypeColumnSpec}); `byNodeProperty` delegates to
 * {@link buildNodePropertyGroupingSpec}; `byRelatedItemType` delegates to
 * {@link buildRelatedItemTypeGroupingSpec} over the CALLER-fetched `relatedStructure`
 * ({@link DashboardContext.#loadActiveView} fetches it only when this mode is actually active,
 * research.md D-015). Degrades to the D-004 implicit-byItemType fallback
 * (`resolveGroupingSpec(null, ...)`) ONLY when no `columnGrouping` is configured at all, or
 * `groupingId`/`columnGrouping.default` names no declared option (defensive; never expected of a
 * validated config) — a `byRelatedItemType` option is NEVER degraded (module header).
 */
function buildGroupingSpec(
  resolved: ResolvedConfig,
  view: ResolvedView,
  activeLocale: string,
  groupingId: string | null,
  relatedStructure: RelatedGroupingData | null
): GroupingSpec {
  const implicitColumns = view.itemTypes.map((itemTypeId) =>
    itemTypeColumnSpec(resolved, itemTypeId, activeLocale)
  );

  const option = resolveActiveGroupingOption(view, groupingId);

  if (option === null) {
    return resolveGroupingSpec(null, implicitColumns);
  }

  switch (option.mode) {
    case 'byItemType':
      return {
        mode: 'byItemType',
        columns: implicitColumns,
        minGroupSize: option.minGroupSize,
        other: otherColumnPresentation()
      };
    case 'byNodeProperty':
      return buildNodePropertyGroupingSpec(resolved, option, activeLocale);
    case 'byRelatedItemType':
      return buildRelatedItemTypeGroupingSpec(
        resolved,
        option,
        relatedStructure
      );
  }
}

// ---------------------------------------------------------------------------------------
// dateRange residue + filter-compilation plumbing (research.md D-003/D-006, data-model.md §5)
// ---------------------------------------------------------------------------------------

/**
 * Maps a view's `ResolvedFilter[]` to the plain structural {@link FilterCompilationView}
 * {@link compileStatusConditions} (a LEAF, `./query`) consumes (research.md D-003) — that leaf
 * never itself sees a `ResolvedFilter`/`ResolvedView`. `declaredValueIds` is populated only for
 * `control: 'multiSelect'` (the "declared-but-unchecked" complement its exclusion compilation
 * needs); every other control leaves it `undefined` (unread by the leaf for those controls).
 */
function buildFilterCompilationView(
  resolved: ResolvedConfig,
  view: ResolvedView
): FilterCompilationView {
  return {
    filters: view.filters.map((filter): CompilableFilterSpec => ({
      propertyId: filter.propertyId,
      control: filter.control,
      declaredValueIds:
        filter.control === 'multiSelect'
          ? (resolved.propertiesById
              .get(filter.propertyId)
              ?.values.map((value) => value.id) ?? [])
          : undefined
    }))
  };
}

/**
 * Builds the {@link DateRangeSpec} {@link filterByDateRange} needs for one `dateRange` filter's
 * CURRENT {@link FilterValue} (research.md D-003/D-006) — `datatype`/`declaredOrder` come from the
 * BOUND PROPERTY's own configuration (via {@link toOrderingDatatype}, the identical datatype
 * vocabulary ordering uses), never from the filter itself. `null` when `value` is not the
 * `{from, to}` shape (defensive; every `dateRange` filter's {@link FilterState} entry is always
 * this shape after {@link DashboardContext.#initializeControlState}) — the caller
 * ({@link applyDateRangeFilters}) skips such a filter rather than narrowing to nothing.
 */
function toDateRangeSpec(
  resolved: ResolvedConfig,
  filter: ResolvedFilter,
  value: FilterValue | undefined
): DateRangeSpec | null {
  const range = asPlainRecord(value);
  if (range === null) {
    return null;
  }

  const property = resolved.propertiesById.get(filter.propertyId);

  return {
    propertyId: filter.propertyId,
    datatype: toOrderingDatatype(property?.datatype),
    declaredOrder:
      property?.datatype === 'enum'
        ? property.values.map((v) => v.id)
        : undefined,
    from: typeof range.from === 'string' ? range.from : null,
    to: typeof range.to === 'string' ? range.to : null
  };
}

/**
 * Applies EVERY `dateRange`-control filter in `view.filters` to `items`, in config order
 * (data-model.md §5 rule 2 — client-side, upstream of grouping/rule 3): each filter narrows the
 * result of the previous one via `filterByDateRange` (`./derive`) — an unbounded
 * `{from:null,to:null}` range is a no-op by that leaf's own contract, so a view with zero
 * dateRange filters (or one at its default unbounded state) returns `items` fully intact. Applied
 * ONLY to the view's own items — never to `relatedItems` (byRelatedItemType's related structure
 * stays unfiltered by the view's own filters throughout, research.md D-005 "visibility over
 * hiding").
 */
function applyDateRangeFilters(
  items: readonly DashboardItem[],
  resolved: ResolvedConfig,
  view: ResolvedView,
  filterState: FilterState,
  activeLocale: string
): readonly DashboardItem[] {
  let result = items;
  for (const filter of view.filters) {
    if (filter.control !== 'dateRange') {
      continue;
    }
    const range = toDateRangeSpec(
      resolved,
      filter,
      filterState.get(filter.propertyId)
    );
    if (range === null) {
      continue;
    }
    result = filterByDateRange(result, range, activeLocale);
  }
  return result;
}

/**
 * De-duplicates a list of URIs — a one-shot, plain-`Set` dedupe local to one pipeline run, never
 * stored/reactive (mirrors the pattern this store has used since US1/T018 for discovery hits; now
 * shared across every URI union {@link DashboardContext.#loadActiveView} builds — view-item hits,
 * related-item hits, and their union for describe/`direct-paths`).
 */
function uniqueUris(uris: readonly string[]): string[] {
  return [...new Set(uris)];
}

// ---------------------------------------------------------------------------------------
// The per-view derive dispatch (data-model.md §3.4/§5)
// ---------------------------------------------------------------------------------------

/**
 * Translates one view's config + its already-described, already-date-filtered
 * {@link DashboardItem}s into its {@link ViewData} (data-model.md §3.4): builds the shared
 * {@link OrderingSpec} ({@link buildOrderingSpec}), then dispatches on `viewKind(view)` — kanban
 * -> columns ({@link buildGroupingSpec} + `deriveColumns`), table -> `deriveTableRows`, anything
 * else (`'unknown'`, spec FR-017) -> the flat `deriveUnknownItems` list. `groupingId`/
 * `relatedStructure` are read only by the kanban branch; a table/unknown view ignores both.
 * `truncated` is threaded through verbatim from the caller
 * ({@link DashboardContext.#loadActiveView}, which ORs every fetched response's own truncation
 * signal — discovery, related-structure, direct-paths, research.md D-012).
 */
function buildViewData(
  resolved: ResolvedConfig,
  view: ResolvedView,
  items: readonly DashboardItem[],
  truncated: boolean,
  activeLocale: string,
  groupingId: string | null,
  relatedStructure: RelatedGroupingData | null
): ViewData {
  const ordering = buildOrderingSpec(resolved, view.orderBy);

  switch (viewKind(view)) {
    case 'kanbanColumns': {
      const grouping = buildGroupingSpec(
        resolved,
        view,
        activeLocale,
        groupingId,
        relatedStructure
      );
      return {
        columns: deriveColumns(items, grouping, ordering, activeLocale),
        truncated
      };
    }
    case 'table':
      return {
        rows: deriveTableRows(items, ordering, activeLocale),
        truncated
      };
    default:
      return {
        items: deriveUnknownItems(items, ordering, activeLocale),
        truncated
      };
  }
}

// ---------------------------------------------------------------------------------------
// Item-selection lookup (US3, research.md D-014/D-015)
// ---------------------------------------------------------------------------------------

/**
 * Finds `uri` in an already-derived {@link ViewData}'s item set — no refetch, no describe call
 * (research.md D-014 "reuses data the dashboard already holds"). Dispatches structurally on which
 * shape is present (mirrors `Dashboard.svelte`'s own `'columns' in data` / `'rows' in data`
 * narrowing — `./types`'s `ViewData` "no discriminant tag" design): kanban searches every
 * column's `items` in column order and returns the FIRST match (a URI can legitimately appear in
 * more than one column, research.md D-005); table/unknown search their flat list directly. `null`
 * when `uri` is not present in the searched set.
 */
function findItemByUri(data: ViewData, uri: string): DashboardItem | null {
  if ('columns' in data) {
    for (const column of data.columns) {
      const found = column.items.find((item) => item.uri === uri);
      if (found) {
        return found;
      }
    }
    return null;
  }
  if ('rows' in data) {
    return data.rows.find((item) => item.uri === uri) ?? null;
  }
  return data.items.find((item) => item.uri === uri) ?? null;
}

// ---------------------------------------------------------------------------------------
// DashboardContext
// ---------------------------------------------------------------------------------------

/**
 * The knowledge-base dashboard page store — one instance per `Dashboard.svelte` mount. See the
 * module header for the full state machine, the D-007 probe-caching behavior, the D-015
 * uniform-refetch/no-cross-view-data-cache discipline, the per-view control-state (filter/
 * grouping) persistence T034 adds, the single current-selection field (`selectedItemUri`) T041
 * adds, and its T052 `selectionEpoch` same-uri-reselect remount companion.
 */
export class DashboardContext {
  /**
   * The view {@link viewState} currently reflects — `resolved.views[0].id` once {@link load} has
   * settled past the mount-time probe (spec US1 "first view active on mount"); `null` before that
   * settles, or for a `noViews` configuration (nothing to select). {@link setActiveView} swaps
   * this without navigation (contracts/dashboard-page.md "View switcher").
   */
  activeViewId = $state<string | null>(null);

  /** {@link DashboardViewState} for {@link activeViewId} — see the module header for the full
   *  state machine. Starts `{status:'loading'}` even before {@link load} is ever called. */
  viewState = $state<DashboardViewState>({ status: 'loading' });

  /**
   * The single current item selection for the whole visit (US3, data-model.md §3.2, research.md
   * D-014/D-015) — NOT per-view state like {@link #filterStateByView}/{@link #groupingIdByView}.
   * `null` before anything is selected (design-notes.md delta 2 "no default-open panel") and
   * whenever {@link load} or {@link setActiveView} resets it (see their own TSDoc). Mutated ONLY
   * by {@link select}/{@link clearSelection} — never assign this directly from outside those two
   * methods. Drives `ItemDetailPanel` (T043) together with {@link selectedItem}. See also
   * {@link selectionEpoch} — a companion remount signal for the one reselect case a same-value
   * reassignment here can't itself notify (T052).
   */
  selectedItemUri = $state<string | null>(null);

  /**
   * Monotonic counter bumped by {@link select} ONLY when the given uri already equals the current
   * {@link selectedItemUri} (T052, FR-014, spec.md:98 edge case, extended to the
   * reselect-the-origin case — module header "Same-uri origin reset" has the full why). Read by
   * `Dashboard.svelte` alone, as the key expression of a `{#key context.selectionEpoch}` block
   * wrapping `ItemDetailPanel`'s mount: a bump forces Svelte to destroy and recreate that
   * component, since the frozen seam's `itemUri` prop (D-013, never widened to carry this signal
   * itself) cannot change VALUE for a same-uri reselect and therefore cannot, on its own,
   * re-trigger `ItemDetailPanel`'s internal mount effect. Never touched by {@link load}/
   * {@link setActiveView}/{@link clearSelection} — each of those already makes
   * `Dashboard.svelte`'s enclosing `{#if selectedItem !== null}` gate unmount the whole `{#key}`
   * block itself when a selection ends, so a stale epoch value is inert the next time that block
   * mounts fresh.
   *
   * KNOWN ACCEPTED TRADE-OFF (module header "KNOWN ACCEPTED TRADE-OFF" has the full rationale):
   * this counter has no way to tell "the panel is drilled elsewhere and genuinely needs the
   * reset" apart from "the panel already shows this exact origin, undrilled" — both bump it, both
   * force the same destroy/recreate remount, even though the second case is a functional no-op
   * for the user. Deliberate, not a bug — do not "optimize" it locally without reading that
   * rationale first.
   */
  selectionEpoch = $state(0);

  /**
   * The active view's current filter state (data-model.md §3.2 `filterState[viewId]`) — a live
   * {@link FilterState} for `ViewControls`'/`FilterControl`'s (T035/T036) `filterState`/`value`
   * props to read (and pass straight through). Backed by a `SvelteMap` ({@link #filterStateByView})
   * so a `.get(viewId)` read from a template/`$derived` is tracked reactively when
   * {@link setFilterValue} later REPLACES that entry (`svelte/reactivity`'s own documented
   * convention: values stored in a `SvelteMap` are not themselves made deeply reactive, so every
   * write is a wholesale replacement — a fresh `Map` per change, never an in-place mutation of a
   * previously-stored one — mirrors `src/lib/upload/context/index.svelte.ts`'s
   * `#failureReasonCache` precedent). `null` before {@link load} has populated per-view state
   * (still `loading`), or for a `noViews` config (nothing to have filter state for).
   */
  get activeFilterState(): FilterState | null {
    if (this.activeViewId === null) {
      return null;
    }
    return this.#filterStateByView.get(this.activeViewId) ?? null;
  }

  /**
   * The active view's current grouping option id (data-model.md §3.2 `groupingId[viewId]`) — for
   * `ViewControls`'s (T035/T036) `groupingId` prop. `null` before {@link load} has settled, or
   * when the active view has no `columnGrouping` at all (table/unknown views, or a kanban view
   * configured with none, D-004) — `ViewControls`'s own `showGrouping` gate never reads the value
   * in that case; T036's wiring should coalesce this `null` to `''` when mounting `ViewControls`
   * for such a view (mirroring that component's own pinned test convention for a non-grouped
   * view).
   */
  get activeGroupingId(): string | null {
    if (this.activeViewId === null) {
      return null;
    }
    return this.#groupingIdByView.get(this.activeViewId) ?? null;
  }

  /**
   * The active view's currently NON-DEFAULT filter labels — already-resolved plain text
   * (`resolveText(filter.label ?? property.label, ...)`, D-008), in `view.filters` config order —
   * for `DashboardState`'s (T036) `activeFilters` prop when {@link viewState}'s kind is `noMatch`
   * (FR-015 "names the active filters as the cause"; DashboardState.svelte.test.ts's pinned
   * `noMatch` contract, T029). A filter counts as "non-default" when its CURRENT
   * {@link FilterValue} differs ({@link filterValuesEqual}) from the value
   * {@link initialFilterValue} computes for it from `filter.default` — the SAME default/current
   * comparison `FilterControl`'s own count-badge/history-switch-position logic (T035) is keyed on,
   * so every label named here is a filter whose OWN control also shows a "changed" affordance to
   * the user. Meaningful (and safe to read) at ANY time, not only during `noMatch`. `[]` before
   * {@link load} has settled, for a `noViews` config, or when every filter is still at its default
   * (e.g. the view's own item types simply hold no items at all — the message still reads
   * sensibly with an empty filter list, naming no cause because there is none to name).
   */
  get activeFilters(): readonly string[] {
    const view = this.#activeResolvedView;
    const resolved = this.#resolved;
    const currentState = this.activeFilterState;
    if (view === null || resolved === null || currentState === null) {
      return [];
    }

    const activeLocale = getLocale();
    const labels: string[] = [];

    for (const filter of view.filters) {
      const currentValue = currentState.get(filter.propertyId);
      const defaultValue = initialFilterValue(resolved, filter);
      if (filterValuesEqual(currentValue, defaultValue)) {
        continue;
      }
      const property = resolved.propertiesById.get(filter.propertyId);
      labels.push(
        resolveText(
          filter.label ?? property?.label ?? filter.propertyId,
          activeLocale,
          resolved.defaultInterfaceLocale
        )
      );
    }

    return labels;
  }

  /**
   * The currently-selected {@link DashboardItem} (US3, data-model.md §3.2, research.md D-014;
   * the `loading` branch below is this task's US3 review fix, see the module header
   * "Retain-through-loading") — looks {@link selectedItemUri} up in the ACTIVE view's
   * ALREADY-LOADED populated {@link viewState} data. NO refetch, NO describe call: the item is
   * already in memory (D-014 "reuses data the dashboard already holds"). Searches whichever
   * `ViewData` shape is present (kanban `columns[].items`, table `rows`, unknown-kind `items` —
   * `./types`'s documented "no discriminant tag" design) via {@link findItemByUri}; for kanban, a
   * URI can legitimately appear in more than one column (an item matching several of the view's
   * item types, research.md D-005), so this returns the FIRST match, in column order.
   *
   * While {@link viewState} is `loading` (a filter/grouping edit's uniform refetch), returns the
   * RETAINED {@link #lastResolvedSelectedItem} snapshot instead of falling through to `null` —
   * keeps `ItemDetailPanel` mounted and showing the pre-edit item through the whole round-trip
   * rather than flickering closed mid-refetch. This getter stays PURE — it never itself decides a
   * selection is "gone"; that settle-time presence check is {@link #loadActiveView}'s job
   * ({@link #reconcileSelectionAfterSettle}, run only after `viewState` reaches `ready`), which
   * clears {@link selectedItemUri} outright once the URI is genuinely absent from the settled
   * result. `null` when {@link selectedItemUri} is `null`, {@link viewState} is neither `loading`
   * nor `{status:'ready', kind:'populated'}` (e.g. `error`/`kbEmpty`/`noViews`/`noMatch` — none of
   * which `Dashboard.svelte` ever renders `ItemDetailPanel` alongside anyway), or the URI is absent
   * from a `ready`+`populated` state's own data.
   */
  get selectedItem(): DashboardItem | null {
    const uri = this.selectedItemUri;
    if (uri === null) {
      return null;
    }
    const state = this.viewState;
    if (state.status === 'loading') {
      return this.#lastResolvedSelectedItem;
    }
    if (state.status !== 'ready' || state.kind !== 'populated') {
      return null;
    }
    return findItemByUri(state.data, uri);
  }

  /** The `workspaceId` most recently passed to {@link load} — remembered so
   *  {@link setActiveView}/{@link setFilterValue}/{@link setGroupingId}/{@link #loadActiveView}
   *  (none take a `workspaceId` parameter) can issue requests without the caller re-threading it.
   *  `null` before the first {@link load}. */
  #workspaceId: string | null = null;

  /** The resolved configuration snapshot {@link load} read from `$lib/config` — remembered for
   *  the SAME reason as {@link #workspaceId}. Also doubles as the "has `load` settled past the
   *  mount-time probe (or the `noViews` short-circuit)" guard {@link setActiveView} checks. */
  #resolved: ResolvedConfig | null = null;

  /** Cached mount-time probe result (research.md D-007): once `true`, every
   *  {@link activeViewId} renders `kbEmpty` with no further network round-trip — a
   *  whole-knowledge-base fact, not a per-view one. Reset by every {@link load} call. */
  #kbEmpty = false;

  /**
   * The last successfully-RESOLVED {@link selectedItem} value (US3 review fix, research.md
   * D-014/D-015) — snapshotted by {@link #loadActiveView} the instant before it flips
   * {@link viewState} to `loading`, so {@link selectedItem} can keep returning it through a
   * filter/grouping refetch instead of flickering to `null` mid-load (see that getter's own
   * TSDoc for the full read contract — it reads this field but never writes it). Cleared to
   * `null` by {@link #reconcileSelectionAfterSettle} the moment a settled load proves the
   * selection is genuinely gone, and by {@link load} (a fresh visit retains nothing from the
   * last one). Deliberately a plain field, not `$state`: every write to it happens in the same
   * synchronous step as a `$state` write ({@link viewState} or {@link selectedItemUri}), so
   * reactive consumers of {@link selectedItem} already re-run on schedule without this field
   * needing its own reactivity.
   */
  #lastResolvedSelectedItem: DashboardItem | null = null;

  /**
   * Per-view filter state (data-model.md §3.2 `filterState[viewId]`, research.md D-008/D-015) — a
   * `SvelteMap` (not a plain `Map`) so a `.get(viewId)` read from a template/`$derived` (via
   * {@link activeFilterState}) is tracked reactively once {@link setFilterValue} REPLACES that
   * entry (`svelte/reactivity`'s documented "values are not made deeply reactive": every write
   * here is a wholesale replacement, never an in-place mutation of a previously-stored `Map`).
   * Populated for EVERY `resolved.views` entry at {@link load} ({@link #initializeControlState}),
   * from each view's configured `filter.default`s — never re-initialized by {@link setActiveView}
   * (D-015 "state persists across view switches for the visit"); cleared and rebuilt only by the
   * NEXT {@link load} call (a workspace switch / page re-mount).
   */
  #filterStateByView = new SvelteMap<string, FilterState>();

  /**
   * Per-view active grouping option id (data-model.md §3.2 `groupingId[viewId]`) — same
   * `SvelteMap`-for-reactivity rationale as {@link #filterStateByView}. An entry exists only for a
   * view that declares `columnGrouping` (table/unknown views, and a `columnGrouping`-less kanban
   * view per D-004, never get one) — {@link activeGroupingId} returns `null` when absent.
   * Populated at {@link load} from `columnGrouping.default`; changed only by
   * {@link setGroupingId}, itself guarded there to `columnGrouping.userControl === true`.
   */
  #groupingIdByView = new SvelteMap<string, string>();

  /** Monotonic call sequence guarding {@link load}/{@link setActiveView}/{@link setFilterValue}/
   *  {@link setGroupingId}'s async continuations against a stale/superseded call's late settle
   *  clobbering a newer one — mirrors `AdminContext`'s/`ConfigContext`'s identical `#seq`/
   *  `activationSeq` idiom. Plain field, not reactive state: never read by a consumer, only
   *  compared internally. */
  #seq = 0;

  /** The active view's `ResolvedView`, or `null` before {@link load} has settled past the
   *  mount-time probe (or for a `noViews` config). Shared by every US2 getter/mutator below that
   *  needs the active view's OWN `filters`/`columnGrouping`, not just its id. */
  get #activeResolvedView(): ResolvedView | null {
    if (this.#resolved === null || this.activeViewId === null) {
      return null;
    }
    return this.#resolved.viewsById.get(this.activeViewId) ?? null;
  }

  /**
   * Loads (or reloads) the dashboard for `workspaceId`: resets every per-visit field (D-015 — a
   * workspace switch or page re-mount always starts from configured defaults, including per-view
   * filter/grouping state, the single current item selection (US3 {@link selectedItemUri}), and
   * its retained-through-loading cache ({@link #lastResolvedSelectedItem}, the US3 review fix)),
   * reads the ALREADY-ACTIVE `$lib/config` snapshot (`config.state`,
   * narrowed to `status: 'active'` — the ancestor 004 gate guarantees this holds by the time this
   * page ever mounts, contracts/dashboard-page.md "Route & mounting"; the narrowing check below is
   * a defensive belt, not a reachable branch in practice), then:
   *
   * 1. `resolved.views.length === 0` -> `{status:'ready', kind:'noViews'}` (D-007); no probe, no
   *    pipeline, no per-view control state to seed.
   * 2. Otherwise seeds every view's filter/grouping defaults ({@link #initializeControlState})
   *    and runs the mount-time KB-emptiness probe ({@link probeKnowledgeBase}, D-007).
   *    `activeViewId` becomes `resolved.views[0].id` once the probe settles, either way. Zero
   *    hits -> `{status:'ready', kind:'kbEmpty'}`, cached ({@link #kbEmpty}) so every later
   *    {@link setActiveView}/control edit skips its own network call. Otherwise the first view's
   *    own pipeline runs ({@link #loadActiveView}), already filtered by its configured defaults
   *    (spec US2 acceptance scenario 4 "filters start in those default states" — a behavior
   *    change from US1's unfiltered initial load, since `filterState` did not exist yet then).
   *
   * A probe failure lands `{status:'error', message, retry}` with `retry` re-invoking this SAME
   * `load(workspaceId)` call — a fresh probe too (research.md D-013 "retry re-runs the same
   * pipeline"). A `SessionExpiredError` propagates unchanged (`authFetch`'s own redirect has
   * already fired — mirrors every other api-consuming store in this codebase).
   *
   * Callers (`Dashboard.svelte`, T023) are expected to invoke this from their own `$effect`
   * tracking `shell.current.workspace.id` — mirroring `AdminPage.svelte`'s/
   * `DocumentLibrary.svelte`'s identical `context.load(workspaceId)` wiring for
   * `AdminContext`/`LibraryContext` (see the module header for why this class does not read
   * `$lib/shell` itself).
   */
  async load(workspaceId: string): Promise<void> {
    const seq = ++this.#seq;
    this.#workspaceId = workspaceId;
    this.#resolved = null;
    this.#kbEmpty = false;
    this.activeViewId = null;
    this.viewState = { status: 'loading' };
    this.#filterStateByView.clear();
    this.#groupingIdByView.clear();
    this.selectedItemUri = null;
    this.#lastResolvedSelectedItem = null;

    const configSnapshot = config.state;
    if (configSnapshot.status !== 'active') {
      return; // defensive; unreachable in practice — see this method's own TSDoc
    }
    const resolved = configSnapshot.resolved;

    if (resolved.views.length === 0) {
      this.#resolved = resolved;
      this.viewState = { status: 'ready', kind: 'noViews' };
      return;
    }

    this.#initializeControlState(resolved);

    let hasItems: boolean;
    try {
      hasItems = await probeKnowledgeBase(workspaceId);
    } catch (err) {
      if (err instanceof SessionExpiredError) {
        throw err;
      }
      if (seq !== this.#seq) {
        return; // superseded by a newer load()/setActiveView() while the probe was in flight
      }
      this.viewState = {
        status: 'error',
        message: toErrorMessage(err),
        retry: () => {
          void this.load(workspaceId);
        }
      };
      return;
    }

    if (seq !== this.#seq) {
      return; // superseded while the probe was in flight
    }

    this.#resolved = resolved;
    this.activeViewId = resolved.views[0].id;

    if (!hasItems) {
      this.#kbEmpty = true;
      this.viewState = { status: 'ready', kind: 'kbEmpty' };
      return;
    }

    await this.#loadActiveView(seq);
  }

  /**
   * Seeds {@link #filterStateByView} and {@link #groupingIdByView} for EVERY entry of
   * `resolved.views` (not just the soon-to-be-active one) from each view's configured defaults
   * (data-model.md §3.2, research.md D-008/D-015) — called once per {@link load}, right after
   * confirming `resolved.views` is non-empty. Populating every view up front (rather than lazily
   * per {@link setActiveView}) is what makes "switching views and back preserves it" (D-015)
   * trivially true: every view's control state already exists by the time the user could ever
   * reach it, and nothing here is touched again except by the NEXT {@link load} call.
   */
  #initializeControlState(resolved: ResolvedConfig): void {
    for (const view of resolved.views) {
      this.#filterStateByView.set(view.id, initialFilterState(resolved, view));
      if (view.columnGrouping) {
        this.#groupingIdByView.set(view.id, view.columnGrouping.default);
      }
    }
  }

  /**
   * Switches {@link activeViewId} to `viewId` and re-runs its pipeline (uniform refetch, D-015)
   * — no navigation (contracts/dashboard-page.md "View switcher"). A no-op for the already-active
   * id (ViewSwitcher.svelte.test.ts's own scope note: swallowing a same-id re-click is this
   * store's job, not the tab strip's) and for a click arriving before {@link load} has settled
   * past the mount-time probe ({@link #resolved} still `null`) — both silently ignored rather than
   * erroring or queuing. When the mount-time probe already found the knowledge base empty
   * ({@link #kbEmpty}), the new id re-derives `kbEmpty` with no network call (see
   * {@link #loadActiveView}). The switched-TO view's own filter/grouping state is whatever it was
   * left at earlier in the visit (D-015 "switching views and back preserves it") — this method
   * never touches {@link #filterStateByView}/{@link #groupingIdByView}. It DOES clear
   * {@link selectedItemUri} (US3, data-model.md §3.2) — a genuine view switch is the second of
   * the two documented reset points for the single current selection (the first is {@link load});
   * a selection from the PRIOR view must not leak into the newly-active one, since `ItemDetailPanel`
   * always shows an item of the currently active view.
   */
  setActiveView(viewId: string): void {
    if (this.#resolved === null || viewId === this.activeViewId) {
      return;
    }

    this.activeViewId = viewId;
    this.selectedItemUri = null;
    const seq = ++this.#seq;
    void this.#loadActiveView(seq);
  }

  /**
   * Sets `propertyId`'s filter value for the ACTIVE view and re-runs its pipeline (uniform
   * refetch, research.md D-015) — the direct target for `ViewControls`'/T036's
   * `onFilterChange(propertyId, value)` callback, which is only ever invoked for the
   * currently-mounted (= active) view's own controls. Replaces {@link #filterStateByView}'s entry
   * for the active view with a NEW `Map` (never mutates the previous one in place — see that
   * field's own doc for why). A no-op before {@link load} has populated per-view state, or when
   * `propertyId` names no filter of the active view (defensive; never expected from the
   * FilterControl/ViewControls wiring, which only ever echoes back a `propertyId` it was itself
   * given) — mirrors {@link setActiveView}'s silent-no-op-on-invalid-input posture.
   */
  setFilterValue(propertyId: string, value: FilterValue): void {
    const view = this.#activeResolvedView;
    const currentState = this.activeFilterState;
    if (view === null || currentState === null || this.activeViewId === null) {
      return;
    }
    if (!view.filters.some((filter) => filter.propertyId === propertyId)) {
      return;
    }

    // A throwaway snapshot copy, immediately replaced wholesale into the reactive
    // #filterStateByView below (never itself stored/read again) — hence the plain
    // (non-Svelte) Map.
    // eslint-disable-next-line svelte/prefer-svelte-reactivity
    const nextFilterState = new Map(currentState);
    nextFilterState.set(propertyId, value);
    this.#filterStateByView.set(this.activeViewId, nextFilterState);

    const seq = ++this.#seq;
    void this.#loadActiveView(seq);
  }

  /**
   * Switches the ACTIVE view's grouping option and re-runs its pipeline (uniform refetch,
   * research.md D-015) — the direct target for `ViewControls`'/T036's
   * `onGroupingChange(groupingId)` callback. GUARDED (data-model.md §3.2 "only switchable when
   * `userControl`"): a no-op unless the active view is a kanban view whose
   * `columnGrouping.userControl` is `true` AND `groupingId` names one of its declared
   * `options[].id` — `ViewControls`'s own `showGrouping` gate already keeps this from firing for a
   * view with no runtime-switchable grouping in practice; this guard defends the store's own
   * invariant regardless of caller discipline, mirroring {@link setActiveView}'s
   * silent-no-op-on-invalid-input posture.
   */
  setGroupingId(groupingId: string): void {
    const view = this.#activeResolvedView;
    if (view === null || this.activeViewId === null) {
      return;
    }
    const grouping = view.columnGrouping;
    if (!grouping || grouping.userControl !== true) {
      return;
    }
    if (!grouping.options.some((option) => option.id === groupingId)) {
      return;
    }

    this.#groupingIdByView.set(this.activeViewId, groupingId);

    const seq = ++this.#seq;
    void this.#loadActiveView(seq);
  }

  /**
   * Opens the detail sidebar for `uri` (US3, contracts/dashboard-page.md "Item selection ->
   * detail sidebar") by setting {@link selectedItemUri}. INVARIANT (the US3 SC-004 "restore
   * guarantee", research.md D-014/D-015): this method MUST NEVER read or write
   * {@link activeViewId}, the {@link activeFilterState} / {@link setFilterValue} filter state, or
   * the {@link activeGroupingId} / {@link setGroupingId} grouping state, and it MUST NEVER trigger
   * a refetch or pipeline run (no call to {@link #loadActiveView}) — opening the sidebar changes
   * ONLY the selection (plus, in the one narrow case below, the separate UI-remount signal
   * {@link selectionEpoch}), so the dashboard behind it is always exactly as the user left it.
   *
   * **T052**: when `uri` already equals the CURRENT {@link selectedItemUri} (re-selecting the card
   * that is already the panel's origin), also bumps {@link selectionEpoch} — module header
   * "Same-uri origin reset" has the full rationale; in short, a same-value reassignment to
   * {@link selectedItemUri} below would otherwise notify nothing, silently leaving the panel on
   * whatever related item it was drilled into instead of resetting to this origin (FR-014,
   * spec.md:98 edge case). Left untouched for a genuinely different uri — that case already
   * propagates correctly through {@link selectedItemUri} itself. This method deliberately does
   * NOT try to tell "drilled elsewhere" apart from "already showing this origin, undrilled" before
   * bumping — it CAN'T (no visibility into `ItemDetailPanel`'s own drill-down state) — so the bump,
   * and the remount it forces, fires for both; module header "KNOWN ACCEPTED TRADE-OFF" has the
   * full cost/rationale. Do not add that distinction here without reading it first.
   */
  select(uri: string): void {
    if (uri === this.selectedItemUri) {
      this.selectionEpoch += 1;
    }
    this.selectedItemUri = uri;
  }

  /**
   * Closes the detail sidebar (US3, contracts/dashboard-page.md "closing ... clears only
   * `selectedItemUri` — view, filters, grouping, scroll all persist") by clearing
   * {@link selectedItemUri}. Same INVARIANT as {@link select}: touches {@link selectedItemUri}
   * ALONE, never {@link activeViewId}/{@link activeFilterState}/{@link activeGroupingId}, and
   * never triggers a refetch/pipeline run — this IS the whole of the US3 restore guarantee.
   */
  clearSelection(): void {
    this.selectedItemUri = null;
  }

  /**
   * The per-view pipeline (research.md D-001/D-003/D-005/D-015, contracts/backend-usage.md
   * OP-1/OP-2/OP-3):
   *
   * 1. Compiles the active view's current {@link FilterState} into `status` conditions
   *    ({@link compileStatusConditions}, D-003) and resolves which grouping option is active
   *    ({@link resolveActiveGroupingOption}).
   * 2. Discovers the view's items WITH those conditions ({@link fetchViewItems}) — IN PARALLEL
   *    with the related-structure fetch ({@link fetchRelatedStructure}, always UNFILTERED) when,
   *    and only when, the active grouping is `byRelatedItemType` (D-015 "fetched only when that
   *    grouping is active").
   * 3. Batch-describes the UNION of view-item + related-item URIs ({@link describeResources}) —
   *    IN PARALLEL with `direct-paths` ({@link fetchDirectPaths}) over that SAME union, again only
   *    when byRelatedItemType is active.
   * 4. Joins hits+described into `DashboardItem[]` ({@link assembleDashboardItems},
   *    decisions-log.md "T017") — once for the view's OWN items, and, when fetched, once more for
   *    the related items (their `.name` supplies each related-item column's title, D-011).
   * 5. Applies the dateRange residue ({@link applyDateRangeFilters}, D-003/D-006) to the view's
   *    OWN items only — NEVER to the related items (D-005 "visibility over hiding").
   * 6. Empty result after ALL of the above -> `{status:'ready', kind:'noMatch'}` (FR-015,
   *    D-007) — the probe already proved the KB itself is non-empty, so an empty result here is a
   *    FILTER outcome, not a knowledge-base one. {@link activeFilters} names the cause separately.
   *    {@link #reconcileSelectionAfterSettle} runs here too (`data: null`) — see point 8.
   * 7. Otherwise builds {@link buildViewData}'s config-to-structural-spec translation + the
   *    `derive.ts` call for the view's `viewKind`, with `truncated` = OR of every fetched
   *    response's own truncation signal (discovery, related-structure, direct-paths, D-012).
   * 8. Either `ready` outcome above ends with {@link #reconcileSelectionAfterSettle} (US3 review
   *    fix) — clears a still-active {@link selectedItemUri} that fell out of the settled result,
   *    so `ItemDetailPanel` unmounts cleanly instead of lingering on stale data; a still-present
   *    selection, or no active selection at all, is left untouched.
   *
   * Sets {@link viewState} to `loading` first (unless {@link #kbEmpty} short-circuits straight to
   * the cached `kbEmpty` ready state) — snapshotting {@link #lastResolvedSelectedItem} the instant
   * before that flip (US3 review fix, module header "Retain-through-loading") so
   * {@link selectedItem} keeps returning it for the whole round-trip — then `ready`/
   * `populated`|`noMatch` on success, or `error` (a truthful message + a `retry` re-running just
   * THIS view's pipeline) on any request failure (D-013 "any request fails fails the whole view
   * load — no partial board"). A `SessionExpiredError` propagates unchanged.
   *
   * Guarded by `seq`, captured by the caller ({@link load}, {@link setActiveView},
   * {@link setFilterValue}, or {@link setGroupingId}) at the moment it decided to run this — a
   * later call superseding this one while a request is in flight makes this a no-op once that
   * request settles (mirrors `AdminContext`'s identical per-call `seq` capture).
   */
  async #loadActiveView(seq: number): Promise<void> {
    const workspaceId = this.#workspaceId;
    const resolved = this.#resolved;
    const viewId = this.activeViewId;
    if (workspaceId === null || resolved === null || viewId === null) {
      return; // defensive; unreachable — only ever called once load() has set all three
    }

    if (this.#kbEmpty) {
      this.viewState = { status: 'ready', kind: 'kbEmpty' };
      return;
    }

    const view = resolved.viewsById.get(viewId);
    if (!view) {
      return; // defensive; unreachable — viewId always comes from resolved.views itself
    }

    // Defensive fallback only — #initializeControlState always seeds an entry for every
    // resolved.views id before #loadActiveView can ever run for it; never itself mutated.
    // eslint-disable-next-line svelte/prefer-svelte-reactivity
    const filterState = this.#filterStateByView.get(viewId) ?? new Map();
    const groupingId = this.#groupingIdByView.get(viewId) ?? null;
    const groupingOption = resolveActiveGroupingOption(view, groupingId);
    const relatedGroupingOption =
      groupingOption?.mode === 'byRelatedItemType' ? groupingOption : null;

    // US3 review fix: snapshot whatever `selectedItem` CURRENTLY resolves to — a plain read of
    // that public getter, never a mutation from inside it — before flipping to `loading` below,
    // so it can keep returning this same value for the whole refetch round-trip instead of
    // flickering to `null` (see #lastResolvedSelectedItem's own doc + the module header
    // "Retain-through-loading").
    this.#lastResolvedSelectedItem = this.selectedItem;
    this.viewState = { status: 'loading' };

    try {
      const activeLocale = getLocale();
      const statusConditions = compileStatusConditions(
        filterState,
        buildFilterCompilationView(resolved, view)
      );

      const [discovery, relatedDiscovery] = await Promise.all([
        fetchViewItems(workspaceId, view.itemTypes, statusConditions),
        relatedGroupingOption
          ? fetchRelatedStructure(
              workspaceId,
              relatedGroupingOption.relatedItemTypeId ?? ''
            )
          : Promise.resolve<ViewItemDiscovery | null>(null)
      ]);

      const viewItemUris = uniqueUris(discovery.hits.map((hit) => hit.uri));
      const relatedItemUris = relatedDiscovery
        ? uniqueUris(relatedDiscovery.hits.map((hit) => hit.uri))
        : [];
      const describedUris = uniqueUris([...viewItemUris, ...relatedItemUris]);

      const [described, edges] = await Promise.all([
        describeResources(workspaceId, describedUris, activeLocale),
        relatedGroupingOption
          ? fetchDirectPaths(workspaceId, describedUris)
          : Promise.resolve<ParsedDirectPath[]>([])
      ]);

      if (seq !== this.#seq) {
        return; // superseded while any of the above was in flight
      }

      const items = assembleDashboardItems(discovery.hits, described);
      const relatedItems = relatedDiscovery
        ? assembleDashboardItems(relatedDiscovery.hits, described)
        : [];

      const filteredItems = applyDateRangeFilters(
        items,
        resolved,
        view,
        filterState,
        activeLocale
      );

      if (filteredItems.length === 0) {
        this.viewState = { status: 'ready', kind: 'noMatch' };
        this.#reconcileSelectionAfterSettle(null);
        return;
      }

      const truncated =
        discovery.truncated ||
        (relatedDiscovery?.truncated ?? false) ||
        edges.length === EDGE_LIMIT;

      const data = buildViewData(
        resolved,
        view,
        filteredItems,
        truncated,
        activeLocale,
        groupingId,
        relatedGroupingOption ? { items: relatedItems, edges } : null
      );
      this.viewState = { status: 'ready', kind: 'populated', data };
      this.#reconcileSelectionAfterSettle(data);
    } catch (err) {
      if (err instanceof SessionExpiredError) {
        throw err;
      }
      if (seq !== this.#seq) {
        return;
      }
      this.viewState = {
        status: 'error',
        message: toErrorMessage(err),
        retry: () => {
          const retrySeq = ++this.#seq;
          void this.#loadActiveView(retrySeq);
        }
      };
    }
  }

  /**
   * The US3 "settle-time presence" rule (this task's review fix; research.md D-014/D-015): once
   * {@link #loadActiveView} settles {@link viewState} to `ready`, a still-active
   * {@link selectedItemUri} that is no longer present in the settled result is cleared here —
   * DELIBERATELY as a pipeline step, never as a side effect inside the pure {@link selectedItem}
   * getter. `data === null` (the `noMatch` settle — no item set survived at all) clears
   * unconditionally whenever a selection is active, since there is nothing left it could still be
   * present in. A `populated` settle looks the given `data` up via {@link findItemByUri}: present
   * -> both {@link selectedItemUri} and the retained {@link #lastResolvedSelectedItem} are left
   * untouched (`selectedItem` goes back to reading the fresh `data` live on the very next read,
   * refreshed); absent -> cleared exactly like the `noMatch` case, so `ItemDetailPanel` unmounts
   * once, cleanly, instead of showing stale data for an item that fell out of the result. A no-op
   * whenever no selection is active.
   */
  #reconcileSelectionAfterSettle(data: ViewData | null): void {
    if (this.selectedItemUri === null) {
      return;
    }
    if (data === null || findItemByUri(data, this.selectedItemUri) === null) {
      this.selectedItemUri = null;
      this.#lastResolvedSelectedItem = null;
    }
  }
}
