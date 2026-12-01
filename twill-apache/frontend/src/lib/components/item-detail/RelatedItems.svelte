<script lang="ts">
  /**
   * RelatedItems — the item-detail panel's "Related items" section (feature 006-item-detail-sidebar,
   * T043; design-notes.md "Panel anatomy" #7 "Related items section"; contracts/item-detail-panel.md
   * "Related items (FR-012, FR-013, D-009, D-010, D-018, D-020)"). EXTENDED by openspec change
   * `related-items-filter-and-lazy-load` (Task 10, `.superpowers/sdd/plan/task-10-brief.md`) with
   * the section's SHELL: the header's type-filter pill, the active-type chip row, the footer
   * (`{shown} of {loaded}`, load-more, growth-failure retry, the at-ceiling notice), the two
   * distinct empty messages, and the scroll sentinel. Mounted by `ItemDetailPanel.svelte`'s
   * `ready` branch, fed `context.related` (`$lib/item-detail`'s `RelatedItemsState`) DIRECTLY —
   * this component owns ALL FOUR of that state's own branches (`loading` / `ready` / `empty` /
   * `error`) itself, since the related slot is a SECONDARY, independently-async concern with no
   * other natural home for its own loading/error presentation (data-model.md §4).
   *
   * ORDERING (D-009): renders `relatedState.items` in EXACTLY the order the server returned them —
   * NEVER re-sorted client-side. Rows are keyed by `item.uri` (`{#each relatedState.items as item
   * (item.uri)}`)
   * so a growth swap (design.md D3 — a fresh request REPLACES the displayed window, there is no
   * offset/delta the wire offers) reuses surviving rows' own DOM and the member's scroll position
   * holds, rather than a blanket re-render.
   *
   * SECTION COMPOSITION (Task 10): a header row (heading + Task 9's `RelatedTypeFilter` pill, the
   * `ready` variant ONLY — see "PILL VS. CHIPS" below), Task 10's own `RelatedTypeChips` row
   * (`ready` AND `empty`, self-guarding on `selection !== null`), the row list, the
   * `IntersectionObserver` sentinel, and the footer (status line + load-more/ceiling/growth-error).
   * `RelatedTypeFilter`/`RelatedTypeChips` are pure, controlled leaves — every edit reaches this
   * component as `onFilterChange`, which threads straight through to the `onFilterChange` PROP
   * (design.md D12: actions reach this component as props, wired by `ItemDetailPanel` to
   * `context.setRelatedTypes`; `retry` is the one exception, staying embedded in the state).
   *
   * PILL VS. CHIPS — why the pill is `ready`-only but the chips are not: `RelatedTypeFilter` needs
   * `options`/`counts`/`exact`, all derived from `relatedState.baseline` (`related-window.ts`'s
   * `typeOptions`/`typeCounts`/`countsAreExact`) — and `{status:'empty', selection}` carries NO
   * `baseline` field at all (data-model.md §4, Task 6/7's widened `RelatedItemsState`: `empty`
   * carries only `selection`). There is therefore no data to hand the pill while empty, so it is
   * simply not mounted there; `RelatedTypeChips` needs only `selection`, which BOTH `ready` and
   * `empty` carry, so it mounts in both — and, together with the filtered-empty message's own
   * dedicated clear action, is what satisfies FR-028's "MUST offer to clear the filter" for a
   * filtered item with zero matches.
   *
   * HEADER LAYOUT: the heading occupies its own first row and the compact controls occupy the
   * second, matching the design reference. Popup placement is viewport-aware and independent of
   * this section's layout.
   *
   * FOOTER STATUS (FR-018 through FR-022, FR-026): `[data-testid="related-footer-status"]` is the
   * section's `aria-live="polite"` region, carrying (in priority order) the loading-more cue
   * (`relatedState.growth.status === 'loading'`), the at-ceiling notice (`relatedState.truncated &&
   * !canGrow(relatedState)`), or the `{shown} of {loaded}` text — `shown` =
   * `relatedState.items.length` (the currently DISPLAYED, possibly server-filtered count),
   * `loaded` = `relatedState.baseline.items.length` (the size of the UNFILTERED pool now known —
   * window-scoped, not a true total, D6), rendered ONLY once `relatedState.baseline.status ===
   * 'ready'` AND `shown <= loaded` (task-10-brief.md Step 4; final-review finding 2 added the
   * second condition). `context.svelte.ts`'s `growRelated()` keeps this pair coherent for free
   * whenever `relatedState.selection` is `null` (unfiltered): its own response already IS a valid
   * unfiltered baseline at the new limit, so it is adopted as the new baseline rather than left
   * behind stale — see that method's own docblock. WHILE FILTERED, though, growth has no such free
   * source (it only ever fetches the filtered SUBSET at the grown limit, never the unfiltered pool
   * at that same limit), so `loaded` can still lag behind a `shown` that has since grown past it —
   * this second condition is this rendering layer's own backstop for exactly that residual case:
   * an internally-impossible "50 of 25" count is worse than none, so the line is suppressed
   * entirely (falling back to the SAME blank rendering as the pre-baseline-fetched `idle` case)
   * rather than printed. This mirrors every other "best-known, not perfect" count in this design
   * (D6) — the footer states what it truthfully knows, and stays silent rather than guess.
   *
   * The plain `[data-testid="related-load-more"]` `<button>` renders whenever
   * `canGrow(relatedState)` — FR-018's own condition, independent of `growth.status` — and is
   * `disabled` (never hidden) while a step is already in flight, purely to discourage a literal
   * double-click; the state layer's own `growRelated()` re-entrancy guard
   * (`related-items-filter-and-lazy-load` Task 6) already makes a duplicate click harmless either
   * way. The `IntersectionObserver` sentinel activates the SAME `onLoadMore` callback the button
   * does (design.md D5, FR-019) — never a separate path — and only WHILE `canGrow(relatedState)`;
   * the effect's own returned cleanup disconnects
   * it both on unmount and on every re-run where growth has become impossible (a settled grow step
   * that reached the ceiling, or one that came back short).
   *
   * Header/rows/loading/error/empty(unfiltered) behavior below is otherwise UNCHANGED from feature
   * 006 (T043) / T054 (Phase 8's error-state convergence) — see those sections' own inline
   * comments for their own provenance.
   *
   * Props:
   * - `state`: the WHOLE `RelatedItemsState` (`$lib/item-detail`) — `context.related`, verbatim.
   * - `cfg`: the active `ResolvedConfig` (narrowed to `status: 'active'`) — threaded to every row
   *   and to the pill/chips.
   * - `locale`: the active interface locale, injected — threaded to every row and to the
   *   pill/chips (mirrors `NotesSection`'s identical injected-locale convention).
   * - `onSelect`: threaded to every row's own `onSelect` prop (drill-down, FR-013); the caller
   *   (`ItemDetailPanel.svelte`) wires `(uri) => context.select(uri)`.
   * - `onFilterChange`: fired with the new selection by BOTH the pill and the chip row; the caller
   *   wires `(next) => context.setRelatedTypes(next)`.
   * - `onLoadMore`: fired by the load-more button AND the sentinel; the caller wires
   *   `() => context.growRelated()`.
   * - `onFilterOpen`: threaded straight down as `RelatedTypeFilter`'s own `onOpen` — fires the
   *   FIRST time the dropdown opens, so the caller's `() => context.loadRelatedBaseline()` fetches
   *   the baseline lazily rather than at mount (design.md D2). CONTROLLER RULING R3 (this task's
   *   dispatch prompt): the brief's own Interfaces block names this seam but never adds it to the
   *   prop list — impossible as written, since `RelatedTypeFilter` (which owns `onOpen`) is
   *   mounted INSIDE this component, not reachable by `ItemDetailPanel` directly. Resolved by
   *   adding this as a genuine seventh prop rather than trying to satisfy the brief's literal
   *   (impossible) wiring.
   */
  import type { ResolvedConfig } from '$lib/config';
  import type { RelatedItemsState } from '$lib/item-detail';
  import {
    canGrow,
    countsAreExact,
    typeCounts,
    typeOptions
  } from '$lib/item-detail';
  import { m } from '$lib/paraglide/messages';

  import RelatedItemRow from './RelatedItemRow.svelte';
  import RelatedTypeChips from './RelatedTypeChips.svelte';
  import RelatedTypeFilter from './RelatedTypeFilter.svelte';

  let {
    state: relatedState,
    cfg,
    locale,
    onSelect,
    onFilterChange,
    onLoadMore,
    onFilterOpen
  }: {
    state: RelatedItemsState;
    cfg: ResolvedConfig;
    locale: string;
    onSelect?: (uri: string) => void;
    onFilterChange: (next: ReadonlySet<string> | null) => void;
    onLoadMore: () => void;
    onFilterOpen: () => void;
  } = $props();

  /** The `state` prop, destructured under the LOCAL alias `relatedState` (never bare `state`) —
   *  a required rename, not a style choice: Svelte 5 reads any bare `$state(...)` call as a
   *  store-auto-subscription of a local binding literally named `state` whenever ONE exists
   *  ANYWHERE in the component's scope (`store_rune_conflict` / `store_invalid_shape` at runtime
   *  otherwise — caught by this task's own RED run), which this component's `sentinel = $state()`
   *  below needs to be the rune. Verifiable directly in the Svelte compiler source (the
   *  `store_rune_conflict` check in `phases/2-analyze/index.js`, which special-cases a `$`-prefixed
   *  identifier matching an in-scope non-store binding) — not asserted on faith. Picked
   *  `relatedState` as the local alias, rather than this file's own `readyState` (already taken
   *  below, for the narrower, ready-only derivation). The PROP's own name, as every caller
   *  (`ItemDetailPanel.svelte`, this file's own tests) sees and passes it, is UNCHANGED — still
   *  `state`, matching the brief's pinned prop surface verbatim; only this file's internal
   *  reference to it moves. */

  /** {@link relatedState} narrowed to its `ready` arm, or `null` — the single place every
   *  growth/baseline/pill-derivation below reads from, so none of it has to repeat the narrowing
   *  guard. Template expressions still read `relatedState.X` directly inside `{#if
   *  relatedState.status === 'ready'}` (Svelte's own control-flow narrowing there), mirroring this
   *  file's pre-existing convention — this derived value exists only for the SCRIPT-level
   *  computations that sit outside any such template narrowing. */
  const readyState = $derived(
    relatedState.status === 'ready' ? relatedState : null
  );

  type ReadyRelatedState = Extract<RelatedItemsState, { status: 'ready' }>;

  /** Keeps the filter mounted while its result moves between ready, empty, and the
   *  selection-triggered loading state. The retained ready state supplies only the
   *  baseline-backed options and counts. */
  let lastReadyState = $state<ReadyRelatedState | null>(null);
  let pendingFilterSelection = $state<ReadonlySet<string> | null | undefined>(
    undefined
  );

  function handleFilterChange(next: ReadonlySet<string> | null): void {
    pendingFilterSelection = next;
    onFilterChange(next);
  }

  $effect(() => {
    if (relatedState.status === 'ready') {
      lastReadyState = relatedState;
    }
    if (
      relatedState.status === 'ready' ||
      relatedState.status === 'empty' ||
      relatedState.status === 'error'
    ) {
      pendingFilterSelection = undefined;
    }
  });

  const preservingFilterWhileLoading = $derived(
    relatedState.status === 'loading' && pendingFilterSelection !== undefined
  );

  const filterState = $derived(
    readyState ??
      (relatedState.status === 'empty' || preservingFilterWhileLoading
        ? lastReadyState
        : null)
  );

  const filterSelection = $derived(
    relatedState.status === 'ready' || relatedState.status === 'empty'
      ? relatedState.selection
      : pendingFilterSelection !== undefined
        ? pendingFilterSelection
        : null
  );

  /** FR-018's own condition, independent of `growth.status` — see the module docblock's "FOOTER
   *  STATUS" paragraph for why the load-more button stays PRESENT (merely `disabled`) rather than
   *  hidden while a step is in flight. Also what the sentinel `$effect` below observes: "no growth
   *  possible -> no observer at all" (design.md D5). */
  const canGrowNow = $derived(readyState !== null && canGrow(readyState));

  /** FR-021's first sentence: truncated (the response filled the requested page) but nowhere
   *  further to step. Mutually exclusive with {@link canGrowNow} by construction — `canGrow`
   *  itself is `truncated && limit < RELATED_MAX_LIMIT`, so a truncated window with no more room
   *  to grow is exactly "truncated and NOT canGrowNow". */
  const atCeiling = $derived(
    readyState !== null && readyState.truncated && !canGrowNow
  );

  /** The unfiltered baseline window's own items, or `[]` before one has been fetched
   *  (`idle`/`loading`/`error` all fall back the same way — design.md D11: "a baseline failure
   *  degrades only the dropdown's counts, not the section itself", so this component adds no
   *  dedicated baseline-error UI; `RelatedTypeFilter` (Task 9) has no error-display slot for it
   *  either). NEVER `relatedState.items` — that is the (possibly filtered) DISPLAYED window, not
   *  the counts/options source (design.md D1/D6). */
  const baselineItems = $derived(
    filterState !== null && filterState.baseline.status === 'ready'
      ? filterState.baseline.items
      : []
  );

  const filterOptions = $derived(
    filterState !== null ? typeOptions(baselineItems, filterSelection) : []
  );

  const filterCounts = $derived(typeCounts(baselineItems));

  const filterExact = $derived(
    countsAreExact(
      filterState !== null && filterState.baseline.status === 'ready'
        ? { truncated: filterState.baseline.truncated }
        : null
    )
  );

  let sentinel: HTMLDivElement | undefined = $state();

  $effect(() => {
    // The button is the affordance; the observer only activates the same path on scroll
    // (design.md D5). No growth possible -> no observer at all.
    if (!sentinel || !canGrowNow) return;
    const observer = new IntersectionObserver((entries) => {
      if (entries.some((e) => e.isIntersecting)) onLoadMore();
    });
    observer.observe(sentinel);
    return () => observer.disconnect();
  });
</script>

<div class="related-items" data-testid="related-items">
  {#if filterState !== null && (relatedState.status === 'ready' || relatedState.status === 'empty' || preservingFilterWhileLoading)}
    <div class="related-header" data-testid="related-header">
      <span class="related-heading" data-testid="related-heading">
        {m.item_detail_related_heading({
          count: relatedState.status === 'ready' ? relatedState.items.length : 0
        })}
      </span>
      <div class="related-header-controls">
        <RelatedTypeFilter
          options={filterOptions}
          counts={filterCounts}
          exact={filterExact}
          selection={filterSelection}
          {cfg}
          {locale}
          onChange={handleFilterChange}
          onOpen={onFilterOpen}
        />
      </div>
      <RelatedTypeChips
        selection={filterSelection}
        {cfg}
        {locale}
        onChange={handleFilterChange}
      />
    </div>
  {/if}

  {#if relatedState.status === 'ready'}
    {#if relatedState.refreshing}
      <div
        class="related-list related-list-refreshing"
        data-testid="related-list"
        aria-busy="true"
      >
        {#each relatedState.items as item (item.uri)}
          <span class="related-skeleton-block"></span>
        {/each}
      </div>
    {:else}
      <div class="related-list" data-testid="related-list">
        {#each relatedState.items as item (item.uri)}
          <RelatedItemRow {item} {cfg} {locale} {onSelect} />
        {/each}
      </div>
    {/if}

    <div
      bind:this={sentinel}
      class="related-sentinel"
      data-testid="related-sentinel"
      aria-hidden="true"
    ></div>

    <div class="related-footer" data-testid="related-footer">
      <p
        class="related-footer-status"
        data-testid="related-footer-status"
        aria-live="polite"
      >
        {#if relatedState.growth.status === 'loading'}
          {m.item_detail_related_loading_more()}
        {:else if atCeiling}
          <span data-testid="related-at-ceiling"
            >{m.item_detail_related_at_ceiling({
              limit: relatedState.limit
            })}</span
          >
        {:else if relatedState.baseline.status === 'ready' && relatedState.items.length <= relatedState.baseline.items.length}
          {m.item_detail_related_shown({
            shown: relatedState.items.length,
            loaded: relatedState.baseline.items.length
          })}
        {/if}
      </p>
      {#if canGrowNow}
        <button
          type="button"
          class="related-load-more"
          data-testid="related-load-more"
          disabled={relatedState.growth.status === 'loading'}
          onclick={onLoadMore}
        >
          {m.item_detail_related_load_more()}
        </button>
      {/if}
      {#if relatedState.growth.status === 'error'}
        {@const retryGrowth = relatedState.growth.retry}
        <div
          class="related-load-more-error"
          data-testid="related-load-more-error"
          role="alert"
        >
          <span>{m.item_detail_related_load_more_failed()}</span>
          <button type="button" onclick={retryGrowth}
            >{m.item_detail_error_retry()}</button
          >
        </div>
      {/if}
    </div>
  {:else if relatedState.status === 'empty'}
    {#if filterState === null}
      <span class="related-heading" data-testid="related-heading">
        {m.item_detail_related_heading({ count: 0 })}
      </span>
      <RelatedTypeChips
        selection={relatedState.selection}
        {cfg}
        {locale}
        onChange={handleFilterChange}
      />
    {/if}
    {#if relatedState.selection === null}
      <p class="related-empty" data-testid="related-empty">
        {m.item_detail_related_empty()}
      </p>
    {:else}
      <div class="related-filter-empty-row">
        <p class="related-empty" data-testid="related-filter-empty">
          {m.item_detail_related_filter_no_match()}
        </p>
        {#if relatedState.selection.size > 0}
          <button
            type="button"
            class="related-clear-filter"
            data-testid="related-filter-empty-clear"
            onclick={() => handleFilterChange(null)}
          >
            {m.item_detail_related_filter_clear_all()}
          </button>
        {/if}
      </div>
    {/if}
  {:else if relatedState.status === 'loading'}
    <div class="related-skeleton" aria-hidden="true">
      <span class="related-skeleton-block"></span>
      <span class="related-skeleton-block"></span>
    </div>
  {:else if relatedState.status === 'error'}
    {@const message = relatedState.message}
    {@const retry = relatedState.retry}
    <p class="related-error" data-testid="related-error" role="alert">
      {message}
    </p>
    <button
      type="button"
      class="related-error-retry"
      data-testid="related-error-retry"
      onclick={retry}>{m.item_detail_error_retry()}</button
    >
  {/if}
</div>

<style>
  .related-items {
    display: flex;
    flex-direction: column;
  }

  /* Header — heading + Task 9's filter pill, per the prototype's own header block (bottom rule,
     inline pill row) — see the module docblock's "HEADER LAYOUT" paragraph for why the heading
     does NOT stretch (`flex: 1`) the way the prototype's own does. */
  .related-header {
    padding: 0.375rem 0 0.5rem; /* 6px 0 8px — prototype's header block padding */
    margin-bottom: 0.5rem; /* 8px — prototype's header block marginBottom */
    border-bottom: 1px solid var(--color-border-soft);
  }

  .related-header-controls {
    display: flex;
    align-items: center;
    gap: 0.375rem;
  }

  .related-heading {
    display: block;
    color: var(--color-text-faint);
    font-family: var(--font-mono);
    font-size: 0.625rem; /* 10px */
    font-weight: 500;
    letter-spacing: 0.08em;
    text-transform: uppercase;
    white-space: nowrap;
    margin-bottom: 0.5rem;
  }

  .related-list {
    display: flex;
    flex-direction: column;
    gap: 0.4375rem; /* 7px — design-notes "List" gap */
  }

  .related-list-refreshing {
    pointer-events: none;
  }

  .related-sentinel {
    height: 1px;
  }

  .related-empty {
    margin: 0;
    padding: 0.25rem 0; /* 4px 0 — design-notes "Empty" */
    color: var(--color-text-faint);
    font-size: 0.78125rem; /* 12.5px */
  }

  .related-filter-empty-row {
    display: flex;
    align-items: baseline;
    flex-wrap: wrap;
    gap: 0.5rem;
  }

  .related-clear-filter {
    flex-shrink: 0;
    padding: 0;
    border: none;
    background: none;
    color: var(--color-accent);
    font: inherit;
    font-size: 0.71875rem; /* 11.5px */
    font-weight: 500;
    cursor: pointer;
  }

  .related-clear-filter:hover {
    text-decoration: underline;
  }

  .related-clear-filter:focus-visible {
    outline: none;
    box-shadow: var(--focus-ring-accent);
    border-radius: var(--radius-control);
  }

  .related-skeleton {
    display: flex;
    flex-direction: column;
    gap: 0.4375rem; /* 7px — mirrors .related-list's own rhythm */
  }

  .related-skeleton-block {
    height: 2.75rem; /* 44px — roughly one collapsed row's height */
    border-radius: var(--radius-surface);
    background: var(--color-surface-alt);
    animation: related-items-skeleton-pulse 1.4s ease-in-out infinite;
  }

  .related-skeleton-block:nth-child(2) {
    animation-delay: 0.15s;
  }

  @keyframes related-items-skeleton-pulse {
    0%,
    100% {
      opacity: 0.6;
    }
    50% {
      opacity: 1;
    }
  }

  @media (prefers-reduced-motion: reduce) {
    .related-skeleton-block {
      animation: none;
    }
  }

  /* Footer — {shown} of {loaded}, load-more, growth-failure retry, the at-ceiling notice.
     Translated from the prototype's own footer row (display:flex, justify-content:space-between,
     marginTop:10, borderTop) — see the module docblock's "FOOTER STATUS" paragraph for the
     priority order rendered inside `.related-footer-status`. */
  .related-footer {
    display: flex;
    flex-wrap: wrap;
    align-items: center;
    justify-content: space-between;
    gap: 0.5rem;
    margin-top: 0.625rem; /* 10px */
    padding-top: 0.5rem; /* 8px */
    border-top: 1px solid var(--color-border-soft);
  }

  .related-footer-status {
    flex: 1;
    min-width: 0;
    margin: 0;
    color: var(--color-text-faint);
    font-family: var(--font-mono);
    font-size: 0.6875rem; /* 11px */
    line-height: 1.4;
  }

  .related-load-more {
    flex-shrink: 0;
    padding: 0.25rem 0.625rem; /* 4px 10px */
    border: 1px solid var(--color-accent-line);
    border-radius: var(--radius-control);
    background: var(--color-accent-soft);
    color: var(--color-accent);
    font: inherit;
    font-size: 0.6875rem; /* 11px */
    font-weight: 600;
    cursor: pointer;
  }

  .related-load-more:hover:not(:disabled) {
    background: var(--color-accent-line);
  }

  .related-load-more:disabled {
    opacity: 0.6;
    cursor: default;
  }

  .related-load-more:focus-visible {
    outline: none;
    box-shadow: var(--focus-ring-accent);
  }

  /* Growth-failure banner (FR-022) — a compact inline danger banner scaled to the footer,
     mirroring `.related-error`/NoteRow's own `.note-source-error` convention for a SECONDARY,
     in-place failure, rather than replacing the section (D11). `width:100%` so it drops to its
     own line below the status/load-more row inside the wrapping `.related-footer`. */
  .related-load-more-error {
    display: flex;
    flex-wrap: wrap;
    align-items: center;
    gap: 0.5rem;
    width: 100%;
    margin-top: 0.375rem; /* 6px */
    padding: 0.375rem 0.5rem; /* 6px 8px */
    border: 1px solid var(--color-danger-line);
    border-radius: var(--radius-control);
    background: var(--color-danger-soft);
    color: var(--color-danger);
    font-size: 0.6875rem; /* 11px */
    line-height: 1.4;
  }

  .related-load-more-error button {
    flex-shrink: 0;
    padding: 0.1875rem 0.5rem; /* 3px 8px */
    border: 1px solid var(--color-danger-line);
    border-radius: var(--radius-control);
    background: none;
    color: var(--color-danger);
    font: inherit;
    font-weight: 600;
    cursor: pointer;
  }

  .related-load-more-error button:focus-visible {
    outline: none;
    box-shadow: var(--focus-ring-accent);
  }

  /* T054 (Phase 8 convergence) — not covered by design-notes (added after prototype extraction,
     the related slot's error branch was undesigned at extraction time). A compact inline danger
     banner scaled to this section, mirroring `NoteRow.svelte`'s own `.note-source-error`
     convention (same house `--color-danger-*` tokens/radius) rather than the full-panel
     `.state-content` takeover `ItemDetailPanel.svelte`'s top-level `error` branch uses — this
     failure is SECONDARY and in-place, never a full-screen replacement. Flagged for
     visual-conformance sign-off. */
  .related-error {
    margin: 0 0 0.4375rem; /* 7px — matches the list's own row gap rhythm */
    padding: 0.4375rem 0.625rem; /* 7px 10px — mirrors NoteRow's .note-source-error */
    border: 1px solid var(--color-danger-line);
    border-radius: var(--radius-control);
    background: var(--color-danger-soft);
    color: var(--color-danger);
    font-size: 0.71875rem; /* 11.5px */
    line-height: 1.4;
    overflow-wrap: break-word;
  }

  .related-error-retry {
    align-self: flex-start; /* the parent .related-items column defaults to stretch */
    padding: 0.375rem 0.75rem;
    border: 1px solid var(--color-accent-line);
    border-radius: var(--radius-control);
    background: var(--color-accent-soft);
    color: var(--color-accent);
    font: inherit;
    font-size: 0.71875rem; /* 11.5px — matches .related-error */
    font-weight: 600;
    cursor: pointer;
  }

  .related-error-retry:focus-visible {
    outline: none;
    box-shadow: var(--focus-ring-accent);
  }
</style>
