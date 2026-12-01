/**
 * The markdown token tree — the parsed/streamed representation of assistant answer text
 * (feature 011-ai-assistant; data-model.md §3 "Markdown token tree"; research.md D-011 "Render
 * markdown with an in-repo bounded-subset parser; add no dependency").
 *
 * `Block`/`Inline` are the ONLY vocabulary the rest of this module speaks: `./tokenize.ts`'s
 * `parseBlocks(src): Block[]` builds a tree from one complete string, `./stream.ts` carries this
 * exact `Block[]` shape as its `sealedBlocks`/`openBlocks` while a turn is still streaming
 * (data-model.md §3 `AssistantMessage.sealed`; research.md D-010), and the eventual renderer walks
 * the tree with recursive Svelte components — never `{@html}` (D-011): every leaf bottoms out in a
 * `text`/`code` node whose string reaches the DOM only through ordinary `{text}` interpolation,
 * which escapes by construction. That is also why this union carries no raw-HTML, script, or
 * line-break node kind at all: there is structurally nowhere for markup or a soft break to hide.
 *
 * Two rules apply uniformly across every variant below and are not repeated per case:
 * - **An out-of-scope construct degrades to `{type: 'text'}` carrying its exact literal source**
 *   — never partially-parsed markup, never dropped, never executed (D-011's in-scope/out-of-scope
 *   table). The union is deliberately narrow because of this: no image, raw-HTML, reference-link,
 *   or setext-heading node exists — none of those constructs can ever produce anything but a
 *   `text` leaf.
 * - **This file classifies, validates, or normalizes nothing.** `itemRef.uri` and `link.href` are
 *   opaque strings, carried exactly as `./tokenize.ts` (via `./links.ts`'s `classifyHref`) decided
 *   to hand off. This leaf module has zero imports and performs no parsing of its own, so it
 *   cannot re-derive or second-guess that decision — it only names the shape the decision fills.
 *
 * LEAF MODULE — zero `$lib`/`$app` imports (tasks.md "Leaf-module rule"): this file has no
 * imports at all (both unions are self/mutually-referencing within this one file), so every
 * sibling leaf (`tokenize.ts`, `stream.ts`, `links.ts`) that imports only from `./types` stays
 * importable from the standalone `tests/live/vitest.config.ts` (no SvelteKit runtime, no
 * `$lib`/`$app` resolution) — mirroring `src/lib/dashboard/types.ts` and `src/lib/config/types.ts`.
 * Only types live here — no parsing/derivation logic.
 */

/**
 * One block-level node. A document (or, mid-stream, the currently-safe-to-show prefix of one) is
 * a `Block[]` in document order; `quote` is the only variant that nests further `Block[]` — every
 * other variant's content is `Inline[]` (or, for `list`/`table`, arrays of `Inline[]`).
 */
export type Block =
  /** ATX heading, `#` through `######` (D-011 "in scope"). No setext form is ever produced: a
   *  `Title\n---` pair parses as a `paragraph` followed by a `rule`, never promoted to a heading
   *  — D-011 excludes setext precisely because it would retroactively reclassify an
   *  already-sealed paragraph, the construct D-010 calls out as the worst fit for streaming. */
  | { type: 'heading'; level: 1 | 2 | 3 | 4 | 5 | 6; spans: Inline[] }
  /** Plain prose. Consecutive non-blank source lines join into ONE paragraph, each soft line
   *  break folded to a single space — there is no line-break `Inline` variant, so a soft break
   *  can never round-trip back out as a literal `\n`. Two blank paragraph-separator lines (or
   *  more) both close a paragraph identically. */
  | { type: 'paragraph'; spans: Inline[] }
  /** An unordered (`-`/`*`) or ordered (`1.`/`1)`) list, always rendered TIGHT (D-010: this
   *  sidesteps the loose/tight reclassification that would otherwise retroactively re-render a
   *  whole list when a blank line appears between items while streaming). Each entry of `items`
   *  is one item's own inline content — items never carry nested block content (contrast
   *  `quote.blocks` below). */
  | { type: 'list'; ordered: boolean; items: Inline[][] }
  /** A GFM pipe table (header row + alignment-colon delimiter row + body rows). `head` and every
   *  row hold **inline spans, not strings** — D-008's live finding that real answers put links
   *  inside table cells. Every row in `rows` is normalized to exactly `head.length` cells (a
   *  short row is padded with `[]`, a long row truncated) — an invariant `./tokenize.ts` and
   *  `./stream.ts` both maintain; this type only declares the resulting shape. */
  | { type: 'table'; head: Inline[][]; rows: Inline[][][] }
  /** A fenced code block. `info` is the fence's language tag (` ```mermaid ` → `'mermaid'`),
   *  omitted when the fence carries none. `text` is the fence's contents completely UNPARSED —
   *  nothing inside it is ever read as markdown, however markdown-like it looks (D-010 "fenced
   *  code" is identity-stable at the opening fence; only `text` keeps growing while streaming). */
  | { type: 'code'; info?: string; text: string }
  /** A blockquote. `blocks` is a full nested `Block[]`, not a single paragraph — D-011's in-scope
   *  list allows arbitrary block content under `>` (e.g. a nested heading), matching
   *  data-model.md §3's explicit "quote.blocks: Block[]" note. */
  | { type: 'quote'; blocks: Block[] }
  /** A thematic break (a bare `---` or `***` line, and nothing else on that line). No other
   *  fields: a rule carries no content, and can never be a misread setext-heading underline —
   *  D-011 excludes setext headings entirely, so a bare `---`/`***` line is unconditionally a
   *  rule, never folded into a preceding paragraph. */
  | { type: 'rule' };

/**
 * One inline (character-level) span. `spans` fields nest further `Inline[]`, so emphasis/links
 * compose (`**bold with *em* inside**`, a strong-wrapped item reference, …); `text`/`code` are the
 * only leaves — every span tree bottoms out in one of those two.
 */
export type Inline =
  /** A run of literal text — the union's only leaf with no `spans`. Also the SOLE destination
   *  for every out-of-scope or degraded construct (raw HTML, a `<script>` tag, an image, a
   *  reference-link definition, an inline span a streaming safety valve gave up holding, …):
   *  carries that construct's exact source bytes, unmodified — this is what keeps the renderer
   *  script-free by construction rather than by sanitization (D-011). */
  | { type: 'text'; text: string }
  /** `**strong**` or `*em*`/`_em_` emphasis, nestable in either order. One member covers both
   *  weights — they differ only in `type`, never in shape. */
  | { type: 'strong' | 'em'; spans: Inline[] }
  /** An inline `` `code` `` span. Unlike block-level `code`, this carries only `text` — no
   *  language/info concept applies to a span, and its contents are equally unparsed. */
  | { type: 'code'; text: string }
  /** A link `./tokenize.ts` classified as an internal knowledge-base reference (`./links.ts`'s
   *  `classifyHref`, href starting `http://rknown.com/` — research.md D-009). `uri` is that href
   *  passed through **verbatim** — never decoded, re-encoded, or normalized, since live hrefs
   *  carry percent-encoding (`%2F`, `%26`, `%E2%80%93`, …) a round-trip would corrupt — and is
   *  handed to `ItemDetailPanel`'s `itemUri` prop unchanged (D-020). `spans` is the link's label
   *  content, same shape as `strong`/`em`/`link`. */
  | { type: 'itemRef'; uri: string; spans: Inline[] }
  /** An ordinary external link — href classified `'external'` by `./links.ts` (scheme-allowlisted
   *  to `http:`/`https:`/`mailto:`, D-011). A link whose href classifies `'unsafe'` (e.g. a
   *  `javascript:` scheme) never reaches this shape: the whole `[label](href)` source degrades to
   *  a `text` node instead (D-011's "anything else renders as plain text" branch). */
  | { type: 'link'; href: string; spans: Inline[] };
