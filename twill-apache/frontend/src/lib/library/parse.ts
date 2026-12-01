/**
 * Wire-to-internal parsers for the document library & folders feature
 * (009-document-library-folders) — normative behavior in
 * specs/009-document-library-folders/contracts/backend-usage.md ("Wire quirks the
 * implementation MUST honor", quirks 1-9) and specs/009-document-library-folders/data-model.md
 * ("Wire shapes consumed", "Internal model").
 *
 * LEAF MODULE — imports ONLY `./types`, `../shell/api/id`, and `../shell/api/timestamp` (mirrors
 * `src/lib/shell/api/parse.ts`, decisions-log.md "Parsers live in a leaf module"): this file
 * must be importable from the standalone `tests/live/vitest.config.ts` (no SvelteKit runtime,
 * no `$lib`/`$app` resolution) — `../shell/api/timestamp` (T061) is itself a zero-`$lib`/`$app`
 * leaf, mirroring `../shell/api/id`'s own precedent, so this constraint holds unchanged. Do not
 * add any import here beyond those three, even type-only.
 */

import { MalformedIdError, normalizeId } from '../shell/api/id';
import { normalizeEpochToMs } from '../shell/api/timestamp';
import type {
  DocumentFile,
  GraphRole,
  LibraryDocument,
  PermissionLevel
} from './types';

/**
 * The normalized, flat counterpart of the wire `Folder` — produced by `parseFolderTuple`.
 * `parentId` is `null` when the wire `parent` is absent or `''` (workspace root, quirk 2).
 */
export interface ParsedFolder {
  id: string;
  name: string;
  workspaceId: string;
  parentId: string | null;
}

/**
 * Parses a raw `FolderWithPermissions` wire 2-tuple (`[Folder, PermissionLevel[]]`, quirk 1)
 * into a `[ParsedFolder, PermissionLevel[]]` pair.
 *
 * Reads POSITIONAL tuple elements only — `raw[0]` is the folder, `raw[1]` is the member's raw
 * (pre-closure) levels — never `.folder`/`.permissions` keys (there are none on the wire).
 * `folder.id`/`folder.workspace`/`folder.parent` are `Id`-bearing fields normalized via
 * `normalizeId` (quirk 5); `folder.parent` absent or `''` maps to `parentId: null` (quirk 2), a
 * non-empty malformed `parent` still throws loudly. The levels array is returned verbatim
 * (duplicates/order preserved) — implication closure is `./permissions.ts`'s concern, not this
 * one.
 *
 * @throws {MalformedIdError} when the folder element is not a plain object, or any of its
 *   `Id`-bearing fields cannot be normalized.
 * @throws {Error} when `raw` is not a well-formed 2-element tuple, or element `[1]` is not an
 *   array.
 */
export function parseFolderTuple(
  raw: unknown
): [ParsedFolder, PermissionLevel[]] {
  if (!Array.isArray(raw) || raw.length !== 2) {
    throw new Error(
      `Expected a [Folder, PermissionLevel[]] 2-tuple, got: ${describeShape(raw)}`
    );
  }

  const [rawFolder, rawLevels] = raw;

  if (
    typeof rawFolder !== 'object' ||
    rawFolder === null ||
    Array.isArray(rawFolder)
  ) {
    throw new MalformedIdError('folder', rawFolder);
  }

  if (!Array.isArray(rawLevels)) {
    throw new Error(
      `Expected PermissionLevel[] at tuple element [1], got: ${describeShape(rawLevels)}`
    );
  }

  const value = rawFolder as Record<string, unknown>;
  const rawParent = value.parent;
  const parentId =
    rawParent === undefined || rawParent === ''
      ? null
      : normalizeId(rawParent, 'folder.parent');

  const folder: ParsedFolder = {
    id: normalizeId(value.id, 'folder.id'),
    name: String(value.name),
    workspaceId: normalizeId(value.workspace, 'folder.workspace'),
    parentId
  };

  return [folder, rawLevels as PermissionLevel[]];
}

/**
 * Parses a raw `GraphWithFolders` wire envelope into the internal `LibraryDocument` shape
 * (quirk 6): `graph.id`→id, `graph.name`→name, `graph.comment`→description (NOT `comment`),
 * `graph.user`→ownerId (a normalized id string, never a `User` object — data-model.md D-006),
 * `graph.tags`→tags (verbatim — data-model.md D-007), `graph.created`/`graph.lastEdit`→epoch-
 * MILLISECONDS via the shared `normalizeEpochToMs` (`../shell/api/timestamp`, T060/T061) —
 * observed live to arrive as epoch SECONDS (occasionally a stale ISO-8601 string, or already
 * milliseconds), never reliably the ISO date-time string the nominal wire `Graph` type still
 * declares; an absent or unparseable value normalizes to `null` rather than throwing —
 * `graph.role`→role, and the envelope's `folders: Id[]`→folderIds, each entry normalized.
 *
 * @throws {MalformedIdError} when the envelope/`graph` is not a plain object, or any
 *   `Id`-bearing field (`graph.id`, `graph.user`, any entry of `folders`) cannot be normalized
 *   (quirk 5).
 */
export function parseGraphWithFolders(raw: unknown): LibraryDocument {
  if (typeof raw !== 'object' || raw === null || Array.isArray(raw)) {
    throw new MalformedIdError('graphWithFolders', raw);
  }

  const envelope = raw as Record<string, unknown>;
  const rawGraph = envelope.graph;

  if (
    typeof rawGraph !== 'object' ||
    rawGraph === null ||
    Array.isArray(rawGraph)
  ) {
    throw new MalformedIdError('graphWithFolders.graph', rawGraph);
  }

  const graph = rawGraph as Record<string, unknown>;
  const rawFolders = envelope.folders;

  if (!Array.isArray(rawFolders)) {
    throw new Error(
      `Expected an array at "graphWithFolders.folders", got: ${describeShape(rawFolders)}`
    );
  }

  return {
    id: normalizeId(graph.id, 'graph.id'),
    name: String(graph.name),
    description: String(graph.comment),
    created: normalizeEpochToMs(graph.created),
    lastEdit: normalizeEpochToMs(graph.lastEdit),
    ownerId: normalizeId(graph.user, 'graph.user'),
    tags: (graph.tags ?? []) as string[],
    role: graph.role as GraphRole,
    folderIds: rawFolders.map((entry, index) =>
      normalizeId(entry, `graphWithFolders.folders[${index}]`)
    )
  };
}

/**
 * Parses a raw `FileInfo` wire entry (`GET /graphs/{graphId}/files`, op 16) into a
 * `DocumentFile`. `path`/`size`/`etag` pass through verbatim; `lastModified` is
 * contractually **epoch-millis** (quirk 6, data-model.md D-008), but a stale/exceptional
 * attachment can arrive off the wire as epoch SECONDS instead — so this defensively routes
 * it through the shared `normalizeEpochToMs` (`../shell/api/timestamp`, T061) rather than
 * passing it through verbatim, mirroring `parseGraphWithFolders`'s T060 fix for
 * `graph.created`/`graph.lastEdit` (`docs/agents/timestamps.md`). Left unnormalized, a
 * seconds-valued attachment (~1000x smaller than any real ms value) would numerically win
 * `resolveSourceFile`'s oldest-`lastModified` scan against genuinely-older ms-valued
 * siblings. `DocumentFile.lastModified` stays a plain `number` (never `null`, unlike
 * `LibraryDocument.created`/`.lastEdit`): when `normalizeEpochToMs` cannot derive a
 * timestamp (non-finite/garbage input, returning `null`), this falls back to the
 * pre-existing `Number(value.lastModified)` coercion — unchanged edge behavior from before
 * this fix. `contentType` is OPTIONAL on the wire (the field may be entirely absent, not
 * just `null`) — both an absent and a `null` `contentType` normalize to `null` here, never
 * to `undefined` or `''`, so every consumer (`DocumentFile.contentType`) only ever sees a
 * string or `null`.
 *
 * No `Id`-bearing fields on `FileInfo` — no `MalformedIdError` path here (contrast
 * `parseFolderTuple`/`parseGraphWithFolders`).
 *
 * @throws {Error} when `raw` is not a plain object.
 */
export function parseFileInfo(raw: unknown): DocumentFile {
  if (typeof raw !== 'object' || raw === null || Array.isArray(raw)) {
    throw new Error(`Expected a FileInfo object, got: ${describeShape(raw)}`);
  }

  const value = raw as Record<string, unknown>;

  return {
    path: String(value.path),
    size: Number(value.size),
    lastModified:
      normalizeEpochToMs(value.lastModified) ?? Number(value.lastModified),
    contentType:
      value.contentType === undefined || value.contentType === null
        ? null
        : String(value.contentType),
    etag: String(value.etag)
  };
}

/**
 * Parses a raw `FileInfo` wire array into `DocumentFile[]` — the array-level counterpart of
 * `parseFileInfo`, mirroring the `raw.map(parseXxx)` call-site pattern every other list
 * fetcher in `./api.ts` already uses (`getFolders`/`getWorkspaceGraphs`).
 *
 * @throws {Error} when `raw` is not an array, or any entry is not a plain `FileInfo` object.
 */
export function parseFiles(raw: unknown): DocumentFile[] {
  if (!Array.isArray(raw)) {
    throw new Error(`Expected a FileInfo[] array, got: ${describeShape(raw)}`);
  }

  return raw.map((entry) => parseFileInfo(entry));
}

/**
 * Parsed, defensive counterpart of the wire `Error` envelope (`{code, message}`) returned on
 * every non-200 response (quirk 9). Both fields are optional because a proxy/gateway failure
 * may return a body that doesn't match this shape at all.
 */
export interface ParsedError {
  code?: string;
  message?: string;
}

/**
 * Parses a raw error-response body into `ParsedError` — defensively, per quirk 9. NEVER
 * throws: an absent, non-object, or otherwise malformed body (proxy/gateway failure) yields
 * `{code: undefined, message: undefined}` rather than surfacing a secondary parse error.
 */
export function parseError(raw: unknown): ParsedError {
  if (typeof raw !== 'object' || raw === null || Array.isArray(raw)) {
    return { code: undefined, message: undefined };
  }

  const value = raw as Record<string, unknown>;

  return {
    code: typeof value.code === 'string' ? value.code : undefined,
    message: typeof value.message === 'string' ? value.message : undefined
  };
}

/**
 * Guards a `NoData` (`text/plain`, empty-body) mutation-success response (quirk 4): every
 * mutation success (ops 4,5,7,8,10,13,14) has no JSON body, so this reads `response.text()`
 * and discards it — it must NEVER call `response.json()` (which would throw on an empty body).
 */
export async function parseNoData(response: Response): Promise<void> {
  await response.text();
}

// ---------------------------------------------------------------------------
// US4 (T049): team parsers — `GET .../folders/{id}/teams` (op 9) and
// `GET /workspace/{id}/teams` (op 11).
// ---------------------------------------------------------------------------

/**
 * The normalized, flat counterpart of the wire `Team` — produced by
 * `parseTeamWithPermissions`/`parseWorkspaceTeam`. Deliberately carries no `workspace` field
 * (not needed by the Access-panel team picker or `FolderTeamAssignment.team`, `./types.ts`).
 */
export interface ParsedTeam {
  id: string;
  name: string;
  isPrimary: boolean;
}

/**
 * Parses a raw `TeamWithPermissions` wire 2-tuple (`[Team, PermissionLevel[]]`, quirk 1,
 * `GET .../folders/{folderId}/teams`, op 9) into a `[ParsedTeam, PermissionLevel[]]` pair.
 *
 * Mirrors `parseFolderTuple` exactly: reads POSITIONAL tuple elements only — `raw[0]` is the
 * team, `raw[1]` is the team's raw (pre-closure) levels — never `.team`/`.permissions` keys
 * (there are none on the wire). `team.id` is normalized via `normalizeId` (quirk 5);
 * `team.workspace` is intentionally DROPPED (not part of `ParsedTeam`). The levels array is
 * returned VERBATIM (duplicates/order preserved) — implication closure into
 * `FolderCapabilities` is `./permissions.ts`'s (`deriveFolderCapabilities`) concern, never this
 * parser's: this leaf module may import only `./types`/`../shell/api/id`, so the non-leaf
 * caller (`context.svelte.ts`) closes the levels itself when pairing this tuple into a
 * `FolderTeamAssignment`.
 *
 * @throws {MalformedIdError} when the team element is not a plain object, or `team.id` cannot
 *   be normalized.
 * @throws {Error} when `raw` is not a well-formed 2-element tuple, or element `[1]` is not an
 *   array.
 */
export function parseTeamWithPermissions(
  raw: unknown
): [ParsedTeam, PermissionLevel[]] {
  if (!Array.isArray(raw) || raw.length !== 2) {
    throw new Error(
      `Expected a [Team, PermissionLevel[]] 2-tuple, got: ${describeShape(raw)}`
    );
  }

  const [rawTeam, rawLevels] = raw;

  if (
    typeof rawTeam !== 'object' ||
    rawTeam === null ||
    Array.isArray(rawTeam)
  ) {
    throw new MalformedIdError('team', rawTeam);
  }

  if (!Array.isArray(rawLevels)) {
    throw new Error(
      `Expected PermissionLevel[] at tuple element [1], got: ${describeShape(rawLevels)}`
    );
  }

  const value = rawTeam as Record<string, unknown>;

  const team: ParsedTeam = {
    id: normalizeId(value.id, 'team.id'),
    name: String(value.name),
    isPrimary: Boolean(value.isPrimary)
  };

  return [team, rawLevels as PermissionLevel[]];
}

/**
 * Parses one entry of the `GET /workspace/{workspaceId}/teams` response (op 11,
 * `TeamWithFolders[]`, quirk 10) into a `ParsedTeam`.
 *
 * Unlike `TeamWithPermissions` (a positional tuple), this endpoint NESTS the team as
 * `{ team: Team, folders: ... }` per entry — extracts `entry.team` (same normalization as
 * `parseTeamWithPermissions`) and discards `folders` (not needed for the assign-team picker,
 * which only wants id/name/isPrimary). A bare, non-nested `Team` shape is NOT tolerated as a
 * fallback — it throws, so a wire-shape mismatch fails loudly rather than silently parsing the
 * wrong field set.
 *
 * @throws {MalformedIdError} when the envelope or `entry.team` is not a plain object, or
 *   `team.id` cannot be normalized.
 */
export function parseWorkspaceTeam(raw: unknown): ParsedTeam {
  if (typeof raw !== 'object' || raw === null || Array.isArray(raw)) {
    throw new MalformedIdError('workspaceTeam', raw);
  }

  const envelope = raw as Record<string, unknown>;
  const rawTeam = envelope.team;

  if (
    typeof rawTeam !== 'object' ||
    rawTeam === null ||
    Array.isArray(rawTeam)
  ) {
    throw new MalformedIdError('workspaceTeam.team', rawTeam);
  }

  const value = rawTeam as Record<string, unknown>;

  return {
    id: normalizeId(value.id, 'team.id'),
    name: String(value.name),
    isPrimary: Boolean(value.isPrimary)
  };
}

/** Bounded, safe description of an unexpected shape for a thrown structural-violation message. */
function describeShape(value: unknown): string {
  if (Array.isArray(value)) {
    return `array(length=${value.length})`;
  }

  return typeof value;
}
