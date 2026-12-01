/**
 * Wire-to-internal parsers for the workspace shell's `Id`-bearing entities (feature
 * live-backend-testing) — normative behavior in
 * specs/live-backend-testing/contracts/id-normalization.md ("Parsers" section).
 *
 * LEAF MODULE — imports ONLY `./id` and `./types` (decisions-log.md "Parsers live in a leaf
 * module", 2026-07-08): this file must be importable from the standalone
 * `tests/live/vitest.config.ts` (no SvelteKit runtime, no `$lib`/`$app` resolution). Do not
 * add any import here beyond `./id`/`./types`, even type-only — anything reaching `$lib/auth`
 * (transitively `$app/navigation`) breaks the live tier's clean-skip guarantee for any file
 * that imports these parsers.
 */

import { MalformedIdError, normalizeId } from './id';
import type { User, Workspace } from './types';

/**
 * Parses a raw `GET /api/workspace(/{id})` workspace body into the internal `Workspace`
 * shape, normalizing its `id`/`owner` wire `Id` fields (research.md D5).
 *
 * `raw` must be a non-null, non-array object — anything else (including `null`/`undefined`/
 * arrays/scalars) throws `MalformedIdError` immediately with context `'workspace'` rather than
 * risking a confusing property-access error, keeping this boundary's ONLY failure mode a loud,
 * diagnosable throw (never a sentinel, per `normalizeId`'s own contract). `name` is coerced
 * with `String()` — the wire's `name` field is not an `Id` shape and is not part of this
 * feature's normalization concern.
 *
 * @throws {MalformedIdError} when `raw` is not a plain object, or when `id`/`owner` cannot be
 *   normalized to a usable id (contracts/id-normalization.md "Surfacing": this propagates to
 *   callers exactly like `ShellApiError` on the list path, and — unlike a non-200 response — is
 *   NEVER degraded to `null` on the detail path).
 */
export function parseWorkspace(raw: unknown): Workspace {
  if (typeof raw !== 'object' || raw === null || Array.isArray(raw)) {
    throw new MalformedIdError('workspace', raw);
  }

  const value = raw as Record<string, unknown>;

  return {
    id: normalizeId(value.id, 'workspace.id'),
    owner: normalizeId(value.owner, 'workspace.owner'),
    name: String(value.name)
  };
}

/**
 * Parses a raw `GET /api/user` body into the internal `User` shape, normalizing its `id`
 * wire `Id` field (research.md D5). Preserves the existing wire field semantics from
 * `types.ts` verbatim: `email`/`nick` are coerced with `String()`, `locale` stays `string |
 * null` (a non-string, non-null `locale` coerces to `null` rather than throwing — only `id`
 * is a normalization boundary here, per contracts/id-normalization.md, which is silent on
 * `email`/`nick`/`locale`).
 *
 * @throws {MalformedIdError} when `raw` is not a plain object, or when `id` cannot be
 *   normalized to a usable id (propagates like `ShellApiError` — see `parseWorkspace`'s TSDoc
 *   and contracts/id-normalization.md "Surfacing").
 */
export function parseUser(raw: unknown): User {
  if (typeof raw !== 'object' || raw === null || Array.isArray(raw)) {
    throw new MalformedIdError('user', raw);
  }

  const value = raw as Record<string, unknown>;

  return {
    id: normalizeId(value.id, 'user.id'),
    email: String(value.email),
    nick: String(value.nick),
    locale: typeof value.locale === 'string' ? value.locale : null
  };
}
