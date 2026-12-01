/**
 * Pure window/filter arithmetic for the item-detail sidebar's related-items section (openspec
 * change `related-items-filter-and-lazy-load`, Task 4). Everything here is a pure function over
 * already-parsed data — no fetch, no store, no Svelte — so it is unit-testable without a browser
 * and, more importantly, importable from the standalone live-tier config.
 *
 * LEAF MODULE (project AGENTS.md "Leaf-module rule"): ZERO `$lib`/`$app` imports, runtime or
 * type-only. The only import below is a TYPE-ONLY import of `RelatedItem` from the sibling `./types`
 * leaf, erased at compile time. This is not a style preference: `tests/live/vitest.config.ts` runs
 * the live contract tests without the SvelteKit runtime at all (no `$lib`/`$app` resolution), and
 * that tier imports `RELATED_PAGE_SIZE`/`RELATED_MAX_LIMIT` from this file directly (design.md
 * D13). A single `$lib` import here would break every live test that touches this module.
 *
 * The window constants below are Task 1's live measurement against the staging backend
 * (task-1-report.md), not a guess:
 *
 * - `RELATED_PAGE_SIZE = 25` is today's `RELATED_LIMIT` (`api.ts`), kept unchanged so first paint
 *   stays byte-identical to the pre-change behavior.
 * - `RELATED_MAX_LIMIT = 100` was exercised directly: `limit=100` returned HTTP 200 with 96 rows
 *   on the densest live item found (TestBoard topic "Risk management"), and `limit=200` returned
 *   the *same* 96 rows — so 96 is that item's true, complete neighbour count, not a request-size
 *   artifact, and nothing observed rejects `limit=100`. 100 also coincides exactly with
 *   `DESCRIBE_URI_LIMIT` (`src/lib/shell/api/batch.ts`, the `POST /api/resources` cap), so the
 *   describe join that resolves each page of related items stays exactly one batch at every step.
 *   HONEST CAVEAT: no item in either live reference workspace exceeds 96 neighbours, so a
 *   hypothetical backend cap strictly between 97 and 200 is UNFALSIFIED by that measurement — 100
 *   stands on the `DESCRIBE_URI_LIMIT` coincidence, not on proof. Do not read this as
 *   measured-and-proven; read it as "the best available ceiling, chosen for a reason nothing
 *   observed contradicts."
 *
 * Behavior source: `../bm-docs/openspec/changes/related-items-filter-and-lazy-load/design.md`
 * D2, D4, D6, D7, D8, D9, D13; task test file `./related-window.test.ts`.
 */

import type { RelatedItem } from './types';

// ---------------------------------------------------------------------------------------
// Window constants and step arithmetic (design.md D4: "25 -> 50 -> 75 -> 100")
// ---------------------------------------------------------------------------------------

/** Today's `RELATED_LIMIT` — the first page's size, and every subsequent step's increment. */
export const RELATED_PAGE_SIZE = 25;

/** The ceiling no window may grow past. See the module docblock for provenance and caveat. */
export const RELATED_MAX_LIMIT = 100;

/**
 * The limit to request for the "load more" step after `current`, stepping by
 * {@link RELATED_PAGE_SIZE} and clamping AT {@link RELATED_MAX_LIMIT} — never past it.
 * Returns `null` once `current` has already reached the ceiling, meaning there is no further
 * step to take (design.md D4).
 *
 * @param current - the limit of the window currently displayed/requested.
 * @returns the next limit to request, clamped to the ceiling, or `null` at the ceiling.
 */
export function nextLimit(current: number): number | null {
  if (current >= RELATED_MAX_LIMIT) return null;
  return Math.min(current + RELATED_PAGE_SIZE, RELATED_MAX_LIMIT);
}

/**
 * Whether a "load more" control (button or scroll-sentinel, design.md D5) should be active for a
 * given window. True only when the window is both FULL — `truncated`, meaning the response
 * length equals the requested limit and more rows may exist — AND below the ceiling. A window
 * that came back short (`truncated: false`) has nothing more to fetch regardless of its limit; a
 * window already at the ceiling has nowhere further to step even if it is still full.
 *
 * @param w - the displayed window's truncation flag and the limit it was fetched with.
 */
export function canGrow(w: { truncated: boolean; limit: number }): boolean {
  return w.truncated && w.limit < RELATED_MAX_LIMIT;
}

// ---------------------------------------------------------------------------------------
// Selection resolution and the server-side `stag` allowlist (design.md D1, D2, D9)
// ---------------------------------------------------------------------------------------

/**
 * Resolves the item-type filter selection a freshly-opened item starts with, from the
 * workspace-configured default (Task 3's `defaultRelatedItemTypeIds`) narrowed to this item
 * type's actually-declared related types.
 *
 * @param configured - `defaultRelatedItemTypeIds` for the item type being viewed: `null` means
 *   UNSET (design.md D9's "unset resolves to All"; Task 3's `ResolvedItemType['detail']`
 *   contract — `null` is never read as "no item type").
 * @param declared - every item-type id the active configuration declares.
 * @returns `null` for "no filter — show all types", or the resolved subset otherwise.
 */
export function resolveInitialSelection(
  configured: readonly string[] | null,
  declared: readonly string[]
): ReadonlySet<string> | null {
  if (!configured || configured.length === 0) return null;
  const known = new Set(configured.filter((id) => declared.includes(id)));
  if (known.size === 0) return null;
  // A selection covering every declared type is not a filter — normalizing it to `null`
  // keeps the "unfiltered" request byte-identical to today's and lets the baseline be
  // reused instead of fetched twice (design.md D2). Coverage is checked via the Set, not by
  // comparing array lengths (Task 4 review finding 1): a length comparison is sound only when
  // neither array has duplicates, and `configured` reaches this function straight off the wire
  // — `parse.ts`'s `requireStringArray` has no uniqueness check, and the app never runs the
  // canonical JSON Schema's `uniqueItems: true` at runtime — so a hand-edited or tool-written
  // settings document can carry a repeated id and must still resolve correctly.
  if (declared.every((id) => known.has(id))) return null;
  return known;
}

/**
 * Derives the repeated `stag` values to send on a related-items request (design.md D1's
 * server-side narrowing; contracts/backend-usage.md's existing `stag` mechanism, unnarrowed
 * since feature 006 T058).
 *
 * @param selection - the active filter, or `null` for unfiltered (every configured type).
 * @param allConfigured - the full configured item-type allowlist for this item type — the same
 *   list feature 006 T058 already sends unfiltered.
 * @returns the selection's members when filtered; the full `allConfigured` list when unfiltered;
 *   or an empty array when no configuration is available at all, so callers emit no `stag` field
 *   rather than one with an empty value.
 */
export function stagFor(
  selection: ReadonlySet<string> | null,
  allConfigured: readonly string[]
): string[] {
  return selection ? [...selection] : [...allConfigured];
}

// ---------------------------------------------------------------------------------------
// Baseline-derived counts and options (design.md D6, D7, D8)
// ---------------------------------------------------------------------------------------

/**
 * Per-type counts of `items`, for the filter dropdown's count column. Untyped items
 * (`itemTypeId === null`) are not counted under any key: they match no `stag` value, so they
 * are not part of any type a user could select (design.md D8).
 *
 * Callers pair this with {@link countsAreExact} to know whether these counts are exact totals
 * or lower bounds — this function itself makes no claim either way (design.md D6).
 *
 * @param items - the unfiltered baseline window (never the narrowed, filtered response).
 */
export function typeCounts(
  items: readonly RelatedItem[]
): ReadonlyMap<string, number> {
  const counts = new Map<string, number>();
  for (const it of items) {
    if (it.itemTypeId === null) continue;
    counts.set(it.itemTypeId, (counts.get(it.itemTypeId) ?? 0) + 1);
  }
  return counts;
}

/**
 * The filter dropdown's option list: every item type present in `items`, in order of first
 * appearance (the server's own order, preserved), plus any type in `selection` that is NOT
 * present in `items`. See the inline comments below for why each half of the rule exists
 * (design.md D7, D8).
 *
 * @param items - the unfiltered baseline window.
 * @param selection - the active filter, or `null` for unfiltered.
 */
export function typeOptions(
  items: readonly RelatedItem[],
  selection: ReadonlySet<string> | null
): string[] {
  const options: string[] = [];
  for (const it of items) {
    // Untyped items (itemTypeId === null) contribute no option: there is no `stag` to send
    // for them, so an option could never do what it appears to promise (design.md D8).
    if (it.itemTypeId !== null && !options.includes(it.itemTypeId))
      options.push(it.itemTypeId);
  }
  // A configured default may name a type with no neighbours in the window. Without this the
  // type would be selected but absent from the dropdown — impossible to deselect (D7).
  for (const id of selection ?? []) if (!options.includes(id)) options.push(id);
  return options;
}

/**
 * Whether {@link typeCounts}/{@link typeOptions} derived from `baseline` are exact totals rather
 * than lower bounds (design.md D6). Exact only when a baseline has been fetched AND it was not
 * truncated — i.e. it is the complete neighbour set, not a partial window. A `null` baseline (not
 * yet fetched — design.md D2's lazy baseline) is treated the same as a truncated one: inexact,
 * never rendered as if it were a total.
 *
 * @param baseline - the loaded baseline's truncation flag, or `null` before it has been fetched.
 */
export function countsAreExact(
  baseline: { truncated: boolean } | null
): boolean {
  return baseline !== null && !baseline.truncated;
}
