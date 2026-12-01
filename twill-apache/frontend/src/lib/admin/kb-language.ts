/**
 * Settings-document `kbLanguage` helpers (feature 008-workspace-team-admin) — the workspace
 * content-language selection (spec FR-003), stored at the `kbLanguage` key of the workspace
 * settings document (the workspace `customization.json`; implementation-details.md "Settings
 * document structure").
 *
 * Normative behavior: research.md D-005 (content-language save is a read-modify-write; a
 * missing/malformed `kbLanguage` key means "no usable selection" — never invented — so the
 * control renders disabled with a truthful note); implementation-details.md "Settings document
 * structure" (`kbLanguage.available` is the prepared list of full English language names,
 * `kbLanguage.default` the current selection and must remain a member of `available`; a save
 * changes ONLY that one key and round-trips every other section — including `workspaceName`,
 * the backend-internal name this feature never touches — byte-identical).
 *
 * LEAF MODULE — zero `$lib`/`$app` imports (decisions-log.md D-013): only the sibling `./types`
 * type import is allowed. This file must stay importable from the standalone
 * `tests/live/vitest.config.ts`, which has no SvelteKit runtime and cannot resolve `$lib`/`$app`
 * — the live tier flips `kbLanguage.default` through these exact functions (T035). Both
 * functions are pure and operate on `unknown` JSON: no network, no mutation of their input.
 */

import type { KbLanguage } from './types';

/** A non-null, non-array object — the shape both `doc` and `doc.kbLanguage` must have. */
function isPlainObject(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value);
}

/** An array whose every element is a `string` (narrows via `Array#every`'s guard overload). */
function isStringArray(value: unknown): value is string[] {
  return (
    Array.isArray(value) &&
    value.every((entry): entry is string => typeof entry === 'string')
  );
}

/**
 * Extracts the settings document's content-language selection.
 *
 * Returns `{ available, selected }` only when `doc.kbLanguage` is well-formed: a plain object
 * whose `available` is a non-empty string array and whose `default` is a string that is a
 * member of `available` (case-sensitive). Every other shape yields `null` — this function never
 * invents a selection for a malformed document (research.md D-005): a non-object `doc`; a
 * missing or non-object `kbLanguage`; an `available` that is missing, not an array, or empty; a
 * `default` that is missing, not a string, or not present (exactly, case-sensitively) in
 * `available`. Callers render the language control disabled with an explanatory note when this
 * returns `null`.
 */
export function extractKbLanguage(doc: unknown): KbLanguage | null {
  if (!isPlainObject(doc)) {
    return null;
  }

  const kbLanguage = doc.kbLanguage;
  if (!isPlainObject(kbLanguage)) {
    return null;
  }

  const available = kbLanguage.available;
  if (!isStringArray(available) || available.length === 0) {
    return null;
  }

  const selected = kbLanguage.default;
  if (typeof selected !== 'string' || !available.includes(selected)) {
    return null;
  }

  return { available, selected };
}

/**
 * Returns a NEW settings document with `kbLanguage.default` set to `next`; `doc` is never
 * mutated. Every other key — top-level and nested, including keys unknown to this feature (the
 * domain-model sections, `workspaceName`, …) — is preserved verbatim: same values AND the same
 * insertion order, so `JSON.stringify` on the result matches a same-order clone of the input
 * except for the one changed value (implementation-details.md "Settings document structure": a
 * save PUTs the WHOLE document back, only `kbLanguage.default` may differ).
 *
 * Implementation note: this deep-clones `doc` with `structuredClone` (order-preserving — same
 * own-property enumeration order `JSON.stringify`/`JSON.parse` use) and reassigns `.default` on
 * the clone, rather than rebuilding any object with a new key order.
 *
 * Callers are expected to invoke this only after `extractKbLanguage(doc)` has confirmed a
 * well-formed `kbLanguage`; this function does not re-validate document shape.
 */
export function applyKbLanguageDefault(doc: unknown, next: string): unknown {
  const clone = structuredClone(doc) as Record<string, unknown>;
  const kbLanguage = clone.kbLanguage as Record<string, unknown>;

  kbLanguage.default = next;

  return clone;
}
