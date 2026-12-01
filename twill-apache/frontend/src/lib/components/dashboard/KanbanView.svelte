<script lang="ts">
  /**
   * KanbanView — the kanban body's outer two-axis scroll container (feature
   * 005-knowledge-base-dashboard, T020; design-notes.md "Kanban body"). Renders one
   * `KanbanColumn` per entry of `columns`. It preserves the caller-supplied order within the
   * non-empty and empty groups, while placing empty columns last. Grouping, ordering, and column
   * construction (byItemType / byNodeProperty / byRelatedItemType, the `minGroupSize` catch-all)
   * all happen upstream in `derive.ts` / `context.svelte.ts`; this component only derives the
   * display order and reads no configuration directly.
   *
   * Props:
   * - `columns`: the resolved `ColumnDef[]` to render, in order (may be empty).
   * - `cfg`: the active `ResolvedConfig`, threaded through unchanged to every `ItemCard`.
   * - `cardLayout`: the active view's resolved card layout, or `null` when the view declares
   *   none — threaded through unchanged; `null` makes every card render icon+name+summary only
   *   (research.md D-004).
   * - `selectedItemUri` / `onSelect` (US3/T043): pure pass-through to every `KanbanColumn` (and,
   *   through it, every `ItemCard`) — this component makes no selection decision itself. Both
   *   optional/backward-compatible with every US1 call site that omits them.
   */
  import type { ColumnDef } from '$lib/dashboard';
  import type { ResolvedCardLayout, ResolvedConfig } from '$lib/config';
  import { CaretRight } from '$lib/components/icons';
  import { m } from '$lib/paraglide/messages';
  import { onMount } from 'svelte';
  import KanbanColumn from './KanbanColumn.svelte';

  let {
    columns,
    cfg,
    cardLayout,
    selectedItemUri = null,
    onSelect
  }: {
    columns: readonly ColumnDef[];
    cfg: ResolvedConfig;
    cardLayout: ResolvedCardLayout | null;
    selectedItemUri?: string | null;
    onSelect?: (uri: string) => void;
  } = $props();

  let orderedColumns = $derived([
    ...columns.filter((column) => column.items.length > 0),
    ...columns.filter((column) => column.items.length === 0)
  ]);

  let scrollContainer: HTMLDivElement;
  let scrollContent: HTMLDivElement;
  let canScrollLeft = $state(false);
  let canScrollRight = $state(false);
  let verticalScrollbarWidth = $state(0);

  function updateScrollButtons(): void {
    verticalScrollbarWidth =
      scrollContainer.offsetWidth - scrollContainer.clientWidth;
    canScrollLeft = scrollContainer.scrollLeft > 4;
    canScrollRight =
      scrollContainer.scrollLeft + scrollContainer.clientWidth <
      scrollContainer.scrollWidth - 4;
  }

  function scrollHorizontally(direction: -1 | 1): void {
    scrollContainer.scrollBy({ left: direction * 300, behavior: 'smooth' });
  }

  onMount(() => {
    updateScrollButtons();
    scrollContainer.addEventListener('scroll', updateScrollButtons, {
      passive: true
    });

    const resizeObserver = new ResizeObserver(updateScrollButtons);
    resizeObserver.observe(scrollContainer);
    resizeObserver.observe(scrollContent);

    return () => {
      scrollContainer.removeEventListener('scroll', updateScrollButtons);
      resizeObserver.disconnect();
    };
  });
</script>

<div
  class="kanban-shell"
  style:--kanban-scrollbar-width={`${verticalScrollbarWidth}px`}
>
  <button
    class="scroll-button scroll-button--left"
    class:is-visible={canScrollLeft}
    type="button"
    aria-label={m.dashboard_scroll_left()}
    aria-hidden={!canScrollLeft}
    disabled={!canScrollLeft}
    onclick={() => scrollHorizontally(-1)}
  >
    <CaretRight size={16} aria-hidden="true" />
  </button>

  <button
    class="scroll-button scroll-button--right"
    class:is-visible={canScrollRight}
    type="button"
    aria-label={m.dashboard_scroll_right()}
    aria-hidden={!canScrollRight}
    disabled={!canScrollRight}
    onclick={() => scrollHorizontally(1)}
  >
    <CaretRight size={16} aria-hidden="true" />
  </button>

  <div
    class="kanban-view"
    data-testid="kanban-view"
    bind:this={scrollContainer}
  >
    <div class="kanban-row" bind:this={scrollContent}>
      {#each orderedColumns as column (column.key)}
        <KanbanColumn
          {column}
          {cfg}
          {cardLayout}
          {selectedItemUri}
          {onSelect}
        />
      {/each}
    </div>
  </div>
</div>

<style>
  .kanban-shell {
    position: relative;
    flex: 1;
    min-width: 0;
    min-height: 0;
  }

  .kanban-view {
    height: 100%;
    overflow: auto;
  }

  .scroll-button {
    position: absolute;
    z-index: 10;
    top: 50%;
    display: flex;
    align-items: center;
    justify-content: center;
    width: 2.125rem;
    height: 2.125rem;
    padding: 0;
    border: 1px solid var(--color-border);
    border-radius: 50%;
    background: var(--color-surface);
    box-shadow: 0 2px 10px rgb(0 0 0 / 12%);
    color: var(--color-text-muted);
    cursor: pointer;
    opacity: 0;
    pointer-events: none;
    transform: translateY(-50%);
    transition:
      opacity 0.15s,
      background 0.1s;
  }

  .scroll-button.is-visible {
    opacity: 1;
    pointer-events: auto;
  }

  .scroll-button--left {
    left: 0.625rem;
  }

  .scroll-button--left :global(svg) {
    transform: rotate(180deg);
  }

  .scroll-button--right {
    right: calc(0.625rem + var(--kanban-scrollbar-width));
  }

  .scroll-button:hover {
    background:
      linear-gradient(var(--color-hover), var(--color-hover)),
      var(--color-surface);
  }

  .scroll-button:focus-visible {
    outline: 0;
    box-shadow: var(--focus-ring-accent);
  }

  .kanban-row {
    display: flex;
    align-items: stretch;
    gap: 0.875rem; /* 14px — design-notes "Kanban body" inner row gap */
    min-width: min-content;
    padding: 1.125rem; /* 18px — design-notes "Kanban body" inner row padding */
  }

  @media (prefers-reduced-motion: reduce) {
    .scroll-button {
      transition: none;
    }
  }
</style>
