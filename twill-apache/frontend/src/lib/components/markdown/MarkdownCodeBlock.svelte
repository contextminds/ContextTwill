<script lang="ts">
  /**
   * MarkdownCodeBlock — renders one `Block` of type `'code'` (a fenced code block) as a
   * real `<pre><code>` (feature 011-ai-assistant, T027; design-notes.md "Rich content";
   * `$lib/markdown/types.ts`'s `code` block doc). One of the leaf renderers `MarkdownView`
   * (T026) dispatches to for a `'code'` block — never mounted or imported on its own.
   *
   * "Renders at the opening fence, contents stream inside" (this task's own text) is the
   * STORE/stream machine's behavior, not this component's: `$lib/markdown/stream.ts` (D-010)
   * treats a fenced code block as identity-stable as soon as its opening fence is complete,
   * so the block already exists in the caller's `openBlocks`/`sealedBlocks` from that point
   * on, and `block.text` simply grows tick to tick while the SAME block reference keeps
   * getting re-rendered. This component has no streaming awareness of its own — it just
   * renders whatever `text` it is currently given.
   *
   * `text` reaches the DOM through plain `{text}` interpolation only — never parsed as
   * markdown however markdown-like it looks, and never `{@html}` (D-011): a fence's contents
   * are always literal.
   *
   * `info` (the fence's language tag, e.g. ` ```ts ` -> `'ts'`) is optional. Neither
   * design-notes.md nor tokens.md pin an exact treatment for it ("your call" per this task's
   * dispatch) — implemented here as a small mono uppercase eyebrow above the code, using the
   * same "label register" tokens.md names for section eyebrows/table headers elsewhere
   * (mono, uppercase, wide letter-spacing), rendered as ordinary visible text (not
   * `aria-hidden`) since the language name is meaningful content, not decoration.
   */
  import type { Block } from '$lib/markdown';

  let {
    block
  }: {
    block: Extract<Block, { type: 'code' }>;
  } = $props();
</script>

<div class="markdown-code" data-testid="markdown-code-block">
  {#if block.info}
    <div class="markdown-code-info">{block.info}</div>
  {/if}
  <pre class="markdown-code-pre"><code>{block.text}</code></pre>
</div>

<style>
  .markdown-code {
    border-radius: var(--radius-surface); /* tokens.md "Radii and spacing" */
    background: var(
      --color-surface-alt
    ); /* no design doc pins a code-block treatment (component header) — tokens reused by
      analogy with the table header register (tokens.md "table header cells") */
  }

  .markdown-code-info {
    padding: 0.5rem 0.875rem 0; /* 8px 14px 0 — aligns with .markdown-code-pre's own padding */
    color: var(--color-text-faint);
    font-family: var(--font-mono);
    font-size: 0.625rem; /* 10px — a lower register than the 11px table header eyebrow */
    font-weight: 600;
    letter-spacing: 0.08em; /* tokens.md "label register" (0.06-0.1em) */
    text-transform: uppercase;
  }

  .markdown-code-pre {
    margin: 0;
    padding: 0.875rem; /* 14px */
    overflow-x: auto;
    color: var(--color-text);
    font-family: var(--font-mono);
    font-size: 0.8125rem; /* 13px — matches the "paragraphs 13px" prose register */
    line-height: 1.55;
    white-space: pre;
  }

  .markdown-code-pre code {
    /* The UA stylesheet gives <code> its own `font-family: monospace`, which would
       otherwise win over the inherited --font-mono (a directly-matched UA rule beats an
       inherited value regardless of specificity) — restated explicitly here. */
    font-family: inherit;
  }
</style>
