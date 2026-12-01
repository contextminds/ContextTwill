/**
 * Typed fetchers for the document library & folders feature's backend calls
 * (feature 009-document-library-folders) — normative semantics in
 * specs/009-document-library-folders/contracts/backend-usage.md.
 *
 * Mirrors `src/lib/shell/api/index.ts`: every call goes through `authFetch` ($lib/auth,
 * feature 002); a genuine 401 clears the session, redirects to sign-in and throws
 * `SessionExpiredError`, which every fetcher here lets propagate unchanged — the page is being
 * left, callers must stop. Every `authFetch` call in this module opts OUT of `authFetch`'s
 * default 403-as-session-expiry handling (`SESSION_EXPIRY_STATUSES`, below — D-005): this
 * feature's ops can 403 as a genuine, truthfully-surfaced authorization outcome
 * (backend-usage.md 403 rows), never a session-expiry redirect. Response bodies are parsed at
 * the boundary through this feature's leaf parsers (`./parse.ts`) so every consumer sees the
 * normalized `./types.ts` shapes (never raw wire ids).
 *
 * THIS FILE IS PARTIAL BY DESIGN (T008): it started with only the two read fetchers that power
 * the whole browse surface (D-001) plus the shared authed helpers (`getJson`, `formPost`, `del`,
 * `fetchBlob`) and `LibraryApiError`. T039 EXTENDED it with the US3 document-detail fetchers
 * (`getGraph`, `getGraphFiles`, `getGraphFolders`, `updateGraph`, `deleteGraph`,
 * `fetchSourceFileBlob`, `openInNewTab`). T049 EXTENDED it further with the US4 folder + team
 * mutation fetchers (`createFolder`, `updateFolder`, `deleteFolder`, `getFolder`,
 * `addGraphToFolder`, `removeGraphFromFolder`, `getFolderTeams`, `addTeamToFolder`,
 * `getWorkspaceTeams`) — reusing these same shared helpers (plus the new `formPostJson`, for
 * op 2's JSON-returning POST) rather than duplicating them.
 */

import { authFetch } from '$lib/auth';
import { fillTab } from '$lib/shell/api/new-tab';

import {
  parseFiles,
  parseFolderTuple,
  parseGraphWithFolders,
  parseNoData,
  parseTeamWithPermissions,
  parseWorkspaceTeam
} from './parse';
import type { ParsedFolder, ParsedTeam } from './parse';
import type {
  DocumentFile,
  LibraryDocument,
  LibraryTeam,
  PermissionLevel
} from './types';

/**
 * Every call explicitly pins `authFetch`'s `sessionExpiryStatuses` to `{401}`, matching the
 * global default. Ops 12/13/14 (and the folder mutation ops) can genuinely return 403 as a
 * permission outcome
 * (backend-usage.md 403 rows) that must be surfaced truthfully via `LibraryApiError` (D-005,
 * D-010), not swallowed as a session-expiry redirect. A real 401 still triggers the session-
 * expiry redirect via `authFetch`.
 */
const SESSION_EXPIRY_STATUSES = new Set([401]);

/**
 * Non-200 response on a document-library endpoint. Mirrors `ShellApiError`
 * (`src/lib/shell/api/index.ts`) exactly — same shape, same message format — so callers and
 * error-surfacing code across features stay consistent (D-010: errors are surfaced truthfully,
 * with the backend `message` appended by the caller from `parseError` where available).
 */
export class LibraryApiError extends Error {
  readonly endpoint: string;
  readonly status: number;

  constructor(endpoint: string, status: number) {
    super(`${endpoint} failed with status ${status}`);
    this.name = 'LibraryApiError';
    this.endpoint = endpoint;
    this.status = status;
  }
}

/**
 * Shared GET-and-parse-JSON helper, reused by every JSON-returning fetcher in this module
 * (this task's two read fetchers, and later tasks' detail/list fetchers). Non-ok response →
 * throws `LibraryApiError`; `SessionExpiredError` from `authFetch` propagates unchanged.
 */
async function getJson<T>(endpoint: string): Promise<T> {
  const response = await authFetch(
    endpoint,
    {},
    { sessionExpiryStatuses: SESSION_EXPIRY_STATUSES }
  );

  if (!response.ok) {
    throw new LibraryApiError(endpoint, response.status);
  }

  return (await response.json()) as T;
}

/**
 * Shared `application/x-www-form-urlencoded` POST helper for every mutation this feature makes
 * (data-model.md "Request bodies produced"). `fields` accepts both scalar and array values;
 * `undefined` entries are skipped (optional fields), and array values (e.g. `tags`,
 * `permissionLevel`) are sent as REPEATED keys via `URLSearchParams.append` per element — never
 * comma-joined or JSON-encoded (quirk 3). Success is a `NoData` (`text/plain`) response (quirk
 * 4): this resolves it via `parseNoData`, never `.json()`. Non-ok response → throws
 * `LibraryApiError`.
 *
 * Exported (unlike the private `getJson`) because no mutation fetcher in T008 called it yet;
 * `updateGraph` (T039, below) is its first consumer in this file. T049's folder + team
 * mutation fetchers (`updateFolder`, `deleteFolder`'s sibling `addGraphToFolder`,
 * `addTeamToFolder`, …) are further consumers. Body encoding is shared with `formPostJson`
 * (below) via `buildFormBody`.
 */
export async function formPost(
  endpoint: string,
  fields: Record<string, string | string[] | undefined>
): Promise<void> {
  const response = await authFetch(
    endpoint,
    {
      method: 'POST',
      headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
      body: buildFormBody(fields).toString()
    },
    { sessionExpiryStatuses: SESSION_EXPIRY_STATUSES }
  );

  if (!response.ok) {
    throw new LibraryApiError(endpoint, response.status);
  }

  await parseNoData(response);
}

/**
 * Builds the `URLSearchParams` body shared by `formPost` and `formPostJson` — factored out so
 * the two only differ in how they read the response (`NoData` vs. a JSON body), never in how
 * the request body is encoded. `undefined` entries are skipped (optional fields); array values
 * are appended as REPEATED keys per element (quirk 3), never comma-joined or JSON-encoded.
 */
function buildFormBody(
  fields: Record<string, string | string[] | undefined>
): URLSearchParams {
  const body = new URLSearchParams();

  for (const [key, value] of Object.entries(fields)) {
    if (value === undefined) {
      continue;
    }

    if (Array.isArray(value)) {
      for (const entry of value) {
        body.append(key, entry);
      }
    } else {
      body.append(key, value);
    }
  }

  return body;
}

/**
 * Shared `application/x-www-form-urlencoded` POST helper for the one mutation in this feature
 * whose success response carries a JSON body instead of `NoData` — `createFolder` (op 2, which
 * returns the created `Folder`). Same field-encoding rules as `formPost` (`buildFormBody`);
 * unlike `formPost`, the response is parsed via `response.json()`, never `parseNoData`. Non-ok
 * response → throws `LibraryApiError`.
 */
async function formPostJson<T>(
  endpoint: string,
  fields: Record<string, string | string[] | undefined>
): Promise<T> {
  const response = await authFetch(
    endpoint,
    {
      method: 'POST',
      headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
      body: buildFormBody(fields).toString()
    },
    { sessionExpiryStatuses: SESSION_EXPIRY_STATUSES }
  );

  if (!response.ok) {
    throw new LibraryApiError(endpoint, response.status);
  }

  return (await response.json()) as T;
}

/**
 * Shared DELETE helper for every deletion/removal mutation this feature makes. Success is a
 * `NoData` (`text/plain`) response (quirk 4), resolved via `parseNoData`. Non-ok response →
 * throws `LibraryApiError`.
 *
 * Exported for the same reason as `formPost`; `deleteGraph` (T039, below) is its first
 * consumer in this file.
 */
export async function del(endpoint: string): Promise<void> {
  const response = await authFetch(
    endpoint,
    { method: 'DELETE' },
    { sessionExpiryStatuses: SESSION_EXPIRY_STATUSES }
  );

  if (!response.ok) {
    throw new LibraryApiError(endpoint, response.status);
  }

  await parseNoData(response);
}

/**
 * Shared GET-blob helper, for the Bearer-guarded binary source-file download (op 17, D-008,
 * quirk 8) — a raw `window.open(url)` would 401 since the app carries no auth cookie. Non-ok
 * response → throws `LibraryApiError`.
 *
 * Exported for the same reason as `formPost`; `fetchSourceFileBlob` (T039, below) is its
 * first consumer in this file.
 */
export async function fetchBlob(endpoint: string): Promise<Blob> {
  const response = await authFetch(
    endpoint,
    {},
    { sessionExpiryStatuses: SESSION_EXPIRY_STATUSES }
  );

  if (!response.ok) {
    throw new LibraryApiError(endpoint, response.status);
  }

  return await response.blob();
}

/**
 * GET /api/workspace/{workspaceId}/folders (op 1) — the folder tree + the current member's raw
 * per-folder permissions (FR-001/FR-002). Each wire `FolderWithPermissions` 2-tuple is parsed
 * through `parseFolderTuple`, so every entry is a `[ParsedFolder, PermissionLevel[]]` pair with
 * normalized ids. Non-ok response → throws `LibraryApiError`. A malformed `Id` on any entry
 * throws `MalformedIdError` (propagates unchanged — never caught here, same posture as
 * `src/lib/shell/api/index.ts`).
 */
export async function getFolders(
  workspaceId: string
): Promise<[ParsedFolder, PermissionLevel[]][]> {
  const raw = await getJson<unknown[]>(
    `/api/workspace/${encodeURIComponent(workspaceId)}/folders`
  );

  return raw.map((entry) => parseFolderTuple(entry));
}

/**
 * GET /api/workspace/{workspaceId}/graphs (op 6) — the read-path source of truth for the
 * document list: every accessible document with its folder-assignment set (D-001), which also
 * powers per-folder counts and the All/Unassigned special views. Each wire `GraphWithFolders`
 * envelope is parsed through `parseGraphWithFolders` into a `LibraryDocument`. Non-ok response →
 * throws `LibraryApiError`. A malformed `Id` on any entry throws `MalformedIdError` (propagates
 * unchanged — never caught here).
 */
export async function getWorkspaceGraphs(
  workspaceId: string
): Promise<LibraryDocument[]> {
  const raw = await getJson<unknown[]>(
    `/api/workspace/${encodeURIComponent(workspaceId)}/graphs`
  );

  return raw.map((entry) => parseGraphWithFolders(entry));
}

// ---------------------------------------------------------------------------
// US3 (T039): document-detail read/edit/delete/view fetchers.
// ---------------------------------------------------------------------------

/**
 * GET /api/graphs/{graphId} (op 12) — a document's metadata refresh path (FR-009), used
 * secondarily to `getWorkspaceGraphs` (op 6), which stays the read-path source of truth
 * (D-001). Non-ok response → throws `LibraryApiError`. A malformed `Id` on the response
 * throws `MalformedIdError` (propagates unchanged).
 *
 * The wire response is a BARE `GraphWithRole` (the `Graph` fields plus `role` directly at the
 * top level) — NOT the `{graph, folders}` `GraphWithFolders` envelope `parseGraphWithFolders`
 * expects. Reused anyway (the T036 live test established this pattern) by wrapping the raw
 * response as a synthetic `{ graph: raw, folders: [] }` envelope: `parseGraphWithFolders` only
 * ever reads `envelope.graph.*` for every field except `folderIds`, so this yields the exact
 * same id/name/description/owner/tags/created/lastEdit/role mapping a real envelope would.
 *
 * CAVEAT: the resulting `folderIds` is always `[]` — a synthetic placeholder, NEVER real
 * folder membership (op 12 doesn't carry a document's folder assignments at all). Do not treat
 * it as authoritative; the workspace-graphs snapshot (`getWorkspaceGraphs`, op 6) is the
 * authoritative source for `folderIds`, and `getGraphFolders` (op 15, below) is the
 * authoritative per-document membership refetch when one is needed standalone.
 */
export async function getGraph(graphId: string): Promise<LibraryDocument> {
  const raw = await getJson<unknown>(
    `/api/graphs/${encodeURIComponent(graphId)}`
  );

  return parseGraphWithFolders({ graph: raw, folders: [] });
}

/**
 * GET /api/graphs/{graphId}/files (op 16) — a document's attachments, the input to
 * `resolveSourceFile` (`./source-file.ts`, D-008) for the "Open document" affordance
 * (FR-023). Each wire `FileInfo` entry is parsed through `parseFileInfo` (`./parse.ts`):
 * `lastModified` stays epoch-millis (quirk 6), and an absent/`null` wire `contentType`
 * normalizes to `null` (the just-reconciled optional-`contentType` contract). Non-ok response
 * → throws `LibraryApiError`.
 */
export async function getGraphFiles(graphId: string): Promise<DocumentFile[]> {
  const raw = await getJson<unknown[]>(
    `/api/graphs/${encodeURIComponent(graphId)}/files`
  );

  return parseFiles(raw);
}

/**
 * GET /api/graphs/{graphId}/folders (op 15) — a document's current folder memberships, used
 * as a secondary/verification refetch for the detail panel (the workspace-graphs snapshot,
 * `getWorkspaceGraphs`, op 6, is the primary source powering the list/tree views — D-001).
 * Non-ok response → throws `LibraryApiError`. A malformed `Id` on any entry throws
 * `MalformedIdError` (propagates unchanged).
 *
 * The wire response is a BARE `Folder[]` — NOT `FolderWithPermissions` 2-tuples. Reused anyway
 * (the T036 live test established this pattern) by wrapping each raw `Folder` as a synthetic
 * `[folder, []]` tuple before calling `parseFolderTuple`, which reads tuple element `[0]` for
 * every field it returns; the synthetic empty-levels element `[1]` is discarded here (this
 * endpoint carries no permission data — permissions are folder-tuple-only, quirk 1/2).
 */
export async function getGraphFolders(
  graphId: string
): Promise<ParsedFolder[]> {
  const raw = await getJson<unknown[]>(
    `/api/graphs/${encodeURIComponent(graphId)}/folders`
  );

  return raw.map((entry) => parseFolderTuple([entry, []])[0]);
}

/**
 * POST /api/graphs/{graphId} (op 13) — edit a document's metadata (metadata-editor only).
 * Form-encoded via `formPost`; `tags` (when provided)
 * is sent as REPEATED form keys (quirk 3), never comma-joined. `updateGraph` has no documented
 * partial-update semantics (D-009), so callers should send the FULL editable field set they
 * hold, not a sparse diff — every field here stays optional only so this fetcher itself
 * doesn't presume a specific caller shape. Success is `NoData` (quirk 4). Non-ok response →
 * throws `LibraryApiError`.
 */
export async function updateGraph(
  graphId: string,
  patch: { name?: string; comment?: string; tags?: string[] }
): Promise<void> {
  await formPost(`/api/graphs/${encodeURIComponent(graphId)}`, {
    name: patch.name,
    comment: patch.comment,
    tags: patch.tags
  });
}

/**
 * DELETE /api/graphs/{graphId} (op 14) — delete a document (metadata-editor only), behind the
 * caller's danger confirmation (D-013). Success is `NoData` (quirk 4). Non-ok response → throws
 * `LibraryApiError`, which the caller surfaces truthfully (D-010) rather than treated as
 * success.
 */
export async function deleteGraph(graphId: string): Promise<void> {
  await del(`/api/graphs/${encodeURIComponent(graphId)}`);
}

/**
 * GET /api/graphs/{graphId}/files/{fileName} (op 17) — fetches a document's source-file
 * CONTENT as a `Blob` via the shared `fetchBlob` helper (Bearer-guarded binary, quirk 8):
 * a bare `window.open(url)` would 401 since the app authenticates with a localStorage Bearer
 * token, never a cookie. `filePath` is the `DocumentFile.path` returned by `getGraphFiles`
 * (typically the value `resolveSourceFile` picked); it is `encodeURIComponent`-escaped as the
 * `{fileName}` path segment. Non-ok response → throws `LibraryApiError`.
 */
export async function fetchSourceFileBlob(
  graphId: string,
  filePath: string
): Promise<Blob> {
  return fetchBlob(
    `/api/graphs/${encodeURIComponent(graphId)}/files/${encodeURIComponent(filePath)}`
  );
}

/**
 * Completes an ALREADY-OPENED browser tab into the document's source file (op 17, D-008,
 * quirk 8): fetches the file as a `Blob` (`fetchSourceFileBlob`) and points `tab.location`
 * at a `createObjectURL` URL for it, so the browser's native `Content-Type` handling decides
 * inline-render vs download.
 *
 * POPUP-BLOCKER CONTRACT (D-008, load-bearing — read before calling): most browsers only
 * allow `window.open` to succeed as a DIRECT, SYNCHRONOUS result of a user gesture (e.g. a
 * click handler). An async function's post-`await` continuation runs on a microtask AFTER the
 * gesture completed, so `window.open` called there is popup-blocked. This helper therefore
 * NEVER calls `window.open` itself — the CALLER must open the tab synchronously at the click
 * handler (e.g. `const tab = window.open('about:blank')`) and pass the resulting handle in
 * here as `tab`; only the (already-permitted) `tab.location` assignment happens after the
 * `await`. `openInNewTab` is the single reuse point for this sequencing so every call site
 * (T040's context orchestration, and any future one) gets it right by construction rather than
 * re-deriving the synchronous-open requirement each time.
 *
 * The `null`-tab behaviour, the close-and-rethrow on a failed fetch, and the object-URL
 * revocation timing all live in the shared helper `$lib/shell/api/new-tab`'s `fillTab` — read
 * that file's header for the full rules. This function is now a thin wrapper that supplies
 * this feature's own blob loader; its signature is deliberately unchanged so every call site
 * and test stays untouched.
 */
export async function openInNewTab(
  tab: Window | null,
  graphId: string,
  filePath: string
): Promise<void> {
  await fillTab(tab, () => fetchSourceFileBlob(graphId, filePath));
}

// ---------------------------------------------------------------------------
// US4 (T049): folder CRUD, folder<->document assignment, and folder-team
// assignment fetchers (FR-012–FR-019).
// ---------------------------------------------------------------------------

/**
 * POST /api/workspace/{workspaceId}/folders (op 2) — create a folder (FR-012, owner/admin
 * gating is the caller's concern — this fetcher performs no gating). `name` is
 * `Name` (1–50, backend-enforced); `parent` (a folder id), when provided, nests
 * the new folder under it — omitted means "create at the workspace root".
 *
 * Unlike every other mutation in this feature, this endpoint's 200 response carries the
 * created `Folder` as a JSON body, NOT `NoData` — so this uses `formPostJson`, never
 * `formPost`. The response is a BARE `Folder` object (no permission tuple wrapper, since the
 * creator trivially has full rights on what they just created): parsed by wrapping it as a
 * synthetic `[folder, []]` tuple before calling `parseFolderTuple`, the same bare-`Folder`
 * reuse pattern `getGraphFolders` (op 15, above) already established — element `[0]` drives
 * every returned field, the synthetic empty-levels element `[1]` is discarded (unused, since
 * the caller already knows it just created this folder). Non-ok response → throws
 * `LibraryApiError`. A malformed `Id` on the response throws `MalformedIdError`.
 */
export async function createFolder(
  workspaceId: string,
  fields: { name: string; parent?: string }
): Promise<ParsedFolder> {
  const raw = await formPostJson<unknown>(
    `/api/workspace/${encodeURIComponent(workspaceId)}/folders`,
    { name: fields.name, parent: fields.parent }
  );

  return parseFolderTuple([raw, []])[0];
}

/**
 * POST /api/workspace/{workspaceId}/folders/{folderId} (op 4) — rename and/or nest/move a
 * folder (FR-012/FR-013). Both fields are optional and sent independently: an OMITTED
 * (`undefined`) `parent` leaves the current nesting untouched, while an EXPLICIT empty string
 * (`parent: ''`) moves the folder to the workspace root (quirk 2) — callers that intend a
 * root-move MUST pass `parent: ''` explicitly, never rely on `undefined` to mean "root" (it
 * means "no change"). `formPost`'s field encoding already sends an explicit `''` as a literal
 * empty value (only `undefined` entries are skipped), so this fetcher requires no extra
 * handling beyond passing the caller's `patch` straight through. Success is `NoData` (quirk 4).
 * Non-ok response → throws `LibraryApiError`.
 */
export async function updateFolder(
  workspaceId: string,
  folderId: string,
  patch: { name?: string; parent?: string }
): Promise<void> {
  await formPost(
    `/api/workspace/${encodeURIComponent(workspaceId)}/folders/${encodeURIComponent(folderId)}`,
    { name: patch.name, parent: patch.parent }
  );
}

/**
 * DELETE /api/workspace/{workspaceId}/folders/{folderId} (op 5) — delete a folder (FR-012,
 * behind the caller's inline confirm — data-model.md/contracts note the deleted folder's
 * documents are NOT deleted, they become folder-less ⇒ Unassigned). Success is `NoData`
 * (quirk 4). Non-ok response → throws `LibraryApiError`.
 */
export async function deleteFolder(
  workspaceId: string,
  folderId: string
): Promise<void> {
  await del(
    `/api/workspace/${encodeURIComponent(workspaceId)}/folders/${encodeURIComponent(folderId)}`
  );
}

/**
 * GET /api/workspace/{workspaceId}/folders/{folderId} (op 3) — a single folder's tuple
 * (`[Folder, PermissionLevel[]]`), used sparingly for a targeted refetch after a mutation
 * rather than always re-fetching the whole tree (`getFolders`, op 1). Parsed through
 * `parseFolderTuple` directly (this endpoint returns the real tuple, unlike `createFolder`'s
 * bare-`Folder` response). Non-ok response → throws `LibraryApiError`. A malformed `Id` on the
 * response throws `MalformedIdError`.
 */
export async function getFolder(
  workspaceId: string,
  folderId: string
): Promise<[ParsedFolder, PermissionLevel[]]> {
  const raw = await getJson<unknown>(
    `/api/workspace/${encodeURIComponent(workspaceId)}/folders/${encodeURIComponent(folderId)}`
  );

  return parseFolderTuple(raw);
}

/**
 * POST /api/workspace/{workspaceId}/folders/{folderId}/graphs (op 7) — add a document to a
 * folder (FR-019, owner/admin or a member with `canAdd`; gating is the caller's concern).
 * `graphId` is form-encoded as the single required `graph` field. Success is `NoData` (quirk
 * 4). Non-ok response → throws `LibraryApiError`.
 */
export async function addGraphToFolder(
  workspaceId: string,
  folderId: string,
  graphId: string
): Promise<void> {
  await formPost(
    `/api/workspace/${encodeURIComponent(workspaceId)}/folders/${encodeURIComponent(folderId)}/graphs`,
    { graph: graphId }
  );
}

/**
 * DELETE /api/workspace/{workspaceId}/folders/{folderId}/graphs/{graphId} (op 8) — remove a
 * document from a folder (FR-018; NEVER deletes the document — a removed document becomes
 * folder-less ⇒ Unassigned, behind the caller's amber, non-danger confirm since this is not a
 * destructive action on the document itself). Success is `NoData` (quirk 4). Non-ok response →
 * throws `LibraryApiError`.
 */
export async function removeGraphFromFolder(
  workspaceId: string,
  folderId: string,
  graphId: string
): Promise<void> {
  await del(
    `/api/workspace/${encodeURIComponent(workspaceId)}/folders/${encodeURIComponent(folderId)}/graphs/${encodeURIComponent(graphId)}`
  );
}

/**
 * GET /api/workspace/{workspaceId}/folders/{folderId}/teams (op 9) — a folder's current team
 * assignments and their levels (FR-014, fetched on Access-panel open). Each wire
 * `TeamWithPermissions` 2-tuple is parsed through `parseTeamWithPermissions`, so every entry is
 * a `[ParsedTeam, PermissionLevel[]]` pair with the raw (pre-closure) levels — pairing this
 * with `deriveFolderCapabilities` (`./permissions.ts`) into a `FolderTeamAssignment` is the
 * caller's (`context.svelte.ts`) job, not this fetcher's (this module stays free of the
 * `$lib/shell` import `permissions.ts` needs). Non-ok response → throws `LibraryApiError`. A
 * malformed `Id` on any entry throws `MalformedIdError`.
 */
export async function getFolderTeams(
  workspaceId: string,
  folderId: string
): Promise<[ParsedTeam, PermissionLevel[]][]> {
  const raw = await getJson<unknown[]>(
    `/api/workspace/${encodeURIComponent(workspaceId)}/folders/${encodeURIComponent(folderId)}/teams`
  );

  return raw.map((entry) => parseTeamWithPermissions(entry));
}

/**
 * POST /api/workspace/{workspaceId}/folders/{folderId}/teams (op 10) — assign a team to a
 * folder at a permission level (FR-014/FR-015, owner/admin; gating is the caller's concern).
 * `team` is form-encoded as the team id; `permissionLevel` is form-encoded as REPEATED keys
 * (quirk 3), one per array entry.
 *
 * **D-012 (resolved live, decisions-log.md T048) — the caller MUST submit the level's FULL
 * IMPLICATION CLOSURE, never just the single selected level.** E.g. selecting "Delete"
 * (`canRemove`) on the Access panel's segmented control means the caller passes
 * `permissionLevel: ['canRead', 'canAdd', 'canRemove']`, not `['canRemove']` alone — pinned
 * live against staging: the backend does NOT derive the implication closure server-side, and
 * submitting only the top level under-grants the lower implied levels (FR-015 violated). This
 * fetcher performs NO closure derivation itself (that stays `./permissions.ts`'s concern, kept
 * out of this leaf-adjacent module); the caller (`context.svelte.ts`) is responsible for
 * passing the already-closed array. Success is `NoData` (quirk 4). Non-ok response → throws
 * `LibraryApiError`.
 */
export async function addTeamToFolder(
  workspaceId: string,
  folderId: string,
  fields: { team: string; permissionLevel: PermissionLevel[] }
): Promise<void> {
  await formPost(
    `/api/workspace/${encodeURIComponent(workspaceId)}/folders/${encodeURIComponent(folderId)}/teams`,
    { team: fields.team, permissionLevel: fields.permissionLevel }
  );
}

/**
 * DELETE /api/workspace/{workspaceId}/folders/{folderId}/teams/{teamId} (op 11) — removes a
 * team's assignment from a folder. Use this when the complete permission selection is empty;
 * the assign endpoint requires at least one permission level.
 */
export async function removeTeamFromFolder(
  workspaceId: string,
  folderId: string,
  teamId: string
): Promise<void> {
  await del(
    `/api/workspace/${encodeURIComponent(workspaceId)}/folders/${encodeURIComponent(folderId)}/teams/${encodeURIComponent(teamId)}`
  );
}

/**
 * GET /api/workspace/{workspaceId}/teams (op 11) — populates the Access-panel's assign-team
 * picker (D-012). Feature 008 (workspace team administration) is NOT implemented on this
 * branch (decisions-log.md "T005–T011"), so this reuses this feature's OWN `parseWorkspaceTeam`
 * leaf parser (`./parse.ts`, T049) rather than a non-existent external one — each wire
 * `TeamWithFolders` entry (`{team, folders}`, quirk 10) is parsed into a `LibraryTeam`,
 * discarding `folders` (not needed for the picker). Non-ok response → throws
 * `LibraryApiError`. A malformed `Id` on any entry throws `MalformedIdError`.
 */
export async function getWorkspaceTeams(
  workspaceId: string
): Promise<LibraryTeam[]> {
  const raw = await getJson<unknown[]>(
    `/api/workspace/${encodeURIComponent(workspaceId)}/teams`
  );

  return raw.map((entry) => parseWorkspaceTeam(entry));
}
