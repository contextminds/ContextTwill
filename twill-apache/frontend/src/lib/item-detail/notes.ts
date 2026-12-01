/**
 * Note visibility allowlist for the item detail sidebar (feature 006, US2, T031): filters an
 * item's UNFILTERED `notes[]` (`parse.ts`'s `parseDescribed()` output, data-model.md §2) down to
 * the ones the workspace configuration both declares AND marks `visible: true` (research.md
 * D-003, spec FR-008a) — "Show a note only when `note.value.subject.uri` resolves to a
 * `model.nodeNotes[]` entry with `visible: true`. Undeclared kinds are hidden. ... A note with no
 * `subject` has no join key -> hidden."
 *
 * This is a deliberate, NARROW exception to the general configuration-robustness rule
 * ("surface unconfigured data rather than hide it", Constitution I) — research.md D-003's own
 * "Constitutional note". That rule exists so no knowledge ITEM silently drops out of a view;
 * `visibleNotes` never hides an item. A note kind is a PRESENTATION CHANNEL of an already-shown
 * item, and research.md D-003 records why the allowlist (not a denylist) is the correct filter
 * for that channel: live TestBoard data carries undeclared note kinds (`S3Key`/`AccessibleUrl`)
 * holding an object-storage key and an internal URL, which a denylist (hide only
 * `visible: false`) would print to a governance user; the schema also backs the allowlist
 * structurally — `RawNodeNote.label` is REQUIRED exactly when `visible: true`, so an undeclared
 * kind has no label the product could honestly render.
 *
 * LEAF MODULE (tasks.md "Leaf-module rule"): no RUNTIME `$lib`/`$app` import. The one exception —
 * `ResolvedConfig`, imported TYPE-ONLY below — is erased at compile time (esbuild strips
 * `import type`), so this module still resolves with zero runtime dependencies from the
 * standalone `tests/live/vitest.config.ts` (no SvelteKit runtime, no `$lib`/`$app` resolution),
 * mirroring `notes.test.ts`'s own identical allowance for its `cfgStub()` helper. This function
 * reads only `cfg.nodeNotes[].uri`/`.visible` — no other `ResolvedConfig` field leaks into this
 * leaf.
 *
 * Behavior source: `src/lib/item-detail/notes.test.ts` (T026, red) and research.md D-003.
 */

import type { ItemNote } from './types';

import type { ResolvedConfig } from '$lib/config';

// ---------------------------------------------------------------------------------------
// visibleNotes
// ---------------------------------------------------------------------------------------

/**
 * Filters `notes` down to the allowlisted, user-presentable subset (research.md D-003, spec
 * FR-008a): keeps a note iff its `kindUri` equals the `uri` of some `cfg.nodeNotes` entry whose
 * `visible` is `true`. Drops a declared `visible: false` kind (system-only), an UNDECLARED kind
 * (not present in `cfg.nodeNotes` at all — e.g. live plumbing kinds such as `S3Key`/
 * `AccessibleUrl`, research.md D-003's live distribution table), and a `null` `kindUri` (no
 * subject -> no join key). Never throws — filtering out a note kind is the narrow, deliberate
 * configuration-robustness exception research.md D-003 records (see module header); it never
 * signals an error, and it never hides the item the note belongs to.
 *
 * PRESERVES input order — this is a pure filter, never a sort. `parse.ts` leaves `Item.notes` in
 * wire order; the newest-first display order (data-model.md §3 "Note order") is applied
 * downstream, over this function's (already-filtered) output, never re-derived here.
 *
 * @param notes - an item's unfiltered notes, in the order `parseDescribed()` produced them.
 * @param cfg - the active resolved configuration; only `.nodeNotes[].uri`/`.visible` are read.
 * @returns a NEW array of the kept notes, in their original relative order. Its `.length` is the
 *   count the UI renders (FR-008a/FR-009) — the filtered count, never the wire array's length.
 */
export function visibleNotes(
  notes: readonly ItemNote[],
  cfg: ResolvedConfig
): ItemNote[] {
  const visibleKindUris = new Set(
    cfg.nodeNotes.filter((entry) => entry.visible).map((entry) => entry.uri)
  );

  return notes.filter(
    (note) => note.kindUri !== null && visibleKindUris.has(note.kindUri)
  );
}
