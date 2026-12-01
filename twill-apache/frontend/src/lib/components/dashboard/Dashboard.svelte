<script lang="ts">
  /**
   * Dashboard — the workspace home body (feature 005-knowledge-base-dashboard, T023; extended by
   * T036 for the US2 controls row + the `noMatch` state; contracts/dashboard-page.md "Route &
   * mounting" + view-body dispatch; data-model.md §4). Mounted BARE (`<Dashboard />`, no props —
   * T024) by `src/routes/(app)/w/[workspaceId]/+page.svelte`, mirroring `AdminPage.svelte`'s
   * "reads `shell.current.workspace.id` itself" convention
   * (`$lib/components/admin/AdminPage.svelte`) rather than `DocumentLibrary.svelte`'s
   * prop-threaded `workspaceId`: contracts/dashboard-page.md's "Route & mounting" names no
   * route-level prop, and this task's own delta pins the effect as
   * `context.load(shell.current.workspace.id)`.
   *
   * Owns a per-mount `DashboardContext` (`$lib/dashboard`, T018) and an INDEPENDENT `$derived`
   * read of the active `ResolvedConfig` (`$lib/config`) for every prop this component and its
   * children need to RENDER (`cfg`/`view`/`cardLayout`/`columns`). `DashboardContext` keeps its
   * own resolved-config snapshot PRIVATE (see that module's header) by design — the store's job
   * is the load pipeline, not exposing a second, potentially-stale config accessor alongside
   * `$lib/config`'s own singleton.
   *
   * STATE DISPATCH (contracts/dashboard-page.md "States"; data-model.md §4). "Terminal
   * non-populated" states replace the switcher + body ENTIRELY (never a mixed render —
   * e2e/dashboard.e2e.ts's own kbEmpty block asserts `view-switcher`/`kanban-view` both absent):
   * - `error` | `kbEmpty` | `noViews` -> `DashboardState` ALONE.
   * - otherwise (`loading`, `populated`, or `noMatch`) -> the switcher AND `ViewControls` stay
   *   mounted ("controls stay interactive-looking but inert" per the States table) + a body that
   *   is EITHER a loading skeleton, the active view's real body (dispatched by `viewKind(view)`
   *   and confirmed structurally by which key `ViewData` itself carries — `columns` / `rows` /
   *   `items`, that type's own "no discriminant tag" design, `$lib/dashboard` `types.ts`), or
   *   (T036) `DashboardState kind="noMatch"`. Before `context.activeViewId` is known (the
   *   mount-time probe, D-007, still in flight), the switcher pre-selects `resolved.views[0].id`
   *   — the exact id `DashboardContext.load` is about to assign once the probe settles (never a
   *   second source of truth once the store HAS an opinion: `context.activeViewId` wins the
   *   instant it is non-null).
   * - `noMatch` (FR-015, T036): the mount-time probe already proved the knowledge base non-empty
   *   — an empty post-filter/post-grouping result is the ACTIVE VIEW's own outcome, not a
   *   whole-dashboard fact (contracts/dashboard-page.md States table: "per-view message"), so it
   *   replaces only the view BODY, exactly where a populated/loading body would render — the
   *   switcher and `ViewControls` stay mounted and interactive so the user can pick another view
   *   or change the very filters named as the cause (`context.activeFilters`). Confirmed by
   *   e2e/dashboard.e2e.ts's own US2 States block (`view-switcher` visible, `kanban-view` absent
   *   while `dashboard-state` shows `data-kind="noMatch"`).
   * - `data.truncated` (D-012) is ADDITIVE — the truncation notice renders ALONGSIDE the
   *   populated body, never replacing it. It is wrapped in a plain (non-flex) slot so
   *   `DashboardState`'s own `flex: 1` (sized for its OTHER, whole-body kinds) does not fight
   *   `.dashboard-body` for the remaining height.
   *
   * CONTROLS ROW (US2, T036): `ViewControls` (grouping segmented control + per-view filter
   * switches, contracts/dashboard-page.md "Controls row") mounts between the switcher and the
   * body, for EVERY active view unconditionally — it self-gates on the view's own
   * `columnGrouping`/`filters`, so a table/unknown view, or a grouping-less/filter-less kanban
   * view, simply renders no controls. `groupingId`/`filterState` read
   * `context.activeGroupingId`/`.activeFilterState`, defensively coalesced (`?? ''` / `?? new
   * Map()`) for the brief window in which `activeView` already resolves via the switcher's own
   * pre-selection above but `context.load` has not yet populated per-view control state.
   *
   * SELECTION (US3, T043; container swapped to `ItemDetailPanel` by 006 T023, D-006/D-013;
   * re-hosted onto `.dashboard` itself by 006 T047 — see that CSS rule's own comment): mounts as a
   * DIRECT CHILD of `.dashboard`, a sibling immediately AFTER `.dashboard-body` rather than nested
   * inside it, so its own absolutely-positioned root spans the WHOLE content root vertically
   * (switcher + controls row + body together, design-notes.md "Container" verified rect
   * `y:56 h:744`) instead of only the narrower `.dashboard-body` pane beneath them. This DOM
   * placement is NOT a cosmetic convenience: because the panel's root is `position: absolute`, its
   * nesting SELECTS its containing block and therefore its height — nesting inside
   * `.dashboard-body` is exactly what produced the pre-T047 geometry defect (a panel bounded to
   * the narrower body pane instead of the full content root; see `ItemDetailPanel.svelte`'s own
   * header "LAYOUT PRECONDITION" and decisions-log.md's 2026-07-18 Phase 7 convergence entry).
   * Separately — and this part IS still true — because that same root is absolutely positioned,
   * the panel never participates in `.dashboard`'s flex layout or reflows the switcher/controls/
   * body beside it (FR-002/SC-001 no-reflow; see `ItemDetailPanel.svelte`'s own header
   * "CONTAINER"). Gated on {@link selectedItem} (a
   * `$derived` projection of `context.selectedItem`, reused here only for the mount gate —
   * `ItemDetailPanel` fetches its own item by uri, so this component no longer also reads
   * `selectedItem` to build a prop from it, unlike the interim `DetailSidebar` it replaces), NOT
   * `context.selectedItemUri`: `context.selectedItem` is already `null` whenever the active view
   * isn't `{status:'ready', kind:'populated'}` OR the selected uri fell out of the current set
   * (that getter's own documented behavior, `context.svelte.ts`), so a control edit that narrows
   * the selection away gracefully auto-closes the panel with no extra handling here. `onClose`
   * calls `context.clearSelection()` alone — never touches view/filter/grouping state (D-015
   * restore guarantee, enforced by the store, not here). `KanbanView`/`TableView` both receive
   * `selectedItemUri`/`onSelect` pass-through (`KanbanView` threads them further through
   * `KanbanColumn` to each `ItemCard`, which computes its own per-card `selected` boolean).
   *
   * **Same-card origin reset (T052)**: the mount below is additionally wrapped in
   * `{#key context.selectionEpoch}` — `DashboardContext.selectionEpoch`'s own doc has the full
   * mechanism rationale. In short: re-selecting the dashboard card that is ALREADY the panel's
   * origin while the panel itself is drilled into a related item must still reset the panel to
   * that card's item with the drill-down history discarded (FR-014, spec.md:98 edge case), but
   * the `itemUri` prop's own VALUE cannot change to signal that (it already is, and remains, that
   * card's uri), and this component may never widen `ItemDetailPanel`'s frozen 3-prop seam
   * (D-013) to carry a 4th "reset" signal instead. `DashboardContext.select` bumps
   * `selectionEpoch` for exactly that one case (a genuinely different uri is excluded — it
   * already propagates through the `itemUri` prop itself, above), so the `{#key}` forces Svelte
   * to destroy and recreate `ItemDetailPanel` — a fresh mount whose effects run unconditionally
   * regardless of whether `itemUri`'s own value "changed", which is what resets the panel's own
   * drill-down stack (`$lib/item-detail`'s `ItemDetailContext.mount()` always resets its back
   * stack, cache hit or not).
   *
   * KNOWN ACCEPTED TRADE-OFF (documented 2026-07-19, review): `context.svelte.ts`'s own module
   * header "KNOWN ACCEPTED TRADE-OFF" has the full rationale — `selectionEpoch` cannot tell "the
   * panel is drilled elsewhere" (needs this reset) apart from "the panel already shows this exact
   * origin, undrilled" (a no-op for the user), because `DashboardContext` has no visibility into
   * `ItemDetailPanel`'s own drill-down state and the frozen seam (D-013) has no "reset in place"
   * signal to carry that distinction down instead. So re-clicking an already-selected, UNDRILLED
   * card ALSO pays this `{#key}`'s full destroy/recreate cost — a discarded describe cache and 3
   * re-fetched requests — for what looks like nothing happening. Deliberate, not a defect; FR-014
   * is still met either way.
   */
  import { config, viewKind } from '$lib/config';
  import { DashboardContext } from '$lib/dashboard';
  import type { FilterValue } from '$lib/dashboard';
  import { m } from '$lib/paraglide/messages';
  import { shell } from '$lib/shell';
  import ItemDetailPanel from '$lib/components/item-detail/ItemDetailPanel.svelte';
  import DashboardState from './DashboardState.svelte';
  import KanbanView from './KanbanView.svelte';
  import TableView from './TableView.svelte';
  import UnknownView from './UnknownView.svelte';
  import ViewControls from './ViewControls.svelte';
  import ViewSwitcher from './ViewSwitcher.svelte';

  const context = new DashboardContext();

  /** The active workspace id (`$lib/shell`), or `null` before the shell settles — mirrors
   *  `AdminPage.svelte`'s identical defensive `shell.current?.workspace.id ?? null` read (this
   *  component only ever mounts once the ancestor layout's own gates have already settled, but
   *  every other consumer in this codebase guards the same way rather than asserting non-null). */
  const workspaceId = $derived(shell.current?.workspace.id ?? null);

  /** The active `ResolvedConfig`, read independently of `context`'s own private snapshot (see
   *  the component header) — `null` only in the defensive window outside the
   *  `config.state.status === 'active'` gate this component is only ever mounted behind (the
   *  ancestor layout, and — once T024 lands — the route itself). */
  const resolved = $derived(
    config.state.status === 'active' ? config.state.resolved : null
  );

  // (Re)loads whenever the workspace id or the active config changes (this task's delta 2) — a
  // fresh `config.state` reference (e.g. a re-activation of the SAME workspace) re-runs the
  // pipeline exactly as a genuine workspace switch does, so the dashboard never renders a stale
  // config's views against a newer resolved snapshot. Mirrors AdminPage.svelte's/
  // DocumentLibrary.svelte's identical `context.load(id)` effect idiom; `$derived` (not another
  // effect) is used everywhere else in this file for pure view/state projections.
  $effect(() => {
    const id = workspaceId;
    const cfg = resolved;
    if (id === null || cfg === null) {
      return;
    }

    context.load(id).catch(() => {
      // SessionExpiredError: authFetch already redirected to sign-in; every other rejection is
      // already surfaced via context.viewState (status: 'error'), so this catch exists solely to
      // prevent an unhandled promise rejection (mirrors AdminPage.svelte/DocumentLibrary.svelte).
    });
  });

  /** `context.activeViewId` once the store has one, else the first configured view — see the
   *  component header "the switcher pre-selects `resolved.views[0].id`". `null` only when there
   *  is genuinely no view to select (still loading with no views known yet — never reached once
   *  `resolved.views` is non-empty, since `resolved` is checked below). */
  const activeViewId = $derived(
    context.activeViewId ??
      (resolved !== null && resolved.views.length > 0
        ? resolved.views[0].id
        : null)
  );

  /** The active view's own `ResolvedView` — pure projection, `$derived` not `$effect` (this
   *  task's delta 2). `null` before `resolved`/`activeViewId` are both known, or (defensive;
   *  never expected of a valid store) for an id that doesn't resolve. */
  const activeView = $derived(
    resolved !== null && activeViewId !== null
      ? (resolved.viewsById.get(activeViewId) ?? null)
      : null
  );

  /** `ViewControls`'s `groupingId` prop — {@link DashboardContext.activeGroupingId} coalesced
   *  `null -> ''` (component header "CONTROLS ROW"; that getter's own documented convention).
   *  Meaningful only once `ViewControls` actually renders a grouping control (it self-gates on
   *  `activeView.columnGrouping`); inert otherwise. */
  const controlsGroupingId = $derived(context.activeGroupingId ?? '');

  /** `ViewControls`'s (and, through it, every `FilterControl`'s) `filterState` prop —
   *  {@link DashboardContext.activeFilterState} coalesced `null -> new Map()` for the brief
   *  pre-`load`-settle window in which `activeView` already resolves (the switcher's own
   *  defensive pre-selection, above) but per-view control state does not yet exist —
   *  `FilterControl`'s own defensive `undefined`-value handling renders a safe per-control
   *  default for every entry in that window regardless. */
  const controlsFilterState = $derived(
    context.activeFilterState ?? new Map<string, FilterValue>()
  );

  /** The currently-selected {@link DashboardItem} (US3, T043) — a `$derived` read of
   *  {@link DashboardContext.selectedItem}, used ONLY to gate `ItemDetailPanel`'s mount
   *  (`selectedItem !== null`). Unlike the interim `DetailSidebar` this replaced (006 T023,
   *  D-006/D-013), `ItemDetailPanel` fetches its own item by uri (the frozen seam,
   *  contracts/item-detail-panel.md "Module & mounting"), so this value no longer also supplies a
   *  content prop — it is read purely for `context.selectedItem`'s narrower-than-`selectedItemUri`
   *  gating behavior (see {@link detailPanelItemUri} below). */
  const selectedItem = $derived(context.selectedItem);

  /** `ItemDetailPanel`'s `itemUri` prop (US3, T043; the frozen seam
   *  `{ workspaceId, itemUri, onClose }`, contracts/item-detail-panel.md) —
   *  {@link DashboardContext.selectedItemUri} coalesced `null -> ''` (mirrors
   *  `controlsGroupingId`'s identical getter-coalescing convention above). `ItemDetailPanel` only
   *  ever mounts once {@link selectedItem} is non-null, at which point `context.selectedItemUri`
   *  is never actually `null` in practice — `''` is a defensive placeholder only. */
  const detailPanelItemUri = $derived(context.selectedItemUri ?? '');
</script>

{#if resolved !== null}
  {@const state = context.viewState}
  <div class="dashboard" data-testid="dashboard">
    {#if state.status === 'error'}
      <DashboardState kind="error" onRetry={state.retry} />
    {:else if state.status === 'ready' && state.kind === 'kbEmpty'}
      <DashboardState kind="kbEmpty" workspaceId={workspaceId ?? ''} />
    {:else if state.status === 'ready' && state.kind === 'noViews'}
      <DashboardState kind="noViews" />
    {:else if activeView !== null}
      <ViewSwitcher
        cfg={resolved}
        activeViewId={activeView.id}
        onSelect={(viewId) => context.setActiveView(viewId)}
      />

      <ViewControls
        cfg={resolved}
        view={activeView}
        groupingId={controlsGroupingId}
        filterState={controlsFilterState}
        onGroupingChange={(groupingId) => context.setGroupingId(groupingId)}
        onFilterChange={(propertyId, value) =>
          context.setFilterValue(propertyId, value)}
      />

      {#if state.status === 'ready' && state.kind === 'populated' && state.data.truncated}
        <div class="truncation-slot">
          <DashboardState kind="truncation" />
        </div>
      {/if}

      <!-- role="tabpanel" + aria-labelledby complete the tablist/tabpanel relationship
           ViewSwitcher's tabs set up (stable id="view-tab-{id}" per tab, ViewSwitcher.svelte
           header). -->
      <div
        class="dashboard-body"
        role="tabpanel"
        aria-labelledby={`view-tab-${activeView.id}`}
      >
        {#if state.status === 'ready' && state.kind === 'populated'}
          {@const data = state.data}
          {#if viewKind(activeView) === 'kanbanColumns' && 'columns' in data}
            <KanbanView
              columns={data.columns}
              cfg={resolved}
              cardLayout={activeView.cardLayout ?? null}
              selectedItemUri={context.selectedItemUri}
              onSelect={(uri) => context.select(uri)}
            />
          {:else if viewKind(activeView) === 'table' && 'rows' in data}
            <TableView
              cfg={resolved}
              columns={activeView.columns ?? []}
              rows={data.rows}
              selectedItemUri={context.selectedItemUri}
              onSelect={(uri) => context.select(uri)}
            />
          {:else if 'items' in data}
            <UnknownView cfg={resolved} view={activeView} items={data.items} />
          {/if}
        {:else if state.status === 'ready' && state.kind === 'noMatch'}
          <DashboardState
            kind="noMatch"
            activeFilters={context.activeFilters}
          />
        {:else}
          <div
            class="dashboard-skeleton"
            data-testid="dashboard-loading"
            aria-hidden="true"
          >
            <span class="skeleton-block"></span>
            <span class="skeleton-block"></span>
            <span class="skeleton-block"></span>
          </div>
          <p class="sr-only" role="status">{m.dashboard_loading()}</p>
        {/if}
      </div>

      {#if selectedItem !== null}
        <!-- Same-card origin reset (T052) — component header above has the mechanism + the
             KNOWN ACCEPTED TRADE-OFF this key forces on an already-selected, undrilled re-click
             too (a full ItemDetailPanel remount for what is otherwise a no-op). -->
        {#key context.selectionEpoch}
          <ItemDetailPanel
            workspaceId={workspaceId ?? ''}
            itemUri={detailPanelItemUri}
            onClose={() => context.clearSelection()}
          />
        {/key}
      {/if}
    {/if}
  </div>
{/if}

<style>
  .dashboard {
    display: flex;
    flex-direction: column;
    height: 100%;
    min-height: 0;
    /* Establishes the positioned containing block ItemDetailPanel's absolutely-positioned root
       requires (ItemDetailPanel.svelte's own header "CONTAINER") — hosted HERE (006 T047), not on
       `.dashboard-body` below, so the panel spans this WHOLE content root vertically (switcher +
       controls row + body together) rather than only the narrower `.dashboard-body` pane beneath
       them (FR-002; design-notes.md "Container" verified rect `y:56 h:744` — the panel's top edge
       starts level with the switcher, immediately below the page TopBar, which stays uncovered).
       An absolutely positioned child is removed from normal flow, so this never participates in
       `.dashboard`'s own flex layout or reflows the switcher/controls/body beside it
       (FR-002/SC-001 no-reflow guarantee). */
    position: relative;
  }

  .truncation-slot {
    /* Deliberately NOT display:flex — neutralizes DashboardState's own `.dashboard-state {
       flex: 1 }` rule (meant for its OTHER, whole-body kinds), so the truncation notice renders
       at its natural banner height instead of competing with .dashboard-body for the remaining
       vertical space (component header "data.truncated ... ADDITIVE"). */
    flex-shrink: 0;
  }

  .dashboard-body {
    display: flex;
    flex: 1;
    min-height: 0;
  }

  .dashboard-skeleton {
    display: flex;
    flex: 1;
    min-height: 0;
    gap: 0.875rem; /* 14px — echoes the kanban row's own inner gap, design-notes "Kanban body" */
    padding: 1.125rem; /* 18px — echoes kanban/table body padding */
  }

  .skeleton-block {
    flex: 1;
    max-width: 16.75rem; /* 268px — kanban column width, tokens.md */
    min-height: 8rem;
    border: 1px solid var(--color-border-soft);
    border-radius: var(--radius-surface);
    background: var(--color-surface-alt);
    animation: dashboard-skeleton-pulse 1.4s ease-in-out infinite;
  }

  .skeleton-block:nth-child(2) {
    animation-delay: 0.15s;
  }

  .skeleton-block:nth-child(3) {
    animation-delay: 0.3s;
  }

  @keyframes dashboard-skeleton-pulse {
    0%,
    100% {
      opacity: 0.6;
    }
    50% {
      opacity: 1;
    }
  }

  @media (prefers-reduced-motion: reduce) {
    .skeleton-block {
      animation: none;
    }
  }
</style>
