/**
 * The sealed-prefix / open-tail streaming machine (feature 011-ai-assistant; research.md D-010
 * "Streaming-safe rendering: the incomplete tail is held back"; data-model.md §3
 * `AssistantMessage.raw`/`sealed`/`sealedUpTo`). This is what `./tokenize.ts`'s whole-document
 * `parseBlocks` is not: a function of a *growing* string, called once per arrived chunk, that
 * never re-renders content already shown to be different — the FR-004 "no half-formed link or
 * partial table row is ever visible" requirement this module exists to satisfy.
 *
 * **Two-layer design (D-010):**
 * - **Layer 1 — sealed prefix / open tail.** `sealedBlocks`/`sealedUpTo` carry forward across
 *   calls; each {@link appendChunk} call re-parses only `raw.slice(sealedUpTo)` (the "open
 *   tail"), sealing zero or more additional blocks (advancing `sealedUpTo`) and producing at
 *   most one further "open" block for whatever remains genuinely undecided. A block seals only
 *   once **no future input can change its interpretation** — see each `trySeal*` function below
 *   for the construct-specific rule. Once sealed, a `Block` is never mutated, replaced, or
 *   re-derived (verified by `stream.test.ts` #10): later calls only ever *append* to
 *   `sealedBlocks`, reusing existing element references.
 * - **Layer 2 — inline hold-back**, within the still-open paragraph/heading tail: the earliest
 *   *unterminated* inline opener (a backtick, `**`, `*`/`_`, or `[`) and everything after it is
 *   withheld from the safe render — see {@link findUnterminatedOpenerIndex}. Table rows and list
 *   items need no such layer: they are already line-granular (invisible in their entirety until
 *   their own trailing `\n` arrives, then shown atomically via a plain, un-held-back
 *   `parseInline`), so nothing inside a *shown* row/item can itself be a partial construct.
 *
 * **Three safety valves, so one stray unresolved opener can never suppress output forever:**
 * (A) a block that seals while still holding an unresolved inline span flushes that span as
 * literal source text (falls out of using plain, non-held-back `parseInline` for every *sealed*
 * block — see the `trySeal*` functions); (B) {@link finalize} flushes everything unconditionally,
 * reason-agnostic (stream end, stop, or failure — that classification is the turn state
 * machine's job, one layer up); (C) {@link HOLD_CAP} gives up holding an inline span once it
 * alone has grown implausibly long for a real link/emphasis run.
 *
 * **Why this file does not import `./tokenize.ts`'s block scanner.** `scanBlocks`'s per-kind
 * parsing (`detectBlockKind` and friends) is deliberately private there (decisions-log.md "T010")
 * because its sealing question — "is this line's kind decidable, and is the construct starting
 * here *definitely finished*, from only what has arrived so far?" — has no equivalent in a
 * whole-document parser, which always knows the answer (end of input settles everything). This
 * file re-implements line classification against the SAME regex grammar (kept byte-identical to
 * `./tokenize.ts`'s, so a sealed `Block` this module produces is indistinguishable from what
 * `parseBlocks` would produce for the same source — the invariant {@link finalize} and
 * `stream.test.ts`'s determinism test both check) but answers a different question at each step.
 * It DOES reuse `./tokenize.ts`'s exports directly wherever the question is identical: `scanBlocks`
 * to parse a blockquote's already-fully-arrived interior (parsing a complete sub-document is
 * exactly what it's for), `parseBlocks` for {@link finalize}'s unconditional flush of whatever
 * remains, and `parseInline` for every span run whose completeness is no longer in question
 * (a sealed block's content, or a shown table row/list item).
 *
 * LEAF MODULE — imports only `./tokenize` and `./types` (type-only); zero `$lib`/`$app` imports,
 * zero external dependencies (tasks.md "Leaf-module rule"): stays importable from the standalone
 * `tests/live/vitest.config.ts`.
 */

import { parseBlocks, parseInline, scanBlocks } from './tokenize';
import type { Block, Inline } from './types';

// ============================================================================================
// Block-level regexes — byte-identical to `./tokenize.ts`'s (never independently edited: a drift
// here would silently break the finalize()/parseBlocks() equivalence this module's tests pin).
// ============================================================================================

const HEADING_RE = /^ {0,3}(#{1,6})\s+(.*)$/;
const RULE_RE = /^(?:-{3,}|\*{3,})$/;
const FENCE_OPEN_RE = /^ {0,3}`{3,}(.*)$/;
const FENCE_CLOSE_RE = /^`{3,}$/;
const QUOTE_PREFIX_RE = /^ {0,3}>\s?(.*)$/;
const UNORDERED_ITEM_RE = /^ {0,3}[-*]\s+(.*)$/;
const ORDERED_ITEM_RE = /^ {0,3}\d+[.)]\s+(.*)$/;
const DELIMITER_CELL_RE = /^:?-+:?$/;

/**
 * Safety valve C: once an unresolved inline span (measured from its opener to the end of the
 * currently-known text) grows past this many characters, {@link renderHoldBack} stops holding it
 * and renders the text as-is instead — never suppressing output forever for one stray `[`/`` ` ``/
 * `**`. Chosen in the 200–250 "gray zone" `stream.test.ts` deliberately leaves to the implementer
 * (its own tests pin only ~100 chars, still held, and ~400 chars, flushed): comfortably above the
 * ~140-char real link `research.md` measures (`rich-answer.ndjson`'s "Capital allocation
 * framework" link), comfortably below both test thresholds.
 */
const HOLD_CAP = 220;

// ============================================================================================
// Public state shape
// ============================================================================================

/**
 * The streaming render state for one assistant message's markdown, threaded through repeated
 * {@link appendChunk} calls as chunks arrive and closed out by {@link finalize}.
 */
export interface MarkdownStreamState {
  /** Every appended chunk, concatenated — the single source of truth. `raw.slice(sealedUpTo)`
   *  is the "open tail" the next {@link appendChunk} call re-parses. */
  raw: string;
  /** Blocks whose interpretation no future input can change. Never mutated, replaced, or
   *  re-derived once present — an element already in this array keeps its identity across every
   *  later call (`stream.test.ts` #10); calls only ever append further elements. */
  sealedBlocks: Block[];
  /** Monotonically non-decreasing byte offset into `raw`: everything before it belongs to
   *  `sealedBlocks`, everything from it onward is still open. */
  sealedUpTo: number;
  /** The open tail's safe-to-show-now render, inline hold-back already applied. Empty, or
   *  exactly one entry (D-010 layer 1: at most one block is ever "in progress" at once). Wholly
   *  recomputed every call — unlike `sealedBlocks`, no identity or structural stability is
   *  promised here between calls. */
  openBlocks: Block[];
}

/** Starts a fresh, empty stream: nothing arrived, nothing sealed, nothing to show. */
export function createStreamState(): MarkdownStreamState {
  return { raw: '', sealedBlocks: [], sealedUpTo: 0, openBlocks: [] };
}

// ============================================================================================
// Tail line-splitting
// ============================================================================================

/**
 * Splits the open tail into lines already known in full (terminated by a `\n` that has actually
 * arrived) and the still-arriving fragment after the last `\n`, if any. This is the one place
 * that distinguishes "known" from "still might grow" for everything below: `completeLines` can
 * be classified with certainty; `partial` never can (more of it may still be typed), so it is
 * only ever consulted where a rule specifically allows deciding from a partial line (list ending,
 * D-010's "no future input" rule #9; the open paragraph/heading's own growing text).
 */
function splitTailLines(tail: string): {
  completeLines: string[];
  partial: string | null;
} {
  const endsWithNewline = tail.endsWith('\n');
  const rawLines = tail.split('\n');
  const completeLines = rawLines.slice(0, -1);
  const partial = endsWithNewline
    ? null
    : rawLines[rawLines.length - 1] || null;
  return { completeLines, partial };
}

function isBlankLine(line: string): boolean {
  return line.trim().length === 0;
}

// ============================================================================================
// Table cell helpers — byte-identical logic to `./tokenize.ts`'s private versions (see the
// module header for why this module cannot import those directly).
// ============================================================================================

function looksLikeTableRow(line: string): boolean {
  return line.includes('|');
}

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

function isDelimiterRow(line: string): boolean {
  const cells = splitTableCells(line);
  return (
    cells.length > 0 && cells.every((cell) => DELIMITER_CELL_RE.test(cell))
  );
}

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
// Line classification — the streaming analogue of `./tokenize.ts`'s private `detectBlockKind`,
// over the identical grammar, with one addition: `'table-pending'` for a table-header candidate
// whose delimiter row has not arrived yet. `detectBlockKind` never needs this (a whole document
// either has that next line or never will), but mid-stream it is a real third answer — "not yet
// decidable" — distinct from both "is a table" and "is not a table" (`stream.test.ts` #2: a bare
// header candidate renders as neither a table nor a stray paragraph).

type LineKind =
  | 'heading'
  | 'rule'
  | 'fence'
  | 'quote'
  | 'list'
  | 'table'
  | 'table-pending'
  | 'paragraph';

/**
 * Classifies `lines[i]`, consulting `lines[i + 1]` only for the table/delimiter-row lookahead
 * (mirroring `detectBlockKind`'s own table check). Returns `'table-pending'` exactly when that
 * lookahead line is not among `lines` yet — the one classification `detectBlockKind` cannot
 * produce, because a finished document never has "not yet".
 */
function classifyLine(lines: string[], i: number): LineKind {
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
  if (looksLikeTableRow(line)) {
    if (i + 1 >= lines.length) {
      return 'table-pending';
    }
    return isDelimiterRow(lines[i + 1]) ? 'table' : 'paragraph';
  }

  return 'paragraph';
}

// ============================================================================================
// Inline hold-back (D-010 layer 2)
// ============================================================================================

/**
 * Scans `text` for the earliest inline opener (backtick, `**`, `*`/`_`, `[`) that is not yet
 * resolved *within `text` as currently known*, mirroring `./tokenize.ts`'s `parseInline`
 * dispatch exactly (same delimiters, same "first `)` after `(`, no nested-paren balancing" link
 * grammar) but stopping and reporting the position instead of falling back to literal text —
 * that fallback is correct once a block seals (nothing can still arrive) but premature while the
 * block is still open (the closer may be in the next chunk). Returns `null` once every opener in
 * `text` has resolved (or `text` has none), meaning the whole string is safe to render as-is.
 *
 * A `[` whose `]` is found but is not immediately followed by `(` is not a link attempt at all —
 * `parseInline` treats it as literal and keeps scanning the very next character (which may itself
 * open an unrelated span), so this function does the same rather than skipping to `]`. A `[` whose
 * `]` has not arrived yet, or whose next character (right after `]`) is not yet known, is treated
 * as unresolved (conservative: it may still become a link once more text arrives).
 */
function findUnterminatedOpenerIndex(text: string): number | null {
  let i = 0;

  while (i < text.length) {
    const ch = text[i];

    if (ch === '`') {
      const close = text.indexOf('`', i + 1);
      if (close === -1) return i;
      i = close + 1;
      continue;
    }

    if (ch === '*' && text[i + 1] === '*') {
      const close = text.indexOf('**', i + 2);
      if (close === -1) return i;
      i = close + 2;
      continue;
    }

    if (ch === '*' || ch === '_') {
      const close = text.indexOf(ch, i + 1);
      if (close === -1) return i;
      i = close + 1;
      continue;
    }

    if (ch === '[') {
      const closeBracket = text.indexOf(']', i + 1);
      if (closeBracket === -1) return i;
      if (closeBracket + 1 >= text.length) return i;
      if (text[closeBracket + 1] !== '(') {
        i += 1;
        continue;
      }
      const closeParen = text.indexOf(')', closeBracket + 2);
      if (closeParen === -1) return i;
      i = closeParen + 1;
      continue;
    }

    i += 1;
  }

  return null;
}

/**
 * Renders `text` (the open paragraph/heading's full currently-known content) applying inline
 * hold-back: everything up to the earliest unresolved opener is parsed normally; the rest is
 * withheld — UNLESS the withheld span alone already exceeds {@link HOLD_CAP}, in which case
 * safety valve C gives up and renders the full text (letting `parseInline`'s own literal
 * fallback take over for whatever still never resolves).
 */
function renderHoldBack(text: string): Inline[] {
  const openerIndex = findUnterminatedOpenerIndex(text);
  if (openerIndex === null) {
    return parseInline(text);
  }
  const heldLength = text.length - openerIndex;
  const safeText = heldLength > HOLD_CAP ? text : text.slice(0, openerIndex);
  return parseInline(safeText);
}

// ============================================================================================
// Sealing — one function per block kind. Each returns `{ block, next }` once the construct is
// DEFINITELY finished (no future input can change it — D-010's crux), or `null` when it cannot
// be resolved yet from `lines`/`partial` alone. A `null` leaves `lines[i..]` completely
// untouched for {@link buildOpenBlock} to render as the best-effort open render instead.
//
// Every sealed block is built with the plain, non-held-back `parseInline`/`scanBlocks` — safety
// valve A falls out of this for free: a construct that was being inline-held-back the moment
// before its block sealed is, in the very same call, rendered in full as part of that seal.
// ============================================================================================

function fenceInfo(openLine: string): string | undefined {
  const match = FENCE_OPEN_RE.exec(openLine);
  const info = match ? match[1].trim() : '';
  return info || undefined;
}

function makeHeadingBlock(line: string): Block {
  const match = HEADING_RE.exec(line);
  // Unreachable given the caller only reaches here after classifyLine matched HEADING_RE —
  // guarded rather than asserted so this function stays total under future refactors.
  if (!match) {
    return { type: 'paragraph', spans: parseInline(line) };
  }
  const level = match[1].length as 1 | 2 | 3 | 4 | 5 | 6;
  return { type: 'heading', level, spans: parseInline(match[2].trimEnd()) };
}

function makeParagraphBlock(lines: string[]): Block {
  return { type: 'paragraph', spans: parseInline(lines.join(' ')) };
}

/**
 * A fenced code block is sealed only at its CLOSING fence — until then, however markdown-like
 * its content looks, more lines might still be appended inside it (D-010: identity-stable at the
 * opening fence, but not complete until the close). Returns `null` when `lines` runs out before
 * a closing fence line is found.
 */
function trySealFence(
  lines: string[],
  i: number
): { block: Block; next: number } | null {
  const info = fenceInfo(lines[i]);
  let j = i + 1;
  while (j < lines.length && !FENCE_CLOSE_RE.test(lines[j].trim())) {
    j += 1;
  }
  if (j >= lines.length) {
    return null;
  }
  const text = lines.slice(i + 1, j).join('\n');
  return {
    block: info ? { type: 'code', info, text } : { type: 'code', text },
    next: j + 1
  };
}

/**
 * A blockquote is sealed once a line arrives that is definitely NOT `>`-prefixed (a blank line
 * qualifies: it never matches {@link QUOTE_PREFIX_RE}) — that line proves the quote's own extent
 * without needing to look further. Its stripped interior is parsed via `./tokenize.ts`'s
 * `scanBlocks`: reusing the whole-document scanner is correct here because the interior, once
 * this function seals at all, is by definition fully arrived. Returns `null` while every
 * currently-known line is still `>`-prefixed (more might still follow).
 */
function trySealQuote(
  lines: string[],
  i: number
): { block: Block; next: number } | null {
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
  if (j >= lines.length) {
    return null;
  }
  return { block: { type: 'quote', blocks: scanBlocks(inner) }, next: j };
}

/** Whether `partial`'s first character after its 0-3 space indentation already rules out
 *  continuing a list of this family — the D-010 "no future input can change its interpretation"
 *  rule applied to a still-typing line: a marker can only ever appear at a line's start (after
 *  that indentation), so once that character is known and is neither `-`/`*` (unordered) nor a
 *  digit (ordered), no further typing on that same line can retroactively make it a continuation
 *  (`stream.test.ts` #9). A partial that is still only indentation decides nothing yet. */
function listMarkerRuledOut(partial: string, ordered: boolean): boolean {
  const first = partial.replace(/^ {0,3}/, '')[0];
  if (first === undefined) {
    return false;
  }
  return ordered ? !/[0-9]/.test(first) : first !== '-' && first !== '*';
}

/**
 * A list seals once its extent is provably finished. Same-family items (`-`/`*` throughout, or
 * digit-marker throughout — matching `./tokenize.ts`'s own `parseList`, which does not
 * discriminate between the two unordered markers either) are consumed in order; a RUN of one or
 * more consecutive blank lines does NOT by itself end the list (lists always render tight —
 * D-010; decisions-log.md "T011→T010 — RULING: blank line between same-family list items = ONE
 * tight list", generalized here from a single blank line to a run of any length so this function
 * stays in permanent agreement with `./tokenize.ts`'s `parseList`, which swallows an arbitrarily
 * long blank run the same way), so the WHOLE run is peeked past: if the first complete line after
 * it continues the family, the gap is swallowed and consumption resumes; otherwise (a following
 * complete line that breaks the family, or — the only path a `partial` can decide — {@link
 * listMarkerRuledOut} on the still-typing next line) the list is sealed with whatever items were
 * confirmed. A blank run that reaches the end of every currently-known COMPLETE line without a
 * further complete line to classify is resolved only via `partial`, never assumed over from a
 * line that has not fully arrived (this file's header "sealing discipline"): more blank lines, or
 * a continuing item, might still be typed next. Returns `null` when neither `lines` nor `partial`
 * yet prove the list is over.
 */
function trySealList(
  lines: string[],
  i: number,
  partial: string | null
): { block: Block; next: number } | null {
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
      return { block: { type: 'list', ordered, items }, next: j };
    }

    // lines[j] opens a run of one-or-more blank lines -- peek past the WHOLE run (mirroring
    // ./tokenize.ts's parseList) rather than ending the list at its first blank line.
    let k = j;
    while (k < lines.length && isBlankLine(lines[k])) {
      k += 1;
    }
    if (k < lines.length) {
      if (itemRe.test(lines[k])) {
        j = k; // swallow the gap; the next loop iteration consumes the following item
        continue;
      }
      return { block: { type: 'list', ordered, items }, next: j };
    }

    // The blank run runs to the end of every currently-known COMPLETE line -- only `partial`
    // (the still-typing next line) can prove the list has ended; a blank run this long cannot
    // be resolved from `lines` alone (more blank lines, or a continuing item, may still arrive).
    return partial !== null && listMarkerRuledOut(partial, ordered)
      ? { block: { type: 'list', ordered, items }, next: j }
      : null;
  }

  // Every remaining complete line was itself a matching item -- only `partial` can prove the
  // list has ended; absent that proof, it stays open (D-010: no blank line seen yet at all).
  return partial !== null && listMarkerRuledOut(partial, ordered)
    ? { block: { type: 'list', ordered, items }, next: j }
    : null;
}

/**
 * A table seals once a complete line proves no more rows can follow: a blank line, or a
 * non-blank line that no longer looks like a row (no `|`) — either is decisive on its own, no
 * lookahead needed (contrast {@link trySealList}'s blank-line peek: a table never tolerates a
 * gap). `lines[i]`/`lines[i + 1]` (header + delimiter) are assumed already confirmed by the
 * caller's `classifyLine` check. Returns `null` while every row seen so far is still a plain
 * continuation and nothing yet proves the table is done.
 */
function trySealTable(
  lines: string[],
  i: number
): { block: Block; next: number } | null {
  const head = splitTableCells(lines[i]).map((cell) => parseInline(cell));
  const columns = head.length;
  const rows: Inline[][][] = [];
  let j = i + 2;

  while (
    j < lines.length &&
    !isBlankLine(lines[j]) &&
    looksLikeTableRow(lines[j])
  ) {
    const cells = splitTableCells(lines[j]).map((cell) => parseInline(cell));
    rows.push(normalizeRowLength(cells, columns));
    j += 1;
  }

  if (j >= lines.length) {
    return null;
  }
  return { block: { type: 'table', head, rows }, next: j };
}

/**
 * A paragraph seals ONLY on a blank line, or a following complete line that `classifyLine`
 * resolves to a definite different construct (mirroring `./tokenize.ts`'s paragraph-interruption
 * reading of `detectBlockKind` — decisions-log.md "T010") — never on a single `\n`
 * (`stream.test.ts` #1: a lone soft break might still be continued). A following line classified
 * `'table-pending'` is ambiguous, not definite, so it neither continues nor ends the paragraph:
 * this function returns `null`, leaving that line's rendering to {@link buildOpenBlock}'s own
 * rule-#2 handling. Unlike {@link trySealList}, `partial` is never consulted here — there is no
 * analogous "first character already rules it out" shortcut for plain prose continuation.
 */
function trySealParagraph(
  lines: string[],
  i: number
): { block: Block; next: number } | null {
  let j = i + 1;

  while (j < lines.length) {
    if (isBlankLine(lines[j])) {
      return { block: makeParagraphBlock(lines.slice(i, j)), next: j };
    }
    const kind = classifyLine(lines, j);
    if (kind === 'table-pending') {
      return null;
    }
    if (kind !== 'paragraph') {
      return { block: makeParagraphBlock(lines.slice(i, j)), next: j };
    }
    j += 1;
  }

  return null;
}

/** Dispatches to the per-kind sealer for the block starting at `lines[i]` (already confirmed
 *  non-blank by the caller). `'table-pending'` always fails to seal by construction — an
 *  undecidable candidate cannot be definite. */
function trySealBlock(
  lines: string[],
  i: number,
  partial: string | null
): { block: Block; next: number } | null {
  const kind = classifyLine(lines, i);

  switch (kind) {
    case 'heading':
      return { block: makeHeadingBlock(lines[i]), next: i + 1 };
    case 'rule':
      return { block: { type: 'rule' }, next: i + 1 };
    case 'fence':
      return trySealFence(lines, i);
    case 'quote':
      return trySealQuote(lines, i);
    case 'list':
      return trySealList(lines, i, partial);
    case 'table':
      return trySealTable(lines, i);
    case 'table-pending':
      return null;
    case 'paragraph':
      return trySealParagraph(lines, i);
  }
}

// ============================================================================================
// Open-tail rendering — the best-effort SAFE render of whatever `trySealBlock` could not yet
// resolve. Called with exactly the lines/partial left over after sealing stops, so (per the
// `trySeal*` contracts above) every line here is either a confirmed-continuing item/row or
// genuinely undecided prose; never a line that already proved some other block has started.
// ============================================================================================

function buildOpenFence(
  remainingComplete: string[],
  partial: string | null
): Block {
  const info = fenceInfo(remainingComplete[0]);
  const contentLines = remainingComplete.slice(1);
  if (partial !== null) {
    contentLines.push(partial);
  }
  const text = contentLines.join('\n');
  return info ? { type: 'code', info, text } : { type: 'code', text };
}

/** Line-granular: only lines that already fully matched an item render; a still-typing `partial`
 *  item line is entirely withheld (`stream.test.ts` #4 — a trailing partial item line is held
 *  back until its own line completes), and any swallowed blank separators are simply skipped. */
function buildOpenList(remainingComplete: string[]): Block {
  const ordered = ORDERED_ITEM_RE.test(remainingComplete[0]);
  const itemRe = ordered ? ORDERED_ITEM_RE : UNORDERED_ITEM_RE;
  const items: Inline[][] = [];
  for (const line of remainingComplete) {
    const match = itemRe.exec(line);
    if (match) {
      items.push(parseInline(match[1]));
    }
  }
  return { type: 'list', ordered, items };
}

/** Line-granular: `partial` never contributes a row (`stream.test.ts` #2 — a partial trailing
 *  row is withheld entirely, not shown truncated). */
function buildOpenTable(remainingComplete: string[]): Block {
  const head = splitTableCells(remainingComplete[0]).map((cell) =>
    parseInline(cell)
  );
  const columns = head.length;
  const rows = remainingComplete.slice(2).map((line) =>
    normalizeRowLength(
      splitTableCells(line).map((cell) => parseInline(cell)),
      columns
    )
  );
  return { type: 'table', head, rows };
}

/**
 * Renders the still-open paragraph/heading prose with inline hold-back applied
 * ({@link renderHoldBack}). Two shapes reach here:
 * - `completeLines` empty, only `partial`: nothing has been classified as any other block kind
 *   yet, so a heading marker already unambiguously present in `partial` (`HEADING_RE` needs only
 *   the `#`s-then-space prefix, which cannot be retracted by further typing) renders as a
 *   growing heading; anything else renders as a growing paragraph.
 * - `completeLines` non-empty: an in-progress paragraph (heading cannot reach here — a complete
 *   line matching `HEADING_RE` always seals immediately, per {@link trySealBlock}). Its last line
 *   may be a `'table-pending'` candidate the paragraph scan could not get past
 *   ({@link trySealParagraph}); per rule #2 that candidate contributes nothing; whatever precedes
 *   it still renders normally.
 */
function buildOpenProse(
  completeLines: string[],
  partial: string | null
): Block | null {
  if (completeLines.length === 0) {
    if (partial === null) {
      return null;
    }
    const headingMatch = HEADING_RE.exec(partial);
    if (headingMatch) {
      const level = headingMatch[1].length as 1 | 2 | 3 | 4 | 5 | 6;
      return { type: 'heading', level, spans: renderHoldBack(headingMatch[2]) };
    }
    return { type: 'paragraph', spans: renderHoldBack(partial) };
  }

  const lastIsPending =
    classifyLine(completeLines, completeLines.length - 1) === 'table-pending';
  const proseLines = lastIsPending ? completeLines.slice(0, -1) : completeLines;
  const tailPartial = lastIsPending ? null : partial;
  const joined = [
    ...proseLines,
    ...(tailPartial !== null ? [tailPartial] : [])
  ].join(' ');
  if (joined.length === 0) {
    return null;
  }
  return { type: 'paragraph', spans: renderHoldBack(joined) };
}

/** Builds the (at most one) open block from whatever `trySealBlock` left unresolved. `'quote'`
 *  is deliberately never shown while open (an in-progress blockquote's nested content has no
 *  test coverage and no safe incremental reading pinned by D-010; withholding it entirely avoids
 *  a possible re-render of its interior once more `>` lines arrive — see this task's DEVIATIONS
 *  note). */
function buildOpenBlock(
  remainingComplete: string[],
  partial: string | null
): Block | null {
  if (remainingComplete.length === 0) {
    return buildOpenProse([], partial);
  }

  switch (classifyLine(remainingComplete, 0)) {
    case 'table-pending':
      return null;
    case 'fence':
      return buildOpenFence(remainingComplete, partial);
    case 'quote':
      return null;
    case 'list':
      return buildOpenList(remainingComplete);
    case 'table':
      return buildOpenTable(remainingComplete);
    default:
      return buildOpenProse(remainingComplete, partial);
  }
}

/** The `tail`-relative byte length spanned by the first `count` entries of `completeLines`,
 *  each including its own trailing `\n` — used to advance `sealedUpTo` by exactly the prefix
 *  {@link appendChunk} decided to seal this call. */
function consumedLength(completeLines: string[], count: number): number {
  let length = 0;
  for (let k = 0; k < count; k++) {
    length += completeLines[k].length + 1;
  }
  return length;
}

// ============================================================================================
// Public API
// ============================================================================================

/**
 * Appends one more chunk of raw text to a streaming markdown message and returns the next state.
 * PURE: never mutates `state` (or any array/object reachable from it) — always returns a new
 * `MarkdownStreamState`, reusing already-sealed `Block` references where nothing about them
 * changed (`stream.test.ts` #10).
 *
 * Cost is O(open tail), not O(raw): only `raw.slice(state.sealedUpTo)` — the portion not yet
 * sealed — is re-scanned; already-sealed blocks are carried forward untouched (D-010's
 * per-chunk-cost rationale).
 *
 * @param state - the previous stream state (typically from {@link createStreamState} or a prior
 *   `appendChunk` call).
 * @param text - the next chunk of raw text to append (a single NDJSON `data` line's payload, in
 *   this feature's use — see `src/lib/assistant/context.svelte.ts`, T025).
 * @returns the next state: `raw` grown by `text`, zero or more additional blocks newly sealed,
 *   and a freshly recomputed `openBlocks` for whatever remains open.
 */
export function appendChunk(
  state: MarkdownStreamState,
  text: string
): MarkdownStreamState {
  const raw = state.raw + text;
  const tail = raw.slice(state.sealedUpTo);
  const { completeLines, partial } = splitTailLines(tail);

  const newlySealed: Block[] = [];
  let i = 0;
  while (i < completeLines.length) {
    if (isBlankLine(completeLines[i])) {
      i += 1;
      continue;
    }
    const result = trySealBlock(completeLines, i, partial);
    if (!result) {
      break;
    }
    newlySealed.push(result.block);
    i = result.next;
  }

  const sealedUpTo = state.sealedUpTo + consumedLength(completeLines, i);
  const openBlock = buildOpenBlock(completeLines.slice(i), partial);

  return {
    raw,
    sealedBlocks:
      newlySealed.length > 0
        ? [...state.sealedBlocks, ...newlySealed]
        : state.sealedBlocks,
    sealedUpTo,
    openBlocks: openBlock ? [openBlock] : []
  };
}

/**
 * Flushes everything still held back: stream end, the FR-006a stop, or a failed turn all call
 * this the same way — reason-agnostic by design (that classification belongs to the turn state
 * machine, `src/lib/assistant/context.svelte.ts`, one layer above this pure markdown module).
 * Safety valve B. The open tail is handed to `./tokenize.ts`'s whole-document `parseBlocks`
 * (no more hold-back: everything that will ever arrive already has), so
 * `finalize(state).sealedBlocks` always deep-equals `parseBlocks(state.raw)` — this module's
 * central correctness invariant, and the one `stream.test.ts`'s determinism test (#9) and safety
 * valve B test (#7) both check directly.
 *
 * @param state - the state to close out.
 * @returns a state with `sealedUpTo === raw.length`, `openBlocks` empty, and `sealedBlocks`
 *   extended by a full parse of whatever remained open.
 */
export function finalize(state: MarkdownStreamState): MarkdownStreamState {
  const tail = state.raw.slice(state.sealedUpTo);
  const flushed = tail.length === 0 ? [] : parseBlocks(tail);

  return {
    raw: state.raw,
    sealedBlocks:
      flushed.length > 0
        ? [...state.sealedBlocks, ...flushed]
        : state.sealedBlocks,
    sealedUpTo: state.raw.length,
    openBlocks: []
  };
}
