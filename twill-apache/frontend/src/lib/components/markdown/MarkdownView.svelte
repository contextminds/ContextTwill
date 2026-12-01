<script lang="ts">
  /**
   * MarkdownView — renders a bounded-subset markdown token tree (`Block[]`, `$lib/markdown`) as
   * real semantic HTML (feature 011-ai-assistant, T026). The entry point of
   * `src/lib/components/markdown/`: `MarkdownTable.svelte`/`MarkdownCodeBlock.svelte` (T027) and
   * `ItemRefLink.svelte` (T028) are internal implementation details rendered THROUGH this
   * component — no other file imports them directly
   * (`MarkdownView.svelte.test.ts`'s header docblock; decisions-log.md "T017"/"T018–T021").
   *
   * Props: `{ blocks: Block[]; onItemRef: (uri: string) => void }`. Presentational only — no
   * store import (decisions-log.md "T017" point 2). `onItemRef` threads down to `ItemRefLink`
   * unchanged, called with an `itemRef`'s `uri` byte-for-byte. Consumers pass
   * `[...sealedBlocks, ...openBlocks]` (`$lib/markdown`'s streaming guidance); the open tail is
   * wholly replaced every tick, never diffed by this component — plain index keys on every
   * `{#each}` below are therefore sufficient (no stable id exists on a `Block`/`Inline` node, and
   * none is needed).
   *
   * Dispatch is two `{#snippet}`s — `blockView(block)` over the nine `Block` variants and
   * `inlineView(spans)` over the five `Inline` variants — mirroring the recursive `{#snippet row}`
   * pattern in `src/lib/components/library/FolderTreeRow.svelte`. `blockView` calls `inlineView`
   * for a block's own spans and calls ITSELF for `quote.blocks`; `inlineView` calls itself for
   * nested `strong`/`em`/`itemRef`/`link` spans (an `Inline` can never contain a `Block`, so the
   * recursion is one-directional block->inline, never the reverse — "mutually recursive" here
   * names the overall block/inline dispatch technique, not a literal two-way call in every leaf).
   * Every text leaf reaches the DOM through ordinary `{text}` interpolation — there is no
   * `{@html}` anywhere in this tree, which is also why the token union (`$lib/markdown/types.ts`)
   * carries no raw-HTML/script node: an out-of-scope construct is already reduced to a `text` leaf
   * before it ever reaches this component (D-011).
   *
   * Renders NOTHING (zero DOM nodes) for `blocks: []` — there is no wrapping element at the
   * template root, so an empty document costs nothing in the tree and no root class exists to
   * hang global spacing off of; each block-level element this component owns instead carries its
   * own trailing `margin-bottom` for vertical rhythm (mirrors `ItemDetailPanel.svelte`'s
   * `.panel-scroller` convention: "a plain block-flow scroller, so each child's own margin-bottom
   * supplies vertical rhythm" — deliberately not a flex `gap`, which would need a wrapper this
   * component's empty-render contract forbids). The `table`/`code` cases delegate their own
   * content to a child component this file does not own the styling of, so THOSE two cases alone
   * get one thin `.md-block-gap` wrapper div here purely to carry the same trailing margin — a
   * targeted exception, not a general per-block wrapper.
   *
   * Sibling seam actually consumed (decisions-log.md "T017" point 3 lists the default): the
   * snippet-passing seam. `MarkdownTable` takes `{ block, inline }` where `inline` IS this
   * component's own `inlineView` snippet passed by reference, so a table cell's spans render
   * through the exact same dispatch (and pick up this component's own scoped `strong`/`em`/`code`/
   * `a` styles, since Svelte scopes a snippet's markup to its DEFINING component regardless of
   * where it is ultimately rendered) with no circular import between the two files.
   * `MarkdownCodeBlock` takes `{ block }` (the fence is opaque to this component — its `text` is
   * never parsed, however markdown-looking). `ItemRefLink` takes `{ uri, onItemRef, children }`;
   * this component supplies the reference's label spans as `ItemRefLink`'s implicit `children`.
   */
  import type { Block, Inline } from '$lib/markdown';

  import MarkdownTable from './MarkdownTable.svelte';
  import MarkdownCodeBlock from './MarkdownCodeBlock.svelte';
  import ItemRefLink from './ItemRefLink.svelte';

  let {
    blocks,
    onItemRef
  }: {
    blocks: Block[];
    onItemRef: (uri: string) => void;
  } = $props();
</script>

{#snippet blockView(block: Block)}
  {#if block.type === 'heading'}
    {#if block.level === 1}
      <h1 class="md-heading">{@render inlineView(block.spans)}</h1>
    {:else if block.level === 2}
      <h2 class="md-heading">{@render inlineView(block.spans)}</h2>
    {:else if block.level === 3}
      <h3 class="md-heading">{@render inlineView(block.spans)}</h3>
    {:else if block.level === 4}
      <h4 class="md-heading">{@render inlineView(block.spans)}</h4>
    {:else if block.level === 5}
      <h5 class="md-heading">{@render inlineView(block.spans)}</h5>
    {:else}
      <h6 class="md-heading">{@render inlineView(block.spans)}</h6>
    {/if}
  {:else if block.type === 'paragraph'}
    <p class="md-paragraph">{@render inlineView(block.spans)}</p>
  {:else if block.type === 'list'}
    {#if block.ordered}
      <ol class="md-list">
        {#each block.items as item, i (i)}
          <li>{@render inlineView(item)}</li>
        {/each}
      </ol>
    {:else}
      <ul class="md-list">
        {#each block.items as item, i (i)}
          <li>{@render inlineView(item)}</li>
        {/each}
      </ul>
    {/if}
  {:else if block.type === 'table'}
    <div class="md-block-gap">
      <MarkdownTable {block} inline={inlineView} />
    </div>
  {:else if block.type === 'code'}
    <div class="md-block-gap">
      <MarkdownCodeBlock {block} />
    </div>
  {:else if block.type === 'quote'}
    <blockquote class="md-quote">
      {#each block.blocks as nested, i (i)}
        {@render blockView(nested)}
      {/each}
    </blockquote>
  {:else if block.type === 'rule'}
    <hr class="md-rule" />
  {/if}
{/snippet}

{#snippet inlineView(spans: Inline[])}
  {#each spans as span, i (i)}
    {#if span.type === 'text'}
      {span.text}
    {:else if span.type === 'strong'}
      <strong>{@render inlineView(span.spans)}</strong>
    {:else if span.type === 'em'}
      <em>{@render inlineView(span.spans)}</em>
    {:else if span.type === 'code'}
      <code>{span.text}</code>
    {:else if span.type === 'itemRef'}
      <ItemRefLink uri={span.uri} {onItemRef}
        >{@render inlineView(span.spans)}</ItemRefLink
      >
    {:else if span.type === 'link'}
      <!-- eslint-disable-next-line svelte/no-navigation-without-resolve -- href is an arbitrary external URL classified by $lib/markdown/links.ts (http(s):/mailto:), never one of this app's own routes; resolve() only type-checks this app's internal route manifest (see auth/InlineLink.svelte) and cannot accept model-authored external content. -->
      <a href={span.href} target="_blank" rel="noopener noreferrer"
        >{@render inlineView(span.spans)}</a
      >
    {/if}
  {/each}
{/snippet}

{#each blocks as block, i (i)}
  {@render blockView(block)}
{/each}

<style>
  /* Heading ramp (design-notes.md "Rich content": "headings h2 14px / h3 12.5px both 700"; task
     text: "h1 above h2's size"; tokens.md "Typography": "-0.01em on headings", and the dense
     half-pixel ramp `10, 10.5, 11, 11.5, 12, 12.5, 13, 13.5, 14, 15, 16` these six sizes are all
     drawn from). h4-h6 continue the same ramp downward — the model rarely emits them, but the
     token tree supports all six levels (data-model.md §3), so the ramp stays monotonic and
     internally consistent rather than repeating h3's size for every level beyond it. */
  .md-heading {
    margin: 0 0 0.75rem;
    color: var(--color-text);
    font-weight: 700;
    line-height: 1.3;
    letter-spacing: -0.01em;
  }

  h1.md-heading {
    font-size: 1rem; /* 16px */
  }

  h2.md-heading {
    font-size: 0.875rem; /* 14px */
  }

  h3.md-heading {
    font-size: 0.78125rem; /* 12.5px */
  }

  h4.md-heading {
    font-size: 0.75rem; /* 12px */
  }

  h5.md-heading {
    font-size: 0.71875rem; /* 11.5px */
  }

  h6.md-heading {
    font-size: 0.6875rem; /* 11px */
  }

  /* Body prose register shared by paragraphs, list text and blockquote text (design-notes.md
     "Rich content": "paragraphs 13px/1.65 in muted text"; lists/quotes reuse the same prose
     metric — the notes only restate size/leading for paragraphs, not per construct). */
  .md-paragraph,
  .md-list,
  .md-quote {
    color: var(--color-text-muted);
    font-size: 0.8125rem; /* 13px */
    line-height: 1.65;
  }

  .md-paragraph {
    margin: 0 0 0.75rem;
  }

  /* "bullets paddingLeft 18, gap 4" (design-notes.md "Rich content"); ordered lists reuse the
     identical metrics, native `<ol>` markers already come free (see the DOM-contract test file's
     own note: "numeric markers come free with the real tag — a STRUCTURE pin, not a computed
     list-style pin"). */
  .md-list {
    margin: 0 0 0.75rem;
    padding-inline-start: 1.125rem; /* 18px */
  }

  .md-list > li + li {
    margin-top: 0.25rem; /* 4px gap between items */
  }

  /* Blockquote + rule "styled modestly per prototype" (design-notes.md) — a soft leading border
     and a plain 1px divider, no further ornamentation. */
  .md-quote {
    margin: 0 0 0.75rem;
    padding-inline-start: 0.75rem;
    border-inline-start: 2px solid var(--color-border);
  }

  .md-rule {
    margin: 0.75rem 0;
    border: none;
    border-top: 1px solid var(--color-border);
  }

  /* The one generic wrapper in this file (component header) — carries vertical rhythm for the
     two block kinds this component delegates entirely to a child component (`MarkdownTable`,
     `MarkdownCodeBlock`), neither of which applies its own trailing margin. */
  .md-block-gap {
    margin-bottom: 0.75rem;
  }

  /* strong/em/code/a are plain (non-`svelte:element`) static tags, so these type selectors match
     regardless of nesting depth — including inside a table cell rendered by `MarkdownTable`
     through the `inline` snippet seam (component header). */
  strong {
    /* "bold is a brightness step, not just weight" (tokens.md "Typography") — weight 600 AND the
       recolor from muted to full text IS the emphasis device; weight alone loses most of it. */
    color: var(--color-text);
    font-weight: 600;
  }

  em {
    font-style: italic;
  }

  code {
    /* design-notes.md "Rich content" pins only the font family for inline code — no
       background/padding is specified, so none is invented here. */
    font-family: var(--font-mono);
  }

  a {
    /* No `:focus-visible` override here (mirrors `ItemDetailPanel.svelte`'s identical reasoning)
       — falls back to the app's global `:focus-visible` ring (src/app.css). */
    color: var(--color-accent);
    text-decoration: underline;
  }
</style>
