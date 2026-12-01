/**
 * The bounded-subset markdown tokenizer (feature 011-ai-assistant; research.md D-011 "Render
 * markdown with an in-repo bounded-subset parser; add no dependency"; D-011a "the parser lives
 * at `src/lib/markdown/`"). `parseBlocks(src)` turns one COMPLETE markdown string into the
 * `Block[]` tree `./types` declares — the shape `./stream.ts` (T011) reuses as its
 * `sealedBlocks`/`openBlocks` while a turn is still arriving, and the shape the eventual
 * recursive-Svelte renderer walks. This module never streams and never mutates external state:
 * `parseBlocks` is a pure function of its input string.
 *
 * **Scope is fixed by D-011's in-scope/out-of-scope table, not by guessing at CommonMark
 * coverage.** In scope: ATX headings `#`-`######`, paragraphs with soft breaks, unordered
 * (`-`/`*`) and ordered (`1.`/`1)`) tight lists, GFM tables (header + alignment-colon delimiter
 * + body, cells holding inline spans per D-008), fenced code with an info string, inline code,
 * strong/em (nestable), inline links, and blockquotes containing block content. Everything else
 * (raw HTML, `<script>`, images, reference-link definitions, setext headings, bare-URL
 * autolinking, …) is deliberately unrecognized: **an out-of-scope construct always degrades to
 * one `{type:'text'}` leaf carrying its exact literal source** (data-model.md §3) — never
 * partially-parsed markup, never dropped, never executed. This is what keeps the renderer
 * `{@html}`-free by construction: nothing this module produces can round-trip back into markup.
 *
 * **Classification happens here, not in a later pass.** Every inline link this module finds is
 * handed to `./links.ts`'s `classifyHref` immediately, so `parseBlocks`'s output is already
 * fully decided: `'item'` becomes an `itemRef` node (`uri` carried byte-for-byte, D-009),
 * `'external'` becomes a `link` node, and `'unsafe'` degrades the ENTIRE `[label](href)` source
 * — brackets and parens included — to one literal text span, exactly like every other
 * out-of-scope construct.
 *
 * **Structure — block scanner, then inline parser, kept deliberately separate** so `./stream.ts`
 * (T011) can lean on either half independently: {@link scanBlocks} walks a document's lines
 * top-down, deciding block identity one line at a time via {@link detectBlockKind} (also the
 * seam that lets a paragraph recognize when the NEXT line belongs to some other block and stop
 * there instead of swallowing it — the "`Title`/`---`" thematic-break case is the one this file's
 * test suite pins); {@link parseInline} is a fully self-contained, side-effect-free scanner over
 * one already-isolated text run (a paragraph's joined lines, a table cell, a list item, a link
 * label, …) with no knowledge of line boundaries at all. Both stages are exported (in addition to
 * {@link parseBlocks}) as a deliberate seam for `./stream.ts` to reuse verbatim rather than
 * re-implement — see each export's own TSDoc for the reuse contract.
 *
 * LEAF MODULE — imports only `./types` (type-only) and `./links`'s `classifyHref`; zero
 * `$lib`/`$app` imports, zero external dependencies (tasks.md "Leaf-module rule"): stays
 * importable from the standalone `tests/live/vitest.config.ts`.
 */

import { classifyHref } from './links';
import type { Block, Inline } from './types';

// ============================================================================================
// Block-level regexes — the single source of truth `scanBlocks`'s dispatch and the paragraph
// interrupter below both read from, so the two never drift apart.
//
// Every block-marker regex below tolerates 0-3 leading spaces (CommonMark's indentation rule;
// rule and table lines are matched trimmed instead). This is load-bearing, not leniency:
// bm-php's `aws-claude-tools.php` emits a `" \n\n "` data chunk after every tool round, so the
// model's next text — very often an opening `## Heading` — lands one space into its line.
// ============================================================================================

/** ATX heading: 1-6 `#` then at least one space then the (possibly empty) heading text. */
const HEADING_RE = /^ {0,3}(#{1,6})\s+(.*)$/;

/** A bare thematic-break line: 3+ `-` or 3+ `*`, and nothing else (checked against the
 *  TRIMMED line — D-011's "unconditionally a thematic break", including directly under an
 *  active paragraph line, where the bounded grammar has no setext-heading reading to compete
 *  with it). */
const RULE_RE = /^(?:-{3,}|\*{3,})$/;

/** Opening code fence: 3+ backticks then an optional info string running to end of line. */
const FENCE_OPEN_RE = /^ {0,3}`{3,}(.*)$/;

/** A line that is only a closing code fence (checked against the trimmed line) — 3+ backticks
 *  and nothing else; the exact backtick count need not match the opener (untested edge, kept
 *  lenient on purpose). */
const FENCE_CLOSE_RE = /^`{3,}$/;

/** A blockquote-prefixed line: a leading `>`, optionally followed by one space, stripped to
 *  recover that line's content for recursive block scanning. */
const QUOTE_PREFIX_RE = /^ {0,3}>\s?(.*)$/;

/** An unordered list item: `-` or `*`, at least one space, then the item's inline content. */
const UNORDERED_ITEM_RE = /^ {0,3}[-*]\s+(.*)$/;

/** An ordered list item: one or more digits, `.` or `)`, at least one space, then the item's
 *  inline content. The actual digits are never read back out — `Block`'s `list.ordered` is a
 *  boolean, not a start number. */
const ORDERED_ITEM_RE = /^ {0,3}\d+[.)]\s+(.*)$/;

/** A GFM table delimiter cell: an optional leading `:`, one or more `-`, an optional trailing
 *  `:` (alignment colons tolerated and otherwise ignored — this grammar carries no alignment
 *  field). */
const DELIMITER_CELL_RE = /^:?-+:?$/;

// ============================================================================================
// parseBlocks — the module's sole reason to exist
// ============================================================================================

/**
 * Parses one COMPLETE markdown string into a `Block[]` document tree over the bounded grammar
 * this module's header comment scopes (D-011). Total: never throws, and every byte of `src`
 * that is not part of a recognized in-scope construct survives verbatim as literal text — the
 * function cannot lose input, only reclassify it.
 *
 * This is a whole-document parser with no notion of "more input might still arrive": callers
 * that need progressive, streaming-safe rendering of a growing string use `./stream.ts` (T011),
 * which calls back into this module's exports rather than re-implementing block/inline scanning.
 *
 * @param src - a complete markdown string (e.g. one fully-arrived assistant answer, or —
 *   per `./stream.ts`'s `finalize` contract — the full accumulated text of a turn that has
 *   ended).
 * @returns the parsed block tree, in document order.
 */
export function parseBlocks(src: string): Block[] {
  return scanBlocks(splitLines(src));
}

/**
 * Splits a markdown string into lines on `\n`, dropping exactly one trailing empty element
 * produced by a final trailing newline (the universal shape of every fixture and test input
 * this module sees) — so a single blank *separator* line (`"a\n\nb"`) and a merely
 * newline-terminated document (`"a\n"`) are told apart correctly. A string with no trailing
 * newline is left exactly as `String.prototype.split` returns it.
 */
function splitLines(src: string): string[] {
  const lines = src.split('\n');
  if (src.endsWith('\n')) {
    lines.pop();
  }
  return lines;
}

function isBlankLine(line: string): boolean {
  return line.trim().length === 0;
}

// ============================================================================================
// Block scanner
// ============================================================================================

/**
 * The kinds {@link detectBlockKind} can name a line's block as. `'paragraph'` is the default —
 * every line that does not positively match one of the other constructs.
 */
type BlockKind =
  'heading' | 'rule' | 'fence' | 'quote' | 'list' | 'table' | 'paragraph';

/**
 * Walks `lines` top-down, producing one `Block` per recognized construct (blank lines are pure
 * separators and never produce a block of their own). Reused in two places: as the top-level
 * entry point from {@link parseBlocks}, and recursively by {@link parseQuote} to parse a
 * blockquote's stripped interior — a blockquote's content is simply "the same grammar, scanned
 * again over fewer lines" (D-011's "quote.blocks: Block[]" note), which this recursion gets for
 * free rather than as a second implementation.
 *
 * Exported (beyond `parseBlocks`) as a seam for `./stream.ts`: parsing the SEALED prefix of a
 * growing document is exactly "call `scanBlocks` again over more lines", so the streaming layer
 * can reuse this directly instead of re-deriving block dispatch.
 *
 * @param lines - already split on `\n`, with no trailing artifact from a final newline (see
 *   {@link splitLines}); for blockquote content, already stripped of its leading `>` markers.
 */
export function scanBlocks(lines: string[]): Block[] {
  const blocks: Block[] = [];
  let i = 0;

  while (i < lines.length) {
    if (isBlankLine(lines[i])) {
      i += 1;
      continue;
    }

    const kind = detectBlockKind(lines, i);
    const { block, next } = parseBlockAt(kind, lines, i);
    blocks.push(block);
    i = next;
  }

  return blocks;
}

/**
 * Classifies the block construct starting at `lines[i]`, without consuming anything. This is
 * the SINGLE place that decides block identity — both {@link scanBlocks}'s top-level dispatch
 * and {@link parseParagraph}'s continuation check call it, so a line is always classified
 * identically regardless of which caller asks. That sharing is what makes the
 * "`Title`\n`---`" case (a bare thematic-break line ends an in-progress paragraph rather than
 * being swallowed as a soft-break continuation, or worse, promoting the paragraph to a setext
 * heading — D-011 excludes setext entirely) fall out of the design rather than needing a
 * special case: `detectBlockKind` says `'rule'` for that line no matter who is asking.
 *
 * A table additionally requires `lines[i + 1]` to already be a valid delimiter row — a header
 * candidate with no delimiter row is never classified `'table'` (it degrades to ordinary
 * paragraph text, per D-010's "held until the delimiter row arrives" read onto a
 * whole-document parse: here there either IS a next line completing it, or there never will
 * be).
 */
function detectBlockKind(lines: string[], i: number): BlockKind {
  const line = lines[i];

  if (HEADING_RE.test(line)) {
    return 'heading';
  }

  if (RULE_RE.test(line.trim())) {
    return 'rule';
  }

  if (FENCE_OPEN_RE.test(line)) {
    return 'fence';
  }

  if (QUOTE_PREFIX_RE.test(line)) {
    return 'quote';
  }

  if (UNORDERED_ITEM_RE.test(line) || ORDERED_ITEM_RE.test(line)) {
    return 'list';
  }

  if (
    looksLikeTableRow(line) &&
    i + 1 < lines.length &&
    isDelimiterRow(lines[i + 1])
  ) {
    return 'table';
  }

  return 'paragraph';
}

function parseBlockAt(
  kind: BlockKind,
  lines: string[],
  i: number
): { block: Block; next: number } {
  switch (kind) {
    case 'heading':
      return parseHeading(lines, i);
    case 'rule':
      return { block: { type: 'rule' }, next: i + 1 };
    case 'fence':
      return parseFence(lines, i);
    case 'quote':
      return parseQuote(lines, i);
    case 'list':
      return parseList(lines, i);
    case 'table':
      return parseTable(lines, i);
    case 'paragraph':
      return parseParagraph(lines, i);
  }
}

function parseHeading(
  lines: string[],
  i: number
): { block: Block; next: number } {
  const match = HEADING_RE.exec(lines[i]);
  if (!match) {
    // Unreachable given detectBlockKind already matched HEADING_RE — guarded instead of
    // asserted so this function stays total under future refactors.
    return parseParagraph(lines, i);
  }

  const level = match[1].length as 1 | 2 | 3 | 4 | 5 | 6;
  return {
    block: { type: 'heading', level, spans: parseInline(match[2].trimEnd()) },
    next: i + 1
  };
}

/**
 * Consumes a fenced code block from its opening fence (`` ``` `` or `` ```info ``) through its
 * closing fence, or through end-of-document when no closing fence ever arrives (D-010: an
 * unclosed fence runs to end of input — the same reading applied here to a complete string).
 * Content lines are carried completely UNPARSED and RAW (leading/trailing whitespace preserved
 * byte-for-byte) and joined with `\n`; the closing fence line itself contributes nothing to
 * `text`. Nothing inside — however markdown-shaped — is ever read as a nested construct.
 */
function parseFence(
  lines: string[],
  i: number
): { block: Block; next: number } {
  const open = FENCE_OPEN_RE.exec(lines[i]);
  const info = open ? open[1].trim() : '';

  const contentLines: string[] = [];
  let j = i + 1;
  while (j < lines.length && !FENCE_CLOSE_RE.test(lines[j].trim())) {
    contentLines.push(lines[j]);
    j += 1;
  }

  const next = j < lines.length ? j + 1 : j;
  const text = contentLines.join('\n');

  return {
    block: info ? { type: 'code', info, text } : { type: 'code', text },
    next
  };
}

/**
 * Consumes every consecutive `>`-prefixed line, strips the marker (and at most one following
 * space) from each, and re-runs {@link scanBlocks} over the stripped interior — so a
 * blockquote's content supports the FULL block grammar (a nested heading, a multi-line
 * paragraph with its own soft-break folding, …), not just a single paragraph. There is
 * deliberately no lazy-continuation reading (an unprefixed line always ends the quote): the
 * bounded grammar's "`> ` prefixed lines" rule is read literally.
 */
function parseQuote(
  lines: string[],
  i: number
): { block: Block; next: number } {
  const inner: string[] = [];
  let j = i;

  while (j < lines.length) {
    const match = QUOTE_PREFIX_RE.exec(lines[j]);
    if (!match) {
      break;
    }
    inner.push(match[1]);
    j += 1;
  }

  return { block: { type: 'quote', blocks: scanBlocks(inner) }, next: j };
}

/**
 * Consumes a run of same-family list items (all unordered, or all ordered — the family is
 * fixed by the FIRST item's marker and never mixed mid-list). Always tight: an item is exactly
 * one line's worth of inline content, per this grammar's "no multi-line items" reading (the
 * same reading `./stream.ts`'s decisions-log entry states for the streaming case: a list ends
 * as soon as a line's own start rules out its marker).
 *
 * One or more consecutive blank lines between two items does NOT end the list: this function
 * peeks past every consecutive blank line, and if the next non-blank line still starts a
 * same-family item, the whole gap is swallowed and the (still tight) list continues — per
 * decisions-log.md's "T011→T010 — RULING: blank line between same-family list items = ONE
 * tight list" (CommonMark reads such a gap as making the one list loose, never as splitting it
 * into two lists, and this grammar renders every list tight, so one list is the faithful
 * bounded reading; it also keeps this whole-document parser in agreement with `./stream.ts`'s
 * streaming `trySealList`, which already held this line). The list still ends, exactly as
 * before, at end of document or at the first non-blank line that is not a same-family item (a
 * marker-family change, or genuinely non-list content) — that line is left completely
 * unconsumed for the caller.
 */
function parseList(lines: string[], i: number): { block: Block; next: number } {
  const ordered = ORDERED_ITEM_RE.test(lines[i]);
  const itemRe = ordered ? ORDERED_ITEM_RE : UNORDERED_ITEM_RE;

  const items: Inline[][] = [];
  let j = i;

  while (j < lines.length) {
    const match = itemRe.exec(lines[j]);
    if (match) {
      items.push(parseInline(match[1]));
      j += 1;
      continue;
    }

    if (!isBlankLine(lines[j])) {
      break;
    }

    // lines[j] opens a run of one-or-more blank lines -- peek past all of them for a
    // same-family item before ending the list here.
    let k = j;
    while (k < lines.length && isBlankLine(lines[k])) {
      k += 1;
    }
    if (k < lines.length && itemRe.test(lines[k])) {
      j = k; // swallow the gap; the next loop iteration consumes the following item
      continue;
    }
    break;
  }

  return { block: { type: 'list', ordered, items }, next: j };
}

/**
 * Consumes a GFM table already confirmed by {@link detectBlockKind} to have a valid delimiter
 * row at `lines[i + 1]`. Every row (header and body) is split on `|` — one leading and one
 * trailing pipe are optional and stripped when present — with each cell's content parsed as
 * `Inline[]` via {@link parseInline} (D-008: cells hold spans, not strings, since live answers
 * put links inside them). Every body row is normalized to exactly `head.length` cells via
 * {@link normalizeRowLength}. Body-row consumption stops at the first blank line, the first
 * line that does not itself look like a table row, or end of document.
 */
function parseTable(
  lines: string[],
  i: number
): { block: Block; next: number } {
  const head = splitTableCells(lines[i]).map((cell) => parseInline(cell));
  const columns = head.length;

  const rows: Inline[][][] = [];
  let j = i + 2; // skip the header row and the delimiter row

  while (
    j < lines.length &&
    !isBlankLine(lines[j]) &&
    looksLikeTableRow(lines[j])
  ) {
    const cells = splitTableCells(lines[j]).map((cell) => parseInline(cell));
    rows.push(normalizeRowLength(cells, columns));
    j += 1;
  }

  return { block: { type: 'table', head, rows }, next: j };
}

/**
 * Consumes consecutive non-blank lines that {@link detectBlockKind} does NOT independently
 * classify as some other construct, joins them with a single space (D-011's soft-break rule:
 * one `\n` between two paragraph lines folds to one space in the text run, never a literal
 * `\n` and never a dedicated line-break node — `./types.ts`'s `Inline` union has none), and
 * parses the joined text once via {@link parseInline}. A paragraph therefore ends at whichever
 * comes first: a blank line, end of document, or a line that `detectBlockKind` would classify
 * as `'heading'`, `'rule'`, `'fence'`, `'quote'`, `'list'`, or `'table'` — the mechanism the
 * "`Title`\n`---`" thematic-break test exercises.
 */
function parseParagraph(
  lines: string[],
  i: number
): { block: Block; next: number } {
  const collected = [lines[i]];
  let j = i + 1;

  while (
    j < lines.length &&
    !isBlankLine(lines[j]) &&
    detectBlockKind(lines, j) === 'paragraph'
  ) {
    collected.push(lines[j]);
    j += 1;
  }

  return {
    block: { type: 'paragraph', spans: parseInline(collected.join(' ')) },
    next: j
  };
}

// ---- table cell helpers --------------------------------------------------------------------

/** A line is a table-row CANDIDATE once it carries at least one `|` — the cheap, sufficient
 *  test given this grammar's tables are always pipe-delimited (matching every observed and
 *  tested shape); the delimiter-row check is what actually confirms a table. */
function looksLikeTableRow(line: string): boolean {
  return line.includes('|');
}

/** Splits one table row into its raw cell strings: strips at most one leading and one trailing
 *  `|` (both optional, present in every tested shape), then splits the remainder on `|` and
 *  trims each piece. No support for an escaped `\|` inside a cell — unobserved, out of this
 *  grammar's bound. */
function splitTableCells(line: string): string[] {
  let content = line.trim();
  if (content.startsWith('|')) {
    content = content.slice(1);
  }
  if (content.endsWith('|')) {
    content = content.slice(0, -1);
  }
  return content.split('|').map((cell) => cell.trim());
}

/** A delimiter row is confirmed once every cell (per {@link splitTableCells}) matches
 *  {@link DELIMITER_CELL_RE} — dashes with optional alignment colons — and there is at least
 *  one cell at all. */
function isDelimiterRow(line: string): boolean {
  const cells = splitTableCells(line);
  return (
    cells.length > 0 && cells.every((cell) => DELIMITER_CELL_RE.test(cell))
  );
}

/** Pads a short row with empty cells (`[]`) or truncates a long one, so every row in
 *  `table.rows` always has exactly `head.length` cells (the invariant `./types.ts` documents
 *  and `./stream.ts` also maintains for a row sealed mid-stream). */
function normalizeRowLength(
  cells: Inline[][],
  targetLength: number
): Inline[][] {
  if (cells.length === targetLength) {
    return cells;
  }
  if (cells.length > targetLength) {
    return cells.slice(0, targetLength);
  }
  const padded = cells.slice();
  while (padded.length < targetLength) {
    padded.push([]);
  }
  return padded;
}

// ============================================================================================
// Inline parser
// ============================================================================================

/**
 * Parses ONE already-isolated, complete text run — a paragraph's soft-break-joined lines, a
 * table cell, a list item's content, a link's label, the interior of `**`/`*`/`_` — into
 * `Inline[]`, folding every adjacent literal character into a single merged `text` node rather
 * than one node per character or per failed-match attempt. Knows nothing about line boundaries,
 * blocks, or streaming; recurses into itself for nested spans (`spans` fields on `strong`,
 * `em`, `link`, `itemRef`, and a link's own label).
 *
 * **Total by construction**: every character either joins a recognized construct (code span,
 * strong, em, link/itemRef) or falls into the running literal-text buffer — there is no input
 * this function fails to account for, which is exactly what makes every out-of-scope or
 * unterminated construct degrade to its own literal source rather than vanish (D-011).
 * Delimiters that never find a matching closer (an unterminated backtick, `**`, `*`/`_`, or an
 * unresolved `[...]` that is not immediately followed by `(...)`) fall through to the literal
 * buffer one character at a time and so reconstruct verbatim.
 *
 * **Link/image handling, in one place:** a `[label](href)` match is classified via
 * `./links.ts`'s `classifyHref` — `'item'` produces an `itemRef` node (`uri` carried verbatim,
 * never decoded — D-009), `'external'` produces a `link` node, and `'unsafe'` degrades the
 * WHOLE matched source (brackets and parens included) to literal text, exactly like every other
 * degradation. An `!` immediately followed by a successful `[label](href)` match — an image —
 * is a harder rule than the href-based ones: regardless of what the href would otherwise
 * classify as, the ENTIRE `![label](href)` source (the leading `!` included) degrades to
 * literal text unconditionally, because images are out of scope outright (D-011), not merely
 * scheme-gated.
 *
 * A link's parenthesized target is matched against the FIRST `)` following its `(` — this
 * grammar does not balance nested parens inside an href (recorded in
 * `tokenize.test.ts`'s own comments: no tested href ever contains one).
 *
 * Exported (beyond `parseBlocks`) as a seam for `./stream.ts`'s inline hold-back layer: once
 * that layer has computed the safe-to-show prefix of a text run (the cutoff before the earliest
 * still-unterminated opener), rendering that prefix is exactly "call `parseInline` on it" —
 * reusing this scanner rather than a second one.
 *
 * @param text - one complete, already-isolated text run. Never itself split across a block
 *   boundary or a still-arriving chunk.
 * @returns the run's inline span tree, in source order.
 */
export function parseInline(text: string): Inline[] {
  const nodes: Inline[] = [];
  let buffer = '';
  let i = 0;

  const flush = (): void => {
    if (buffer.length > 0) {
      nodes.push({ type: 'text', text: buffer });
      buffer = '';
    }
  };

  while (i < text.length) {
    const ch = text[i];

    if (ch === '`') {
      const close = text.indexOf('`', i + 1);
      if (close !== -1) {
        flush();
        nodes.push({ type: 'code', text: text.slice(i + 1, close) });
        i = close + 1;
        continue;
      }
      buffer += ch;
      i += 1;
      continue;
    }

    if (ch === '*' && text[i + 1] === '*') {
      const close = text.indexOf('**', i + 2);
      if (close !== -1) {
        flush();
        nodes.push({
          type: 'strong',
          spans: parseInline(text.slice(i + 2, close))
        });
        i = close + 2;
        continue;
      }
      buffer += ch;
      i += 1;
      continue;
    }

    if (ch === '*' || ch === '_') {
      const close = text.indexOf(ch, i + 1);
      if (close !== -1) {
        flush();
        nodes.push({
          type: 'em',
          spans: parseInline(text.slice(i + 1, close))
        });
        i = close + 1;
        continue;
      }
      buffer += ch;
      i += 1;
      continue;
    }

    if (ch === '!' && text[i + 1] === '[') {
      const image = matchLinkGrammar(text, i + 1);
      if (image) {
        // Images are out of scope unconditionally (D-011) — the whole source, leading `!`
        // included, is literal text regardless of what the href would otherwise classify as.
        buffer += text.slice(i, image.end);
        i = image.end;
        continue;
      }
      buffer += ch;
      i += 1;
      continue;
    }

    if (ch === '[') {
      const link = matchLinkGrammar(text, i);
      if (link) {
        const classification = classifyHref(link.href);
        if (classification === 'unsafe') {
          buffer += text.slice(i, link.end);
        } else {
          flush();
          const spans = parseInline(link.label);
          nodes.push(
            classification === 'item'
              ? { type: 'itemRef', uri: link.href, spans }
              : { type: 'link', href: link.href, spans }
          );
        }
        i = link.end;
        continue;
      }
      buffer += ch;
      i += 1;
      continue;
    }

    buffer += ch;
    i += 1;
  }

  flush();
  return nodes;
}

/**
 * Attempts to match the inline link grammar `[label](href)` starting at `text[openBracket]`
 * (which must be `[`). Requires the closing `]` to be immediately followed by `(`, and the href
 * to run to the FIRST `)` after that `(` (no nested-paren balancing — see {@link parseInline}'s
 * TSDoc). Returns `null` on any failure to match (no closing `]`, `]` not immediately followed
 * by `(`, or no closing `)`) so the caller can fall back to treating `[` as a literal character.
 *
 * @param openBracket - the index of the `[` to attempt a match from.
 * @returns the matched `label`/`href` and the index one past the closing `)`, or `null`.
 */
function matchLinkGrammar(
  text: string,
  openBracket: number
): { label: string; href: string; end: number } | null {
  const closeBracket = text.indexOf(']', openBracket + 1);
  if (closeBracket === -1) {
    return null;
  }

  if (text[closeBracket + 1] !== '(') {
    return null;
  }

  const closeParen = text.indexOf(')', closeBracket + 2);
  if (closeParen === -1) {
    return null;
  }

  return {
    label: text.slice(openBracket + 1, closeBracket),
    href: text.slice(closeBracket + 2, closeParen),
    end: closeParen + 1
  };
}
