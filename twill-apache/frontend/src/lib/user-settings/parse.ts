/**
 * Wire-to-internal parser for the user-settings feature's error responses (feature 007
 * user-settings).
 *
 * LEAF MODULE — zero imports (mirrors `src/lib/shell/api/parse.ts`'s "Parsers live in a leaf
 * module" decision, decisions-log.md 2026-07-08): this file must be importable from the
 * standalone `tests/live/vitest.config.ts` (no SvelteKit runtime, no `$lib`/`$app`
 * resolution). Do not add any import here, even type-only.
 */

/**
 * Parses a raw `POST /api/user` 400 response body against the backend `Error` schema
 * (`contracts/backend-usage.md` — `{code, message}`).
 *
 * Returns the narrowed `{ code, message }` object only when `raw` is a non-null,
 * non-array object whose `code` AND `message` fields are both strings. Returns `null` for
 * every other shape (missing fields, wrong field types, or `raw` not itself a plain object —
 * including strings, numbers, `null`, `undefined`, and arrays) rather than throwing, so
 * callers can fall back to a generic error presentation when the body doesn't match the
 * documented contract.
 */
export function parseErrorBody(
  raw: unknown
): { code: string; message: string } | null {
  if (typeof raw !== 'object' || raw === null || Array.isArray(raw)) {
    return null;
  }

  const value = raw as Record<string, unknown>;

  if (typeof value.code !== 'string' || typeof value.message !== 'string') {
    return null;
  }

  return { code: value.code, message: value.message };
}
