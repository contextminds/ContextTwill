<script lang="ts">
  /**
   * ViewControls — the dashboard's controls row (feature 005-knowledge-base-dashboard, T035;
   * design-notes.md "Controls row"; contracts/dashboard-page.md "Controls row"). Composes two
   * independent pieces for the ACTIVE view:
   * - The GROUP label + a segmented grouping control, rendered ONLY for a `kanbanColumns`
   *   view whose `columnGrouping.userControl` is `true` AND which declares >= 2 options
   *   (`activeGrouping` below) — one `role="radio"` button per declared option, in config
   *   order, labeled via `resolveText(option.label)` falling back to the option's raw id.
   * - One {@link FilterControl} per `view.filters[]` entry, in config order, wiring each
   *   control's `value` from `filterState` and re-shaping its `onChange(value)` callback into
   *   `onFilterChange(propertyId, value)` — the per-control rendering (toggle/multiSelect/
   *   select/dateRange/history) is entirely `FilterControl`'s own concern.
   *
   * Purely presentational — takes no store, performs no fetch: both callbacks are the
   * caller's (`Dashboard.svelte`) hook into `DashboardContext`'s grouping/filter state
   * (`context.svelte.ts`, T034). Degrades gracefully when there is nothing to show (no
   * grouping control, zero filters) — the root always renders, empty regions simply don't.
   *
   * Props:
   * - `cfg`: the active `ResolvedConfig`.
   * - `view`: the active `ResolvedView` — supplies `kind`/`columnGrouping`/`filters`.
   * - `groupingId`: the view's current grouping option id; read only when the grouping
   *   control renders (data-model.md §3.2 `groupingId[viewId]`), ignored otherwise.
   * - `filterState`: `propertyId -> FilterValue` for every `view.filters[]` entry — this
   *   component performs no default-derivation of its own (that's the store's job); a missing
   *   entry is passed through as `undefined` and handled defensively by `FilterControl`.
   * - `onGroupingChange` / `onFilterChange`: user-edit callbacks.
   */
  import { resolveText } from '$lib/config';
  import type {
    ResolvedColumnGrouping,
    ResolvedConfig,
    ResolvedView
  } from '$lib/config';
  import type { FilterState, FilterValue } from '$lib/dashboard';
  import { currentLanguage } from '$lib/platform';
  import { m } from '$lib/paraglide/messages';
  import FilterControl from './FilterControl.svelte';

  let {
    cfg,
    view,
    groupingId,
    filterState,
    onGroupingChange,
    onFilterChange
  }: {
    cfg: ResolvedConfig;
    view: ResolvedView;
    groupingId: string;
    filterState: FilterState;
    onGroupingChange: (groupingId: string) => void;
    onFilterChange: (propertyId: string, value: FilterValue) => void;
  } = $props();

  /**
   * The view's grouping control, or `null` when it should not render at all (contracts
   * "Controls row"): a `kanbanColumns` view, `columnGrouping.userControl === true`, and at
   * least 2 declared options. Returning the resolved object itself (rather than a plain
   * boolean) gives the template a type-narrowed, non-null `ResolvedColumnGrouping` to iterate
   * without a second lookup/assertion.
   */
  const activeGrouping = $derived.by((): ResolvedColumnGrouping | null => {
    if (view.kind !== 'kanbanColumns' || !view.columnGrouping) {
      return null;
    }
    const { columnGrouping } = view;
    return columnGrouping.userControl === true &&
      columnGrouping.options.length >= 2
      ? columnGrouping
      : null;
  });
</script>

<div class="view-controls" data-testid="view-controls">
  {#if activeGrouping !== null}
    {@const grouping = activeGrouping}
    <span class="group-label" data-testid="view-controls-group-label">
      {m.dashboard_group_label()}
    </span>
    <div
      class="grouping-control"
      data-testid="view-controls-grouping"
      role="radiogroup"
      aria-label={m.dashboard_group_label()}
    >
      {#each grouping.options as option (option.id)}
        <button
          type="button"
          class="grouping-option"
          data-testid={`view-controls-grouping-option-${option.id}`}
          role="radio"
          aria-checked={option.id === groupingId}
          onclick={() => onGroupingChange(option.id)}
        >
          {option.label !== undefined
            ? resolveText(
                option.label,
                currentLanguage(),
                cfg.defaultInterfaceLocale
              )
            : option.id}
        </button>
      {/each}
    </div>
  {/if}

  {#each view.filters as filter (filter.propertyId)}
    <FilterControl
      {cfg}
      {filter}
      value={filterState.get(filter.propertyId)}
      onChange={(value) => onFilterChange(filter.propertyId, value)}
    />
  {/each}
</div>

<style>
  .view-controls {
    display: flex;
    flex-shrink: 0;
    flex-wrap: wrap;
    align-items: center;
    min-height: 2.625rem; /* 42px */
    gap: 0.75rem; /* 12px */
    padding: 0.4375rem 1.125rem; /* 7px 18px */
    border-bottom: 1px solid var(--color-border);
    background: var(--color-surface-alt);
  }

  .group-label {
    flex-shrink: 0;
    color: var(--color-text-faint);
    font-family: var(--font-mono);
    font-size: 0.625rem; /* 10px */
    font-weight: 600;
    letter-spacing: 0.08em;
    text-transform: uppercase;
  }

  .grouping-control {
    display: flex;
    flex-shrink: 0;
    gap: 0.125rem; /* 2px */
    padding: 0.125rem; /* 2px */
    border: 1px solid var(--color-border);
    border-radius: 0.375rem; /* 6px — local step down from --radius-control, tokens.md */
    background: var(--color-surface);
  }

  .grouping-option {
    border: none;
    border-radius: 0.25rem; /* 4px */
    padding: 0.25rem 0.625rem; /* 4px 10px */
    background: transparent;
    color: var(--color-text-muted);
    font: inherit;
    font-size: 0.71875rem; /* 11.5px */
    cursor: pointer;
  }

  .grouping-option:hover {
    background: var(--color-hover);
  }

  .grouping-option:focus-visible {
    outline: none;
    box-shadow: var(--focus-ring-accent);
  }

  .grouping-option[aria-checked='true'] {
    background: var(--color-accent-soft);
    color: var(--color-accent);
    font-weight: 600;
  }
</style>
