<script lang="ts">
  /**
   * NodeContextMenu — the node action menu (openspec change `document-graph-visualizer`,
   * design.md D9; spec document-graph-view FR-017, FR-020, FR-025). Pinned verbatim by
   * `NodeContextMenu.svelte.test.ts`.
   *
   * IDIOM: `DocumentRow.svelte`'s kebab — `role="menu"`, focus to the first item on open,
   * Escape dismisses, a pointer press outside dismisses — with one difference that is the
   * whole reason this is its own component rather than that row's menu extracted: it is
   * anchored at POINTER COORDINATES, not to a trigger button. Extracting a shared menu waits
   * for the rule of three (design.md D9).
   *
   * `items` is a DECLARATIVE list, which is the entire preparation the planned "Expand" action
   * needs (FR-020): a later version adds an entry and changes nothing else, least of all how
   * the menu is reached.
   *
   * `bind:this` INTO AN `{#each}`: a plain `bind:this={firstItemEl}` on every iteration binds
   * whichever element renders LAST, not the first — the task brief flagged this as a risk that
   * might not compile on this Svelte version. It does: `bind:this` accepts the same
   * `{get, set}` function-tuple form as any other binding (verified against this project's
   * installed `svelte@5.56.4` — `build_bind_this` in the compiler's client transform explicitly
   * handles a `SequenceExpression` expression and re-parameterizes the setter over the
   * `{#each}`-scoped `index`, so each iteration's own `index` reaches its own call, not a
   * closed-over final value), and the "moves focus to the first item on open" test is green
   * with it. Below, only the `index === 0` iteration's setter ever assigns `firstItemEl`; every
   * other iteration's setter is a no-op.
   *
   * DISMISSAL: `onDismiss` fires on every route out of the menu — Escape, a pointer press
   * outside, AND choosing an item (`handleSelect`). The menu carries no open/closed state of
   * its own (it exists in the DOM for exactly as long as the caller renders it), so a caller
   * that closed it only from `onDismiss` would otherwise see it stay open after a click —
   * selecting an item is as much a dismissal as the other two routes are.
   *
   * ANCHORING clamps the rendered position to stay inside the viewport (self-review: an anchor
   * near a screen edge must not push part of the menu off-screen and out of reach). The first
   * paint uses the raw `x`/`y`; once mounted, its real footprint is measured and the position is
   * corrected if it would overflow — a common two-pass technique for anchored overlays whose
   * size is not known ahead of layout.
   *
   * FOCUS RETURN is the CALLER's: this component does not know which node opened it. The page
   * calls `GraphCanvasApi.focusNode(uri)` from `onDismiss` (FR-025).
   */
  import { flushSync } from 'svelte';

  import { m } from '$lib/paraglide/messages';

  let {
    x,
    y,
    items,
    onDismiss
  }: {
    x: number;
    y: number;
    items: readonly { id: string; label: string; onSelect: () => void }[];
    onDismiss: () => void;
  } = $props();

  /** Minimum gap kept between the menu and the viewport's own edge. */
  const EDGE_MARGIN = 4;

  let menuEl: HTMLDivElement | undefined = $state();
  let firstItemEl: HTMLButtonElement | undefined = $state();
  // Seeded with a placeholder, not `{ left: x, top: y }` — reading a prop directly in a
  // top-level `$state` initializer only captures its INITIAL value and trips the compiler's
  // `state_referenced_locally` advisory (mirrors `GraphCanvas.svelte`'s own `live` map header
  // note on the identical tradeoff). The effect below overwrites this unconditionally on its
  // very first run, before anything is visible, so the placeholder is never rendered as-is.
  let anchor = $state({ left: 0, top: 0 });

  // Edge-clamp pass: paint at the raw anchor first (needed to get a real footprint to
  // measure), then correct if that footprint would spill past the viewport. Depends on `x`/`y`
  // directly so a caller re-opening this component at a new anchor (same instance) re-clamps.
  $effect(() => {
    anchor = { left: x, top: y };

    flushSync();
    const el = menuEl;
    if (!el) return;

    const rect = el.getBoundingClientRect();
    const maxLeft = Math.max(
      EDGE_MARGIN,
      window.innerWidth - rect.width - EDGE_MARGIN
    );
    const maxTop = Math.max(
      EDGE_MARGIN,
      window.innerHeight - rect.height - EDGE_MARGIN
    );
    anchor = {
      left: Math.min(Math.max(x, EDGE_MARGIN), maxLeft),
      top: Math.min(Math.max(y, EDGE_MARGIN), maxTop)
    };
  });

  $effect(() => {
    flushSync();
    firstItemEl?.focus();
  });

  function handleSelect(item: { onSelect: () => void }): void {
    item.onSelect();
    onDismiss();
  }

  // Non-modal popover (never a dialog: no focus trap, no scroll lock) — document-level
  // listeners added on mount and removed on destroy, mirroring `ConfirmStrip.svelte`'s idiom.
  $effect(() => {
    function handleKeydown(event: KeyboardEvent): void {
      if (event.key === 'Escape') {
        event.preventDefault();
        onDismiss();
      }
    }

    function handlePointerDown(event: PointerEvent): void {
      if (menuEl?.contains(event.target as Node)) return;
      onDismiss();
    }

    document.addEventListener('keydown', handleKeydown);
    document.addEventListener('pointerdown', handlePointerDown);
    return () => {
      document.removeEventListener('keydown', handleKeydown);
      document.removeEventListener('pointerdown', handlePointerDown);
    };
  });
</script>

<!-- `data-testid` is deliberately NOT "graph-node-menu": every drawn node is
     `graph-node-<uri>`, and `graph-view.e2e.ts` counts nodes with the prefix selector
     `[data-testid^="graph-node-"]` — which this menu would silently join whenever it happened
     to be open, inflating that count by one. Keep this id outside the `graph-node-`
     namespace. -->
<div
  bind:this={menuEl}
  class="node-menu"
  role="menu"
  aria-label={m.graph_menu_label()}
  data-testid="graph-context-menu"
  style:left={`${anchor.left}px`}
  style:top={`${anchor.top}px`}
>
  {#each items as item, index (item.id)}
    <button
      type="button"
      class="menu-item"
      role="menuitem"
      data-testid={`graph-menu-${item.id}`}
      bind:this={
        () => (index === 0 ? firstItemEl : undefined),
        (element) => {
          if (index === 0) firstItemEl = element;
        }
      }
      onclick={() => handleSelect(item)}
    >
      {item.label}
    </button>
  {/each}
</div>

<style>
  .node-menu {
    position: fixed;
    z-index: 40;
    display: flex;
    min-width: 12rem;
    flex-direction: column;
    padding: 0.25rem;
    border: 1px solid var(--color-border);
    border-radius: var(--radius-control);
    background: var(--color-surface);
    box-shadow: 0 8px 24px var(--color-overlay);
  }

  .menu-item {
    padding: 0.4375rem 0.625rem;
    border: 0;
    border-radius: var(--radius-control);
    background: transparent;
    color: var(--color-text);
    font: inherit;
    text-align: start;
    cursor: pointer;
  }

  .menu-item:hover {
    background: var(--color-hover);
  }

  .menu-item:focus-visible {
    outline: none;
    box-shadow: var(--focus-ring-accent);
  }
</style>
