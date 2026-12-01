/**
 * Shared epoch-timestamp normalization boundary (feature 009-document-library-folders, T061,
 * "converge" phase) — the ONE seam every wire/stored timestamp is routed through before it
 * reaches `Date`/`Intl`, wherever in the app it is received.
 *
 * Extracted from the year-2200 seconds-vs-milliseconds failsafe that shipped twice already, as
 * per-surface copies: `src/lib/dashboard/parse.ts`'s `parseTimestamp` and
 * `src/lib/item-detail/parse.ts`'s `secondsToMs` (both commit 4b9769a). A third copy would have
 * been needed for `src/lib/library/parse.ts` (009's `graph.created`/`graph.lastEdit`, which
 * arrive as epoch seconds and crashed `Intl.DateTimeFormat` when passed through unconverted) —
 * so this module generalizes the rule instead, for those two call sites (T066) and every new one
 * (T060 library, T064 assistant, T065 attachment `FileInfo.lastModified`) to delegate to.
 *
 * Full rule, rationale, and the catalog of known receipt points: `docs/agents/timestamps.md` —
 * read that file before touching anything that receives a timestamp from wire/stored data.
 *
 * LEAF MODULE (mirrors `./id.ts`'s precedent): zero `$lib`/`$app` imports — this file must stay
 * importable from the standalone `tests/live/vitest.config.ts`, which has no SvelteKit runtime
 * and cannot resolve `$lib`/`$app`. Do not import anything here, even type-only, from modules
 * that transitively reach `$lib`/`$app` (e.g. `./index`).
 */

/**
 * The exclusive epoch-SECONDS ceiling: `Date.UTC(2200, 0, 1) / 1000` (= 7_258_118_400).
 *
 * The backend's wire convention is epoch SECONDS (`docs/agents/timestamps.md`), but a value can
 * arrive already in MILLISECONDS despite that contract — and a naive `* 1000` on a millisecond
 * value would land ~1700 years in the future rather than merely being wrong. So a numeric value
 * is read as seconds only while it stays below this ceiling; at or above it, it is assumed to
 * already be milliseconds and is returned unmultiplied. Reading the ceiling itself as seconds
 * lands on 2200-01-01 — about 174 years past "now" — so every genuine seconds-valued timestamp
 * for the foreseeable future stays safely under it, while a stray millisecond value (13 digits
 * for a present-day date, vs. 10 for seconds) is reliably caught instead.
 */
const ASSUME_MILLISECONDS_AT_OR_ABOVE = Date.UTC(2200, 0, 1) / 1000;

/** Matches a string made up entirely of digits, with an optional leading `-`. */
const ALL_DIGITS = /^-?\d+$/;

/**
 * Normalizes an `unknown` wire/stored timestamp value to epoch MILLISECONDS — the unit both
 * `new Date(n)` and `Intl.DateTimeFormat().format(n)` expect — or `null` when no timestamp can be
 * derived from `value`. Total: every input, including the pathological ones below, resolves to a
 * number or `null` and this function never throws (`docs/agents/timestamps.md`).
 *
 * Accepted shapes:
 * - **finite `number`**: below {@link ASSUME_MILLISECONDS_AT_OR_ABOVE} it is epoch seconds,
 *   scaled by 1000 (`0` converts to `0` — a valid timestamp, never treated as a falsy "missing"
 *   signal); at/above it, it is assumed already-milliseconds and returned unchanged.
 * - **non-finite `number`** (`NaN`, `±Infinity`): `null`.
 * - **`string`**: trimmed first — an empty (post-trim) string is `null`. An all-digit string
 *   (optionally a leading `-`) is parsed with `Number` and put through the same seconds/ms rule
 *   as the numeric case above. Any other non-empty string is parsed with `Date.parse` (ISO-8601
 *   and whatever other formats it accepts) and its result is used verbatim (already
 *   milliseconds), or `null` when `Date.parse` yields `NaN`.
 * - **anything else** (`boolean`, plain object, array, `null`, `undefined`, `bigint`, `symbol`,
 *   function, …): `null` — never coerced, never guessed at.
 *
 * @param value - the raw, unparsed value read off the wire or from storage.
 * @returns epoch milliseconds, or `null` when `value` carries no derivable timestamp.
 */
export function normalizeEpochToMs(value: unknown): number | null {
  if (typeof value === 'number') {
    return normalizeNumber(value);
  }

  if (typeof value === 'string') {
    return normalizeString(value);
  }

  return null;
}

/** Applies the seconds-vs-milliseconds ceiling rule to a `number`; non-finite input is `null`. */
function normalizeNumber(value: number): number | null {
  if (!Number.isFinite(value)) {
    return null;
  }

  return value >= ASSUME_MILLISECONDS_AT_OR_ABOVE ? value : value * 1000;
}

/**
 * Handles the `string` branch: an all-digit string reuses {@link normalizeNumber}'s rule; any
 * other non-empty string goes through `Date.parse`. Trimming happens once, up front, so it
 * applies uniformly to both sub-cases.
 */
function normalizeString(value: string): number | null {
  const trimmed = value.trim();

  if (trimmed.length === 0) {
    return null;
  }

  if (ALL_DIGITS.test(trimmed)) {
    return normalizeNumber(Number(trimmed));
  }

  const parsed = Date.parse(trimmed);
  return Number.isNaN(parsed) ? null : parsed;
}
