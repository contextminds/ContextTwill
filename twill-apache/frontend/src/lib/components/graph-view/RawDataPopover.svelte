<script lang="ts">
  /**
   * RawDataPopover — a node's raw sub-document, anchored near it (openspec change
   * `document-graph-visualizer`, design.md D9/D10; spec document-graph-view FR-018). Pinned
   * verbatim by `RawDataPopover.svelte.test.ts`.
   *
   * WHY NOT A HOVER PREVIEW (FR-018, explicit): a popup that disappears when the pointer moves
   * cannot be read at length, scrolled, selected, copied, or reached by keyboard. This stays
   * open until dismissed — there is no `mouseleave`/`mouseout`/`pointerleave` handler anywhere
   * in this file, pinned by this component's own test file.
   *
   * WHY NOT A DIALOG: it is non-modal on purpose, so it can sit BESIDE the item-detail panel
   * with the picture behind both still interactive. No focus trap, no scroll lock, no
   * `aria-modal`. It also does not steal focus on open the way `NodeContextMenu` does — this is
   * a read/copy surface, not something a keyboard user needs to immediately navigate with arrow
   * keys, and its Copy/Close controls are ordinary `<button>`s, reachable by Tab and operable
   * with Enter/Space by native semantics alone.
   *
   * STYLING follows `MarkdownCodeBlock`'s monospace block; the copy action follows
   * `AssistantMessage`'s clipboard idiom — this component only reports the INTENT via
   * `onCopy`, and the caller performs the `navigator.clipboard` write (that split is the
   * existing convention, and it keeps this component testable without a secure context).
   *
   * ANCHORING clamps the rendered position to stay inside the viewport, exactly as
   * `NodeContextMenu` does (self-review: an anchor near a screen edge must not push the panel's
   * Copy/Close controls out of reach) — see that component's header for the two-pass rationale.
   *
   * FOCUS RETURN is the CALLER's, exactly as for `NodeContextMenu` (FR-025).
   */
  import { flushSync } from 'svelte';

  import { ClipboardCheck, Copy } from '$lib/components/icons';
  import { m } from '$lib/paraglide/messages';

  let {
    json,
    x,
    y,
    onCopy,
    onDismiss
  }: {
    json: string;
    x: number;
    y: number;
    onCopy: (text: string) => void;
    onDismiss: () => void;
  } = $props();

  /** Same acknowledgement window `AssistantMessage` uses; not pinned by any test. */
  const COPIED_FEEDBACK_MS = 2000;

  /** Minimum gap kept between the popover and the viewport's own edge. */
  const EDGE_MARGIN = 4;

  let popoverEl: HTMLDivElement | undefined = $state();
  // Seeded with a placeholder rather than `{ left: x, top: y }` — see `NodeContextMenu.svelte`'s
  // identical note on why a top-level `$state` initializer must not read a prop directly.
  let anchor = $state({ left: 0, top: 0 });
  let copied = $state(false);
  let copiedTimer: ReturnType<typeof setTimeout> | undefined;

  function handleCopy(): void {
    onCopy(json);
    copied = true;
    clearTimeout(copiedTimer);
    copiedTimer = setTimeout(() => {
      copied = false;
    }, COPIED_FEEDBACK_MS);
  }

  // Edge-clamp pass: paint at the raw anchor first (needed to get a real footprint to
  // measure), then correct if that footprint would spill past the viewport.
  $effect(() => {
    anchor = { left: x, top: y };

    flushSync();
    const el = popoverEl;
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
    function handleKeydown(event: KeyboardEvent): void {
      if (event.key === 'Escape') {
        event.preventDefault();
        onDismiss();
      }
    }

    function handlePointerDown(event: PointerEvent): void {
      if (popoverEl?.contains(event.target as Node)) return;
      onDismiss();
    }

    document.addEventListener('keydown', handleKeydown);
    document.addEventListener('pointerdown', handlePointerDown);
    return () => {
      document.removeEventListener('keydown', handleKeydown);
      document.removeEventListener('pointerdown', handlePointerDown);
      clearTimeout(copiedTimer);
    };
  });
</script>

<div
  bind:this={popoverEl}
  class="raw-popover"
  data-testid="graph-raw-popover"
  style:left={`${anchor.left}px`}
  style:top={`${anchor.top}px`}
>
  <div class="raw-header">
    <span class="raw-title">{m.graph_raw_title()}</span>
    <button
      type="button"
      class="raw-action"
      data-testid="graph-raw-copy"
      onclick={handleCopy}
    >
      {#if copied}
        <ClipboardCheck size={13} />
        {m.graph_raw_copied()}
      {:else}
        <Copy size={13} />
        {m.graph_raw_copy()}
      {/if}
    </button>
    <button
      type="button"
      class="raw-action"
      data-testid="graph-raw-close"
      aria-label={m.graph_raw_close()}
      onclick={onDismiss}>×</button
    >
  </div>
  <pre class="raw-json" data-testid="graph-raw-json"><code>{json}</code></pre>
</div>

<style>
  .raw-popover {
    position: fixed;
    z-index: 40;
    display: flex;
    max-width: min(32rem, 90vw);
    max-height: 60vh;
    flex-direction: column;
    border: 1px solid var(--color-border);
    border-radius: var(--radius-surface);
    background: var(--color-surface);
    box-shadow: 0 8px 24px var(--color-overlay);
  }

  .raw-header {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 0.5rem;
    padding: 0.4375rem 0.625rem;
    border-block-end: 1px solid var(--color-border-soft);
  }

  .raw-title {
    color: var(--color-text-faint);
    font-family: var(--font-mono);
    font-size: 0.625rem;
    font-weight: 600;
    letter-spacing: 0.08em;
    text-transform: uppercase;
  }

  .raw-action {
    display: inline-flex;
    align-items: center;
    gap: 0.25rem;
    padding: 0.125rem 0.375rem;
    border: 0;
    border-radius: var(--radius-control);
    background: transparent;
    color: var(--color-text-muted);
    font: inherit;
    font-size: 0.75rem;
    cursor: pointer;
  }

  .raw-action:hover {
    background: var(--color-hover);
    color: var(--color-text);
  }

  .raw-action:focus-visible {
    outline: none;
    box-shadow: var(--focus-ring-accent);
  }

  /* Mirrors MarkdownCodeBlock's `.markdown-code-pre` register. */
  .raw-json {
    margin: 0;
    padding: 0.875rem;
    overflow: auto;
    color: var(--color-text);
    font-family: var(--font-mono);
    font-size: 0.75rem;
    line-height: 1.55;
    white-space: pre;
  }

  .raw-json code {
    font-family: inherit;
  }
</style>
