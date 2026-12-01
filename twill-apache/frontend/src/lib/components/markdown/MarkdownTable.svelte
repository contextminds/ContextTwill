<script lang="ts">
  /**
   * MarkdownTable — renders one `Block` of type `'table'` (a GFM pipe table) as a real
   * `<table>` (feature 011-ai-assistant, T027; design-notes.md "Rich content" — table row;
   * `$lib/markdown/types.ts`'s `table` block doc). One of the leaf renderers `MarkdownView`
   * (T026) dispatches to for a `'table'` block — never mounted or imported on its own.
   *
   * Table cells hold `Inline[]`, not strings (D-008: live answers put links inside table
   * cells), so every `<th>`/`<td>` renders its content through the `inline` snippet the
   * parent supplies rather than re-implementing span dispatch here. This is the ONE inline
   * renderer for the whole markdown tree (decisions-log.md "T017" point 3: "the parent
   * MarkdownView passes its inline-rendering snippet") and is also what keeps this file free
   * of any import on `MarkdownView`/`ItemRefLink`, so `MarkdownView` (T026), `MarkdownTable` +
   * `MarkdownCodeBlock` (T027) and `ItemRefLink` (T028) can be implemented and Red-tested in
   * parallel with no circular dependency between them. An item-reference cell link renders as
   * a real `<button>` INSIDE its own `<td>` purely via the `inline` snippet's closure over
   * `MarkdownView`'s own `onItemRef` — this file has no callback of its own to wire.
   *
   * `block.rows` is already normalized to exactly `block.head.length` cells per row by
   * `$lib/markdown`'s tokenizer/stream machine (its own documented invariant) — this
   * component neither pads nor truncates a row itself.
   *
   * Wrapped in an `overflow-x: auto` div (design-notes.md "Rich content") so a wide table
   * scrolls horizontally inside the fixed-width reading rail instead of forcing it wider.
   *
   * PROP SURFACE (US1 backbone review, T027 finding): an earlier draft also required an
   * `onItemRef` prop "for parity with the agreed cross-task seam" even though this component
   * never read it — an item-reference link only ever reaches its callback through the
   * `inline` snippet's closure (above), never through a prop call here. Ruling: a
   * required-but-ignored prop has no real consumer and only confuses a future reader, so it
   * was dropped from the destructuring type below; `MarkdownView`'s call site was updated to
   * match (no `onItemRef={...}` passed here anymore).
   */
  import type { Snippet } from 'svelte';
  import type { Block, Inline } from '$lib/markdown';

  let {
    block,
    inline
  }: {
    block: Extract<Block, { type: 'table' }>;
    inline: Snippet<[Inline[]]>;
  } = $props();
</script>

<div class="table-scroll" data-testid="markdown-table">
  <table class="markdown-table">
    <thead>
      <tr>
        {#each block.head as spans, index (index)}
          <th scope="col">{@render inline(spans)}</th>
        {/each}
      </tr>
    </thead>
    <tbody>
      {#each block.rows as row, rowIndex (rowIndex)}
        <tr>
          {#each row as spans, cellIndex (cellIndex)}
            <td>{@render inline(spans)}</td>
          {/each}
        </tr>
      {/each}
    </tbody>
  </table>
</div>

<style>
  .table-scroll {
    overflow-x: auto;
  }

  .markdown-table {
    width: 100%;
    border-collapse: collapse;
    font-size: 0.78125rem; /* 12.5px — design-notes.md "Rich content" table register */
  }

  .markdown-table th {
    padding: 0.375rem 0.625rem; /* 6px 10px */
    border-bottom: 2px solid var(--color-border);
    background: var(--color-surface-alt); /* tokens.md "table header cells" */
    color: var(
      --color-text-faint
    ); /* tokens.md: mono eyebrows use text-faint */
    font-family: var(--font-mono);
    font-size: 0.6875rem; /* 11px */
    font-weight: 600;
    letter-spacing: 0.08em; /* tokens.md "label register" (0.06-0.1em) */
    text-align: start;
    text-transform: uppercase;
    white-space: nowrap;
  }

  .markdown-table td {
    padding: 0.375rem 0.625rem;
    border-bottom: 1px solid var(--color-border-soft); /* tokens.md "table row rules" */
    color: var(--color-text-muted);
    text-align: start;
  }

  /* "first column emphasized" — tokens.md "Colour mapping": --color-text maps to "first
     table column", every other column stays at the muted body-prose color above. */
  .markdown-table td:first-child {
    color: var(--color-text);
  }
</style>
