/**
 * Wire-to-internal parsers for workspace & team administration
 * (008-workspace-team-admin) — normative behavior in
 * specs/008-workspace-team-admin/data-model.md ("Wire shapes consumed", "Internal model") and
 * specs/008-workspace-team-admin/contracts/backend-usage.md ("Wire quirks the implementation
 * MUST honor", quirks 2, 7, 8).
 *
 * LEAF MODULE — imports ONLY `./types` and `../shell/api/id` (mirrors
 * `src/lib/shell/api/parse.ts` and `src/lib/library/parse.ts`, decisions-log.md "Parsers live
 * in a leaf module"): this file must be importable from the standalone
 * `tests/live/vitest.config.ts` (no SvelteKit runtime, no `$lib`/`$app` resolution). Do not add
 * any import here beyond `./types`/`../shell/api/id`, even type-only.
 */

import { MalformedIdError, normalizeId } from '../shell/api/id';
import type {
  AdminTeam,
  AdminTeamMember,
  AdminUser,
  ErrorEnvelope,
  FileInfoWire,
  TeamMemberWire,
  TeamWire,
  TeamWithFoldersWire,
  UserWire
} from './types';

/**
 * Parses a raw `GET /teams` response (`TeamWithFoldersWire[]`, op 9) into `AdminTeam[]`,
 * unwrapping each nested `{team, folders}` entry (contracts/backend-usage.md quirk 8 — do not
 * confuse with the bare `Team` shape returned by team-create/get, see `parseTeam`). `team.id`
 * and every `folders` entry are normalized via `normalizeId` (quirk 2); `isPrimary` passes
 * through verbatim (data-model.md "Wire shapes consumed", row `Team`; research.md D-004 —
 * marks the immutable `Everyone` team). The wire `workspace` field is dropped — `AdminTeam`
 * carries none (data-model.md "Internal model").
 *
 * @throws {Error} when `wire` is not an array, or an entry's `folders` is not an array.
 * @throws {MalformedIdError} when an entry (or its nested `team`) is not a plain object — this
 *   also rejects a bare, non-nested `Team` entry (quirk 8) — or any `Id`-bearing field
 *   (`team.id`, a `folders` entry) cannot be normalized (quirk 2).
 */
export function parseTeams(wire: TeamWithFoldersWire[]): AdminTeam[] {
  if (!Array.isArray(wire)) {
    throw new Error(
      `Expected a TeamWithFoldersWire[] array, got: ${describeShape(wire)}`
    );
  }

  return wire.map((entry, index) => parseTeamWithFoldersEntry(entry, index));
}

/** Unwraps one `GET /teams` entry (`{team, folders}`) into an `AdminTeam`. */
function parseTeamWithFoldersEntry(entry: unknown, index: number): AdminTeam {
  if (typeof entry !== 'object' || entry === null || Array.isArray(entry)) {
    throw new MalformedIdError(`teams[${index}].team`, entry);
  }

  const value = entry as Record<string, unknown>;
  const rawTeam = value.team;

  if (
    typeof rawTeam !== 'object' ||
    rawTeam === null ||
    Array.isArray(rawTeam)
  ) {
    throw new MalformedIdError(`teams[${index}].team`, rawTeam);
  }

  const rawFolders = value.folders;

  if (!Array.isArray(rawFolders)) {
    throw new Error(
      `Expected an array at "teams[${index}].folders", got: ${describeShape(rawFolders)}`
    );
  }

  const team = rawTeam as Record<string, unknown>;
  const folderIds = rawFolders.map((folderId, folderIndex) =>
    normalizeId(folderId, `teams[${index}].folders[${folderIndex}]`)
  );

  return toAdminTeam(team, `teams[${index}].team.id`, folderIds);
}

/**
 * Parses the bare `Team` shape returned by team-create (op 10) and team-get (op 12) into an
 * `AdminTeam` (contracts/backend-usage.md quirk 8 — distinct from the `GET /teams` nested
 * `{team, folders}` entry, see `parseTeams`). `id` is normalized via `normalizeId` (quirk 2);
 * `isPrimary` passes through verbatim (research.md D-004); `folderIds` is always `[]` — this
 * shape carries no `folders` field on the wire. The wire `workspace` field is dropped
 * (data-model.md "Internal model" — `AdminTeam` carries none).
 *
 * @throws {MalformedIdError} when `wire` is not a plain object, or `id` cannot be normalized
 *   (quirk 2).
 */
export function parseTeam(wire: TeamWire): AdminTeam {
  const raw = wire as unknown;

  if (typeof raw !== 'object' || raw === null || Array.isArray(raw)) {
    throw new MalformedIdError('team', raw);
  }

  return toAdminTeam(raw as Record<string, unknown>, 'team.id', []);
}

/** Shared `id`/`name`/`isPrimary` mapping for `parseTeams` and `parseTeam`. */
function toAdminTeam(
  value: Record<string, unknown>,
  idContext: string,
  folderIds: string[]
): AdminTeam {
  return {
    id: normalizeId(value.id, idContext),
    name: String(value.name),
    isPrimary: Boolean(value.isPrimary),
    folderIds
  };
}

/**
 * Parses a raw `GET /teams/{teamId}/members` response (`TeamMemberWire[]`, op 13) into
 * `AdminTeamMember[]`. `user.id` is normalized via `normalizeId` (quirk 2), falling back to the
 * sibling `user.email` for the unregistered-member wire quirk — see `normalizeTeamMemberId`;
 * `isEditor` passes through verbatim; `isWildcard` is derived structurally from a literal `*@`
 * email prefix (data-model.md "Internal model"; research.md D-008 — not validated, only the
 * prefix is checked). The wire `locale` field is dropped — `AdminTeamMember` carries none.
 *
 * @throws {Error} when `wire` is not an array.
 * @throws {MalformedIdError} when an entry's `user` is not a plain object, or `user.id` cannot
 *   be normalized AND no unregistered-member email fallback applies (quirk 2; see
 *   `normalizeTeamMemberId`).
 */
export function parseTeamMembers(wire: TeamMemberWire[]): AdminTeamMember[] {
  if (!Array.isArray(wire)) {
    throw new Error(
      `Expected a TeamMemberWire[] array, got: ${describeShape(wire)}`
    );
  }

  return wire.map((entry, index) => parseTeamMemberEntry(entry, index));
}

/** Parses one team member, including a pending code for a concrete account. */
function parseTeamMemberEntry(entry: unknown, index: number): AdminTeamMember {
  if (typeof entry !== 'object' || entry === null || Array.isArray(entry)) {
    throw new MalformedIdError(`teamMembers[${index}].user`, entry);
  }

  const value = entry as Record<string, unknown>;
  const rawUser = value.user;

  if (
    typeof rawUser !== 'object' ||
    rawUser === null ||
    Array.isArray(rawUser)
  ) {
    throw new MalformedIdError(`teamMembers[${index}].user`, rawUser);
  }

  const user = rawUser as Record<string, unknown>;
  const email = String(user.email);
  const isWildcard = email.startsWith('*@');
  const code = value.firstLoginCode;

  return {
    id: normalizeTeamMemberId(
      user.id,
      user.email,
      `teamMembers[${index}].user.id`
    ),
    email,
    nick: String(user.nick),
    isEditor: Boolean(value.isEditor),
    isWildcard,
    ...(!isWildcard && typeof code === 'string' && code.trim()
      ? { firstLoginCode: code }
      : {})
  };
}

/**
 * Normalizes a team member's `user.id`, with a narrow fallback for the live backend's
 * unregistered-member wire quirk (contracts/backend-usage.md quirk 2, found 2026-07-12): `GET
 * .../members` represents an unregistered member — every wildcard `*@domain` entry, plus any
 * other added-by-email account with no registered user — with `user.id` shaped as `{ email }`
 * instead of the usual `name`/`uri`/array variant. `normalizeId` deliberately never accepts
 * that shape (an `email` variant is documented but "not a usable canonical id at this
 * boundary" per `src/lib/shell/api/id.ts`), so left unhandled the resulting `MalformedIdError`
 * propagated out of `parseTeamMembers`'s `.map()` and aborted the ENTIRE team's member list —
 * one unregistered row broke every registered row alongside it.
 *
 * Using the member's email as `id` here is safe because `AdminTeamMember.id` is used ONLY for
 * the FR-020 self-guard compare (`member.id === currentUserId`, `TeamMembers.svelte`) — never
 * for row keying — and the signed-in user is always a registered account, so an unregistered
 * member's email-as-id can never falsely satisfy that compare. The member's `email` field is
 * also already the stable identifier for mutations regardless (the member-DELETE endpoint
 * addresses by email, including wildcards).
 *
 * The fallback is deliberately narrow, never a blanket sentinel — two conditions must BOTH
 * hold, or the original `MalformedIdError` rethrows (a genuinely corrupted id — `{}`, `null`,
 * an empty array, … — still throws loudly even when a sibling email happens to be present):
 * 1. `rawId` structurally matches the exact unregistered-id shape (a plain, non-array object
 *    carrying a string `email` property) — see `isUnregisteredIdShape`.
 * 2. `siblingEmail` — the TOP-LEVEL `user.email` field, deliberately never `rawId.email`, which
 *    can differ (disambiguated by a dedicated test) — is itself a non-empty string.
 *
 * @throws {MalformedIdError} when `normalizeId` rejects `rawId` and either fallback condition
 *   above does not hold.
 */
function normalizeTeamMemberId(
  rawId: unknown,
  siblingEmail: unknown,
  context: string
): string {
  try {
    return normalizeId(rawId, context);
  } catch (error) {
    if (
      error instanceof MalformedIdError &&
      isUnregisteredIdShape(rawId) &&
      typeof siblingEmail === 'string' &&
      siblingEmail.length > 0
    ) {
      return siblingEmail;
    }

    throw error;
  }
}

/**
 * Structural check for the backend's unregistered-member `user.id` shape: a plain, non-array
 * object carrying a string `email` property (never the ordinary `name`/`uri` variants
 * `normalizeId` already accepts, and never an array of variants). The property's VALUE is
 * intentionally not read here — `normalizeTeamMemberId` always uses the sibling top-level
 * `user.email` instead, never this nested one.
 */
function isUnregisteredIdShape(rawId: unknown): boolean {
  return (
    typeof rawId === 'object' &&
    rawId !== null &&
    !Array.isArray(rawId) &&
    typeof (rawId as Record<string, unknown>).email === 'string'
  );
}

/**
 * Parses a raw `GET /secondary-owners` response (`UserWire[]`, op 6) into `AdminUser[]`
 * (data-model.md "Internal model" — also the input to Owner-badge resolution, `isOwnerEntry`).
 * `id` is normalized via `normalizeId` (quirk 2); the wire `locale` field is dropped —
 * `AdminUser` carries none.
 *
 * @throws {Error} when `wire` is not an array.
 * @throws {MalformedIdError} when an entry is not a plain object, or its `id` cannot be
 *   normalized (quirk 2).
 */
export function parseAdminUsers(wire: UserWire[]): AdminUser[] {
  if (!Array.isArray(wire)) {
    throw new Error(`Expected a UserWire[] array, got: ${describeShape(wire)}`);
  }

  return wire.map((entry, index) => parseAdminUserEntry(entry, index));
}

/** Parses one `UserWire` entry into an `AdminUser`. */
function parseAdminUserEntry(entry: unknown, index: number): AdminUser {
  if (typeof entry !== 'object' || entry === null || Array.isArray(entry)) {
    throw new MalformedIdError(`adminUsers[${index}]`, entry);
  }

  const value = entry as Record<string, unknown>;

  return {
    id: normalizeId(value.id, `adminUsers[${index}].id`),
    email: String(value.email),
    nick: String(value.nick)
  };
}

/**
 * The normalized counterpart of the wire `FileInfo` (`PUT /settings` response, op 4) —
 * produced by `parseFileInfo`. `./types.ts` (T005) declares no internal counterpart for this
 * shape (data-model.md "Internal model" lists none), so this feature declares its own here,
 * mirroring `src/lib/library/parse.ts`'s locally-declared `ParsedFolder`/`ParsedTeam`
 * convention. `etag` is the field this feature actually consumes: it feeds the next
 * conditional `PUT ... If-Match` (research.md D-005; contracts/backend-usage.md quirk 4). No
 * field on this shape is `Id`-bearing.
 */
export interface ParsedFileInfo {
  path: string;
  size: number;
  lastModified: number;
  contentType: string | null;
  etag: string;
}

/**
 * Parses a raw `PUT /settings` response body (`FileInfoWire`, op 4) into `ParsedFileInfo`,
 * surfacing `etag` verbatim (research.md D-005). No `Id`-bearing field exists on this shape
 * (contrast `parseTeams`/`parseTeam`/`parseTeamMembers`/`parseAdminUsers`), so the only failure
 * mode is a non-object body.
 *
 * @throws {Error} when `wire` is not a plain object.
 */
export function parseFileInfo(wire: FileInfoWire): ParsedFileInfo {
  const raw = wire as unknown;

  if (typeof raw !== 'object' || raw === null || Array.isArray(raw)) {
    throw new Error(`Expected a FileInfo object, got: ${describeShape(raw)}`);
  }

  const value = raw as Record<string, unknown>;

  return {
    path: String(value.path),
    size: Number(value.size),
    lastModified: Number(value.lastModified),
    contentType:
      value.contentType === undefined || value.contentType === null
        ? null
        : String(value.contentType),
    etag: String(value.etag)
  };
}

/**
 * Defensively parses a non-200 response body (openapi `Error` envelope: `{code, message}`,
 * contracts/backend-usage.md quirk 7) into an `ErrorEnvelope`. Returns `null` — NEVER throws —
 * whenever `body` is missing, non-JSON, non-object/array, or has a `code`/`message` that is
 * absent or not a `string` (a proxy/gateway failure may return a body that doesn't match this
 * shape at all; research.md D-010).
 */
export function parseErrorEnvelope(body: unknown): ErrorEnvelope | null {
  if (typeof body !== 'object' || body === null || Array.isArray(body)) {
    return null;
  }

  const value = body as Record<string, unknown>;

  if (typeof value.code === 'string' && typeof value.message === 'string') {
    return { code: value.code, message: value.message };
  }

  return null;
}

/** Bounded, safe description of an unexpected shape for a thrown structural-violation message. */
function describeShape(value: unknown): string {
  if (Array.isArray(value)) {
    return `array(length=${value.length})`;
  }

  return typeof value;
}
