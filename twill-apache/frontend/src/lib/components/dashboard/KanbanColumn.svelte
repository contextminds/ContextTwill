<script lang="ts">
  /**
   * KanbanColumn — one kanban column: a labeled region with a header (item-type/related-item
   * icon or a byNodeProperty color dot, title, live item count) and a vertically-scrolling card
   * list, or a per-column empty state (feature 005-knowledge-base-dashboard, T020; confirmed
   * generic for the US2 `minGroupSize` catch-all at T036; design-notes.md "Kanban body" >
   * column/card anatomy; contracts/dashboard-page.md "Kanban" + "Accessibility & i18n").
   *
   * `column.title` / `.color` / `.icon` arrive ALREADY resolved (data-model.md §3.3,
   * `derive.ts`) — this component's own job is exactly: resolve `column.icon` (a registry
   * token string) to an SVG via `resolveIcon`, or render a color dot when it is `null`
   * (byNodeProperty grouping); apply `column.color` as the icon/dot tint via the
   * `--column-accent-color` custom property (left unset for a `null` color, so the dot's own
   * CSS falls back to `--color-text-faint` — tokens.md "faint dot" for the valueless/fallback
   * case); render the title + live count; map `column.items` to `ItemCard`s, in order, or the
   * per-column empty state when the column has none. This icon/color-driven (never
   * `column.key`-driven) treatment is what makes the `minGroupSize` catch-all column
   * (`'__other__'`, US2/T036, design-notes.md delta 9) render with the SAME neutral faint dot as
   * the `'__fallback__'` bucket automatically — both arrive with `icon: null, color: null`
   * (`context.svelte.ts`'s `otherColumnPresentation`); `column.fallback` is carried through from
   * `derive.ts` but deliberately not read here, so there is nothing to generalize per-key.
   *
   * Props:
   * - `column`: the resolved `ColumnDef` to render.
   * - `cfg`: the active `ResolvedConfig`, threaded through unchanged to every `ItemCard`.
   * - `cardLayout`: threaded through unchanged; `null` -> icon+name+summary cards only (D-004).
   * - `selectedItemUri` / `onSelect` (US3/T043): `selectedItemUri` is compared against each
   *   `column.items[]` entry's own `uri` HERE (`ItemCard` takes a per-instance `selected: boolean`,
   *   not the whole list's current selection) to compute that card's `selected` prop; `onSelect` is
   *   pure pass-through. Both optional/backward-compatible with every US1 call site that omits
   *   them.
   *
   * a11y: root is `role="region"` whose accessible name embeds the live count
   * (`"${title} (${count})"`, contracts/dashboard-page.md "Accessibility & i18n") so assistive
   * tech announces both the column's identity and its current size without a separate live
   * region; the header icon/dot is purely decorative (`aria-hidden`), since the color/shape
   * carries no information beyond what the title text already states.
   */
  import { m } from '$lib/paraglide/messages';
  import ClippedText from '$lib/components/common/ClippedText.svelte';
  import { resolveIcon } from '$lib/components/icons';
  import type { ColumnDef } from '$lib/dashboard';
  import type { ResolvedCardLayout, ResolvedConfig } from '$lib/config';
  import ItemCard from './ItemCard.svelte';

  let {
    column,
    cfg,
    cardLayout,
    selectedItemUri = null,
    onSelect
  }: {
    column: ColumnDef;
    cfg: ResolvedConfig;
    cardLayout: ResolvedCardLayout | null;
    selectedItemUri?: string | null;
    onSelect?: (uri: string) => void;
  } = $props();

  const Icon = $derived(column.icon !== null ? resolveIcon(column.icon) : null);
</script>

<div
  class="kanban-column"
  data-testid="kanban-column"
  role="region"
  aria-label={`${column.title} (${column.items.length})`}
>
  <div class="column-header">
    {#if Icon}
      <span
        class="column-icon"
        data-testid="kanban-column-icon"
        aria-hidden="true"
        style:--column-accent-color={column.color ?? undefined}
      >
        <Icon size={15} />
      </span>
    {:else}
      <span
        class="column-dot"
        data-testid="kanban-column-dot"
        aria-hidden="true"
        style:--column-accent-color={column.color ?? undefined}
      ></span>
    {/if}
    <span class="column-title" data-testid="kanban-column-title">
      <ClippedText text={column.title} lines={2} />
    </span>
    <span class="column-count" data-testid="kanban-column-count"
      >{column.items.length}</span
    >
  </div>

  <div class="column-cards" data-testid="kanban-column-cards">
    {#if column.items.length === 0}
      <p class="column-empty" data-testid="kanban-column-empty">
        {m.dashboard_kanban_column_empty()}
      </p>
    {:else}
      {#each column.items as item (item.uri)}
        <ItemCard
          {cfg}
          {item}
          {cardLayout}
          selected={item.uri === selectedItemUri}
          {onSelect}
        />
      {/each}
    {/if}
  </div>
</div>

<style>
  .kanban-column {
    display: flex;
    flex-shrink: 0;
    flex-direction: column;
    width: 16.75rem; /* 268px — tokens.md "column width 268" */
  }

  .column-header {
    display: flex;
    flex-shrink: 0;
    align-items: center;
    gap: 0.5rem; /* 8px */
    padding: 0.125rem 0.25rem 0.625rem; /* 2px 4px 10px */
  }

  .column-icon {
    display: inline-flex;
    flex-shrink: 0;
    align-items: center;
    justify-content: center;
    color: var(--column-accent-color, var(--color-text-faint));
  }

  .column-dot {
    flex-shrink: 0;
    width: 0.5625rem; /* 9px — design-notes "9x9 radius-3 color square" */
    height: 0.5625rem;
    border-radius: 0.1875rem; /* 3px */
    background: var(--column-accent-color, var(--color-text-faint));
  }

  .column-title {
    display: flex;
    flex: 1;
    align-items: center;
    height: 1.875rem;
    min-width: 0;
    color: var(--color-text);
    font-size: 0.78125rem; /* 12.5px */
    font-weight: 600;
    line-height: 0.9375rem;
    text-align: left;
  }

  .column-count {
    flex-shrink: 0;
    margin-inline-start: auto;
    color: var(--color-text-faint);
    font-family: var(--font-mono);
    font-size: 0.6875rem; /* 11px */
  }

  .column-cards {
    display: flex;
    flex: 1;
    flex-direction: column;
    gap: 0.5rem; /* 8px — tokens.md "in-column card gap 8" */
    min-height: 0;
    overflow-y: auto;
  }

  .column-empty {
    margin: 0;
    padding: 0.875rem 0.75rem; /* 14px 12px */
    border: 1px dashed var(--color-border);
    border-radius: var(--radius-surface); /* 7px */
    color: var(--color-text-faint);
    font-size: 0.71875rem; /* 11.5px */
    text-align: center;
  }
</style>
