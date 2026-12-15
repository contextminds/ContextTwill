/**
 * Typed fetchers for the workspace & team administration feature's backend calls
 * (008-workspace-team-admin) — normative semantics in
 * specs/008-workspace-team-admin/contracts/backend-usage.md (the 15-operation table; wire
 * quirks 1 NoData / 2 Id normalization / 3 path-segment encoding / 4 settings conditional
 * update / 5 role change / 6 403-is-authz / 7 error envelope / 8 nested-vs-bare Team) and
 * research.md D-005 (settings save retry-once mechanics), D-008 (add-member input + path
 * encoding), D-010 (error surfacing); decisions-log.md D-013 (this module owns the settings
 * WRITE only — the settings READ-for-display is `$lib/config`'s `fetchWorkspaceSettings`,
 * feature 004, reused unchanged and NOT reimplemented here; this module exposes no settings
 * read-for-display function of its own).
 *
 * Mirrors `src/lib/user-settings/api.ts` (`UpdateUserError` → `AdminApiError`) and
 * `src/lib/library/api.ts` (shared `authFetch`-wrapping transport helpers): every call passes
 * `{ sessionExpiryStatuses: new Set([401]) }` to `authFetch` ($lib/auth, feature 002) — every
 * operation this feature calls can genuinely 403 as an authorization outcome
 * (contracts/backend-usage.md quirk 6: a member/viewer probing an endpoint, an editor outside
 * their own team, a non-owner attempting an owner-only action, …), never session expiry. A real
 * 401 still triggers `authFetch`'s default session-expiry redirect (it throws
 * `SessionExpiredError`, which every fetcher here lets propagate unchanged — the page is being
 * left).
 *
 * Response bodies are parsed at the boundary through this feature's leaf parsers (`./parse.ts`)
 * so every consumer of this module sees the normalized `./types.ts` internal shapes, never raw
 * wire ids/shapes. This file is NOT itself a leaf module (it imports `$lib/auth`) — expected of
 * an api module; the leaf-module/live-tier rule binds `./types.ts`, `./parse.ts`,
 * `./wildcard.ts` and `./kb-language.ts` instead (decisions-log.md D-013).
 */

import { authFetch, SessionExpiredError } from '$lib/auth';

import { applyKbLanguageDefault } from './kb-language';
import {
  parseAdminUsers,
  parseErrorEnvelope,
  parseFileInfo,
  parseTeam,
  parseTeamMembers,
  parseTeams
} from './parse';
import type {
  AdminTeam,
  AdminTeamMember,
  AdminUser,
  FileInfoWire,
  TeamMemberWire,
  TeamWire,
  TeamWithFoldersWire,
  UserWire
} from './types';

/**
 * Explicitly pins `authFetch`'s `sessionExpiryStatuses` to `{401}`, matching the global default.
 * A 403 on any of this feature's endpoints is a genuine authorization outcome that
 * must surface truthfully via `AdminApiError` (contracts/backend-usage.md quirk 6; research.md
 * D-010), never a session-expiry redirect.
 */
const SESSION_EXPIRY_STATUSES = new Set([401]);

/** `authFetch` deps every call in this module passes — see {@link SESSION_EXPIRY_STATUSES}. */
const AUTH_FETCH_DEPS = { sessionExpiryStatuses: SESSION_EXPIRY_STATUSES };
const WORKSPACE_DELETE_TIMEOUT_MS = 210_000;

/**
 * Non-200 response on a workspace-administration endpoint. Mirrors
 * `src/lib/user-settings/api.ts`'s `UpdateUserError` exactly (same feature family:
 * form-encoded or JSON body + `{code,message}` `Error` envelope + `authFetch`) — `status` and
 * `code` (when the backend's envelope parses, contracts/backend-usage.md quirk 7) are for UI
 * mapping (research.md D-010: e.g. FR-006 "user not found" is a 400 with no other
 * discriminator); `message` carries the backend's raw text for logging/fallback display only.
 */
export class AdminApiError extends Error {
  readonly status: number;
  readonly code?: string;

  constructor(status: number, code?: string, message?: string) {
    super(
      message ?? `Workspace administration request failed with status ${status}`
    );
    this.name = 'AdminApiError';
    this.status = status;
    this.code = code;
  }
}

/**
 * Builds an `AdminApiError` from a non-ok `Response`, defensively parsing the openapi `Error`
 * envelope (`{code, message}`, contracts/backend-usage.md quirk 7) via `./parse.ts`'s
 * `parseErrorEnvelope` — which itself never throws, so a proxy/gateway failure whose body is
 * absent or not the envelope shape still yields a status-bearing `AdminApiError` with `code`
 * left `undefined` (research.md D-010), never a secondary crash reading the error body.
 */
async function toAdminApiError(response: Response): Promise<AdminApiError> {
  const body = await response.json().catch(() => null);
  const envelope = parseErrorEnvelope(body);

  return new AdminApiError(response.status, envelope?.code, envelope?.message);
}

// ---------------------------------------------------------------------------
// URL builders (private — every op's path per contracts/backend-usage.md).
// ---------------------------------------------------------------------------

function workspaceUrl(workspaceId: string): string {
  return `/api/workspace/${encodeURIComponent(workspaceId)}`;
}

export async function deleteWorkspace(
  workspaceId: string
): Promise<'deleted' | 'uncertain'> {
  let response: Response;
  try {
    response = await authFetch(
      workspaceUrl(workspaceId),
      {
        method: 'DELETE',
        redirect: 'error',
        signal: AbortSignal.timeout(WORKSPACE_DELETE_TIMEOUT_MS)
      },
      AUTH_FETCH_DEPS
    );
  } catch (error) {
    if (error instanceof SessionExpiredError) throw error;
    return 'uncertain';
  }

  if (response.status === 200 || response.status === 204) return 'deleted';
  if (response.status === 403) throw await toAdminApiError(response);
  return 'uncertain';
}

export async function checkWorkspaceAfterDelete(
  workspaceId: string
): Promise<'present' | 'inaccessible' | 'unknown'> {
  const response = await authFetch(
    workspaceUrl(workspaceId),
    {
      cache: 'no-store',
      redirect: 'error',
      signal: AbortSignal.timeout(15_000)
    },
    AUTH_FETCH_DEPS
  );
  if (response.status === 403) return 'inaccessible';
  if (response.status !== 200) return 'unknown';
  const detail = (await response.json()) as { role?: string };
  if (typeof detail?.role !== 'string') return 'unknown';
  return detail.role === 'owner' ? 'present' : 'inaccessible';
}

function teamsUrl(workspaceId: string): string {
  return `${workspaceUrl(workspaceId)}/teams`;
}

function teamUrl(workspaceId: string, teamId: string): string {
  return `${teamsUrl(workspaceId)}/${encodeURIComponent(teamId)}`;
}

function teamMembersUrl(workspaceId: string, teamId: string): string {
  return `${teamUrl(workspaceId, teamId)}/members`;
}

function secondaryOwnersUrl(workspaceId: string): string {
  return `${workspaceUrl(workspaceId)}/secondary-owners`;
}

function transferOwnershipUrl(workspaceId: string): string {
  return `${workspaceUrl(workspaceId)}/transfer-ownership`;
}

function settingsUrl(workspaceId: string): string {
  return `${workspaceUrl(workspaceId)}/settings`;
}

/**
 * Path-segment encoder for the two DELETE operations whose identifier is an email or a
 * `*@domain` wildcard (ops 8/15, contracts/backend-usage.md quirk 3; research.md D-008). Plain
 * `encodeURIComponent` leaves `!'()*` unescaped (they sit in the JS "unreserved" set left alone
 * by spec — a well-known gotcha; MDN documents the same `fixedEncodeURIComponent` workaround
 * used here), so `*@example.org` would otherwise become `*%40example.org` — NOT the contract's
 * `%2A%40example.org`. This helper escapes those five characters too; for a plain email (none of
 * which appear in a valid address) it produces the exact same output as bare
 * `encodeURIComponent`. Used ONLY for these two DELETE path segments — POST form-body emails
 * (`addTeamMember`) go through `URLSearchParams`, which is unaffected by this concern.
 */
function encodeMemberPathSegment(value: string): string {
  return encodeURIComponent(value).replace(
    /[!'()*]/g,
    (char) => `%${char.charCodeAt(0).toString(16).toUpperCase()}`
  );
}

// ---------------------------------------------------------------------------
// Generic transport helpers (private).
// ---------------------------------------------------------------------------

/** Shared GET-and-parse-JSON helper. Non-ok response → throws `AdminApiError`. */
async function getJson<T>(url: string, init: RequestInit = {}): Promise<T> {
  const response = await authFetch(url, init, AUTH_FETCH_DEPS);

  if (!response.ok) {
    throw await toAdminApiError(response);
  }

  return (await response.json()) as T;
}

/**
 * Shared `application/x-www-form-urlencoded` POST helper for every `NoData` mutation
 * (contracts/backend-usage.md quirk 1) — the success response is never `.json()`-parsed.
 * Non-ok response → throws `AdminApiError`.
 */
async function formPost(
  url: string,
  fields: Record<string, string>
): Promise<void> {
  const response = await authFetch(
    url,
    {
      method: 'POST',
      headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
      body: new URLSearchParams(fields)
    },
    AUTH_FETCH_DEPS
  );

  if (!response.ok) {
    throw await toAdminApiError(response);
  }
}

/**
 * `formPost`'s JSON-returning counterpart — for the ONE mutation whose success response carries
 * a body instead of `NoData`: team-create (op 10, contracts/backend-usage.md quirk 8, returns
 * the bare `Team`). Non-ok response → throws `AdminApiError`.
 */
async function formPostJson<T>(
  url: string,
  fields: Record<string, string>
): Promise<T> {
  const response = await authFetch(
    url,
    {
      method: 'POST',
      headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
      body: new URLSearchParams(fields)
    },
    AUTH_FETCH_DEPS
  );

  if (!response.ok) {
    throw await toAdminApiError(response);
  }

  return (await response.json()) as T;
}

/**
 * Shared bare-DELETE helper for every removal mutation (`NoData` success, quirk 1). Non-ok
 * response → throws `AdminApiError`.
 */
async function del(url: string): Promise<void> {
  const response = await authFetch(url, { method: 'DELETE' }, AUTH_FETCH_DEPS);

  if (!response.ok) {
    throw await toAdminApiError(response);
  }
}

// ---------------------------------------------------------------------------
// Workspace identity (op 2, FR-002).
// ---------------------------------------------------------------------------

/**
 * `POST /api/workspace/{workspaceId}` (op 2) — renames the workspace (FR-002, owner-only; a
 * non-owner caller gets a 403 → `AdminApiError`, surfaced by the caller as a form error).
 * `NameForm` body (`name`), `NoData` success.
 */
export async function renameWorkspace(
  workspaceId: string,
  name: string
): Promise<void> {
  await formPost(workspaceUrl(workspaceId), { name });
}

// ---------------------------------------------------------------------------
// Ownership transfer (op 5, FR-005/FR-006).
// ---------------------------------------------------------------------------

/**
 * `POST /api/workspace/{workspaceId}/transfer-ownership` (op 5) — transfers ownership to
 * `email` (FR-005, owner-only; issued directly, no confirmation step per research.md D-006).
 * `NoData` success; a 400 (target email not found, FR-006) or 403 → `AdminApiError`.
 */
export async function transferOwnership(
  workspaceId: string,
  email: string
): Promise<void> {
  await formPost(transferOwnershipUrl(workspaceId), { user: email });
}

// ---------------------------------------------------------------------------
// Secondary owners / admins (ops 6, 7, 8; FR-006/FR-007).
// ---------------------------------------------------------------------------

/**
 * `GET /api/workspace/{workspaceId}/secondary-owners` (op 6) — the admin list (FR-007). Each
 * wire `User` is normalized via `./parse.ts`'s `parseAdminUsers`. Non-200 → `AdminApiError`
 * (e.g. 403 when the caller isn't owner/admin — the section is gated client-side too, but the
 * backend is the actual boundary, contracts/backend-usage.md quirk 6).
 */
export async function getSecondaryOwners(
  workspaceId: string
): Promise<AdminUser[]> {
  const raw = await getJson<UserWire[]>(secondaryOwnersUrl(workspaceId));

  return parseAdminUsers(raw);
}

/**
 * `POST /api/workspace/{workspaceId}/secondary-owners` (op 7) — adds `email` as an admin
 * (FR-006/FR-007). `NoData` success; a 400 (target email not found, FR-006) or 403 →
 * `AdminApiError`.
 */
export async function addSecondaryOwner(
  workspaceId: string,
  email: string
): Promise<void> {
  await formPost(secondaryOwnersUrl(workspaceId), { user: email });
}

/**
 * `DELETE /api/workspace/{workspaceId}/secondary-owners/{email}` (op 8) — removes `email` from
 * the admin list (FR-007; acts immediately, no confirmation — research.md D-007). `email` is
 * the identifying PATH SEGMENT, encoded via `encodeMemberPathSegment` (contracts/backend-usage.md
 * quirk 3; research.md D-008). `NoData` success; non-200 → `AdminApiError`.
 */
export async function removeSecondaryOwner(
  workspaceId: string,
  email: string
): Promise<void> {
  await del(
    `${secondaryOwnersUrl(workspaceId)}/${encodeMemberPathSegment(email)}`
  );
}

// ---------------------------------------------------------------------------
// Teams (ops 9, 10, 11, 12; FR-009/FR-010).
// ---------------------------------------------------------------------------

/**
 * `GET /api/workspace/{workspaceId}/teams` (op 9) — the team list, server-filtered by the
 * caller's role (FR-009). Each nested `{team, folders}` entry is unwrapped and normalized via
 * `./parse.ts`'s `parseTeams` (contracts/backend-usage.md quirk 8 — distinct from the bare
 * `Team` `createTeam` returns). Non-200 → `AdminApiError`.
 */
export async function getTeams(workspaceId: string): Promise<AdminTeam[]> {
  const raw = await getJson<TeamWithFoldersWire[]>(teamsUrl(workspaceId));

  return parseTeams(raw);
}

/**
 * `POST /api/workspace/{workspaceId}/teams` (op 10) — creates a team (FR-010). `NameForm` body
 * (`name`); UNLIKE every other mutation in this module, the 200 response carries the bare,
 * newly-created `Team` as JSON (contracts/backend-usage.md quirk 8) — parsed via `./parse.ts`'s
 * `parseTeam`, never treated as `NoData`. A 400 (e.g. name too long) or 403 → `AdminApiError`.
 */
export async function createTeam(
  workspaceId: string,
  name: string
): Promise<AdminTeam> {
  const raw = await formPostJson<TeamWire>(teamsUrl(workspaceId), { name });

  return parseTeam(raw);
}

/**
 * `POST /api/workspace/{workspaceId}/teams/{teamId}` (op 11) — renames a team (FR-010; the
 * caller is responsible for never offering this on the immutable `isPrimary` team). `NameForm`
 * body (`name`), `NoData` success. A 400 (e.g. name too long) or 403 → `AdminApiError`.
 */
export async function renameTeam(
  workspaceId: string,
  teamId: string,
  name: string
): Promise<void> {
  await formPost(teamUrl(workspaceId, teamId), { name });
}

/**
 * `DELETE /api/workspace/{workspaceId}/teams/{teamId}` (op 12) — deletes a team (FR-010, behind
 * the caller's inline confirm — research.md D-007). `NoData` success; a 403 (e.g. the
 * `isPrimary` `Everyone` team cannot be deleted) → `AdminApiError`.
 */
export async function deleteTeam(
  workspaceId: string,
  teamId: string
): Promise<void> {
  await del(teamUrl(workspaceId, teamId));
}

// ---------------------------------------------------------------------------
// Team members (ops 13, 14, 15; FR-011–FR-020).
// ---------------------------------------------------------------------------

/**
 * `GET /api/workspace/{workspaceId}/teams/{teamId}/members` (op 13) — a team's member list,
 * fetched on first expand (FR-009/FR-013). Each wire `TeamMember` is normalized via
 * `./parse.ts`'s `parseTeamMembers` (id normalization, `isWildcard` derivation). Non-200 →
 * `AdminApiError`.
 */
export async function getTeamMembers(
  workspaceId: string,
  teamId: string
): Promise<AdminTeamMember[]> {
  const raw = await getJson<TeamMemberWire[]>(
    teamMembersUrl(workspaceId, teamId),
    { cache: 'no-store' }
  );

  return parseTeamMembers(raw);
}

/**
 * `POST /api/workspace/{workspaceId}/teams/{teamId}/members` (op 14) — adds `email` (a plain
 * address or a `*@domain` wildcard, research.md D-008) to the team with the given `editor` role
 * (FR-011–FR-016). ALSO the D-003 role-change vehicle: re-POSTing an already-present member with
 * the flipped `editor` flag changes their role in place (the backend updates `isEditor` rather
 * than creating a duplicate row) — there is no separate "change role" operation. `NoData`
 * success; a 400 (invalid email/wildcard) or 403 → `AdminApiError`.
 */
export async function addTeamMember(
  workspaceId: string,
  teamId: string,
  email: string,
  editor: boolean
): Promise<void> {
  await formPost(teamMembersUrl(workspaceId, teamId), {
    email,
    editor: String(editor)
  });
}

/**
 * `DELETE /api/workspace/{workspaceId}/teams/{teamId}/members/{email}` (op 15) — removes
 * `email` from the team (FR-011); removing from the `isPrimary` `Everyone` team removes the
 * person from the workspace entirely (FR-019, behind the caller's confirmation — research.md
 * D-007); an editor removing themselves is blocked client-side (FR-020), never attempted here.
 * `email` is the identifying PATH SEGMENT, encoded via `encodeMemberPathSegment` so a wildcard's
 * `*` becomes `%2A` per the contract's worked example (contracts/backend-usage.md quirk 3;
 * research.md D-008). `NoData` success; non-200 → `AdminApiError`.
 */
export async function removeTeamMember(
  workspaceId: string,
  teamId: string,
  email: string
): Promise<void> {
  await del(
    `${teamMembersUrl(workspaceId, teamId)}/${encodeMemberPathSegment(email)}`
  );
}

// ---------------------------------------------------------------------------
// Content-language save (ops 3+4 combined: conditional GET → PUT /settings) — D-005, D-013.
// ---------------------------------------------------------------------------

/**
 * `409`/`412` are the two conflict statuses the settings PUT can answer with (the openapi path
 * doc and its parameter doc disagree on which — contracts/backend-usage.md quirk 4 treats them
 * identically).
 */
function isConflictStatus(status: number): boolean {
  return status === 409 || status === 412;
}

export function isSettingsConflict(error: unknown): boolean {
  return error instanceof AdminApiError && isConflictStatus(error.status);
}

/**
 * Reads the current settings document and its `ETag` header for a conditional update (op 3).
 * The tag is not a body field: the document itself carries no
 * etag. This read is distinct from `$lib/config`'s public
 * `fetchWorkspaceSettings` (feature 004, decisions-log.md D-013) — it exists only because 004's
 * read-only loader discards the `ETag` a conditional write needs. Non-200 → throws
 * `AdminApiError` immediately (the caller never attempts a PUT without a successful GET).
 *
 * Passes `cache: 'no-store'` (T055, Phase 7 Convergence): this endpoint answers with `ETag` +
 * `Last-Modified` but NO `Cache-Control`, so absent this directive the browser applies RFC 9111
 * §4.2.2 heuristic freshness — and a same-URL PUT does NOT invalidate that cached entry against
 * this backend (measured live against staging). Without it, a conflict-retry GET here could read
 * back a STALE document + STALE `ETag`, silently round-tripping a stale copy of every OTHER
 * settings key on the next PUT (breaking research.md D-005's byte-round-trip guarantee) and
 * raising spurious 409/412 conflicts. Do not remove this as redundant.
 */
export async function getSettingsDocument(
  workspaceId: string
): Promise<{ doc: unknown; etag: string | null }> {
  const response = await authFetch(
    settingsUrl(workspaceId),
    { cache: 'no-store' },
    AUTH_FETCH_DEPS
  );

  if (!response.ok) {
    throw await toAdminApiError(response);
  }

  return {
    doc: (await response.json()) as unknown,
    etag: response.headers.get('ETag')
  };
}

/**
 * The private conditional-PUT step of `saveContentLanguage` (op 4) — sends `doc` as the full
 * `application/json` body, with `If-Match: <etag>` only when `etag` is non-null (an absent ETag
 * on the GET means an unconditional PUT — contracts/backend-usage.md quirk 4). The response
 * `FileInfo` is parsed via `./parse.ts`'s `parseFileInfo` on success (defensive shape
 * validation) — this feature does not need the returned `etag` itself, since a conflict retry
 * always re-GETs for a fresh one rather than reusing the PUT response's. Returns the raw
 * `Response` so the caller can branch on conflict-vs-other-failure without this helper
 * pre-judging that.
 */
async function putSettingsDocument(
  workspaceId: string,
  doc: unknown,
  etag: string | null
): Promise<Response> {
  const headers: Record<string, string> = {
    'Content-Type': 'application/json'
  };

  if (etag !== null) {
    headers['If-Match'] = etag;
  }

  const response = await authFetch(
    settingsUrl(workspaceId),
    { method: 'PUT', headers, body: JSON.stringify(doc) },
    AUTH_FETCH_DEPS
  );

  if (response.ok) {
    parseFileInfo((await response.json()) as FileInfoWire);
  }

  return response;
}

export async function writeSettingsDocument(
  workspaceId: string,
  doc: unknown,
  etag: string | null
): Promise<void> {
  const response = await putSettingsDocument(workspaceId, doc, etag);
  if (!response.ok) throw await toAdminApiError(response);
}

/** Outcome of one `saveContentLanguage` GET+apply+PUT attempt. */
type SaveAttempt = { ok: true } | { ok: false; response: Response };

/**
 * One full GET → `applyKbLanguageDefault` → PUT attempt (research.md D-005). The GET failing
 * throws `AdminApiError` directly (propagates out of `saveContentLanguage` immediately, no PUT
 * attempted); the PUT failing resolves `{ ok: false, response }` so the caller can decide
 * whether the failure is retry-eligible (409/412) without this function re-implementing that
 * policy — `saveContentLanguage` is the only caller and the only place the retry-once budget is
 * enforced.
 */
async function attemptSaveContentLanguage(
  workspaceId: string,
  language: string
): Promise<SaveAttempt> {
  const { doc, etag } = await getSettingsDocument(workspaceId);
  const nextDoc = applyKbLanguageDefault(doc, language);
  const response = await putSettingsDocument(workspaceId, nextDoc, etag);

  return response.ok ? { ok: true } : { ok: false, response };
}

/**
 * Saves the workspace's content-language selection (FR-003) — a read-modify-write over the
 * settings document (ops 3+4 combined; research.md D-005; decisions-log.md D-013, which reserves
 * this write surface to 008 alone). Conditional GET (capturing the response `ETag` header when
 * present) → `applyKbLanguageDefault` changes ONLY `kbLanguage.default`, round-tripping every
 * other document key byte-identical (`./kb-language.ts`) → PUT the full document back with
 * `If-Match: <etag>` when one was captured.
 *
 * On a `409` or `412` (contracts/backend-usage.md quirk 4 — the path and parameter docs disagree
 * on which, so both are treated identically) the save re-GETs, re-applies `language` onto the
 * FRESH document, and retries the PUT EXACTLY ONCE; a second conflict (or any other failure on
 * the retried PUT) rejects with `AdminApiError` — there is no third attempt and no separate
 * conflict error class, callers distinguish a conflict-after-retry by `error.status` being 409
 * or 412. A non-conflict PUT failure (e.g. 403) on the FIRST attempt rejects immediately, no
 * retry. A failed initial GET rejects immediately, no PUT ever attempted.
 *
 * Callers are expected to invoke this only when a well-formed `kbLanguage` is already known to
 * exist (i.e. after `./kb-language.ts`'s `extractKbLanguage` returned non-`null` for the
 * currently displayed document) — this function does not itself validate that the document it
 * reads carries a usable `kbLanguage`, mirroring `applyKbLanguageDefault`'s own precondition.
 */
export async function saveContentLanguage(
  workspaceId: string,
  language: string
): Promise<void> {
  const first = await attemptSaveContentLanguage(workspaceId, language);

  if (first.ok) {
    return;
  }

  if (!isConflictStatus(first.response.status)) {
    throw await toAdminApiError(first.response);
  }

  const second = await attemptSaveContentLanguage(workspaceId, language);

  if (second.ok) {
    return;
  }

  throw await toAdminApiError(second.response);
}
