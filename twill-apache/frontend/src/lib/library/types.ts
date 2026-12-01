/**
 * Wire and internal types for the document library & folders feature
 * (009-document-library-folders).
 *
 * Source of truth for the "wire" section: `twill-test/contracts/openapi.yaml` — see
 * `specs/009-document-library-folders/data-model.md` ("Wire shapes consumed"), which this
 * file restates (never redefines). The "internal" section restates
 * data-model.md's "Internal model" — the shapes the feature's leaf parsers
 * (`./parse.ts`) and permission predicates (`./permissions.ts`) produce/consume for the UI.
 *
 * LEAF MODULE — zero imports, by design (mirrors `src/lib/shell/api/id.ts`): pure types,
 * importable from anywhere (including the standalone `tests/live/vitest.config.ts`) without
 * pulling in `$lib`/`$app`. Raw wire id fields (`Folder.id`, `Folder.workspace`,
 * `Graph.id`/`.user`/`.workspace`, `Team.id`/`.workspace`, …) are modeled as `unknown` here —
 * they arrive in any `IdVariant` shape (bare string, `{ name }`, `{ uri }`, or an array of
 * variants) and are normalized to plain strings by `./parse.ts` via `normalizeId`
 * (`src/lib/shell/api/id.ts`). This mirrors the existing wire/internal split in
 * `src/lib/shell/api/types.ts` (wire `WorkspaceWithRole.role` kept as a deliberately loose
 * `string`) — normalization/narrowing is a parser concern, not a type-module concern.
 */

// ---------------------------------------------------------------------------
// Wire types (raw shapes as returned by the backend, pre-normalization)
// ---------------------------------------------------------------------------

/**
 * components.schemas.PermissionLevel — the member's access level on a folder.
 *
 * camelCase enum union (NOT `CAN_*` names). Implication closure
 * `canRemove ⇒ canAdd ⇒ canRead` is applied by `deriveFolderCapabilities`
 * (`./permissions.ts`), never by this type.
 */
export type PermissionLevel = 'canRead' | 'canAdd' | 'canRemove';

/**
 * components.schemas.Folder — a single workspace folder, wire shape.
 *
 * Flat: no `children`, no document count, no permission field — the tree is built
 * client-side from `parent` (data-model.md D-003). `id`/`workspace`/`parent` are raw
 * `IdVariant` values (`unknown`) normalized by `./parse.ts`; `parent` absent or `''` means
 * the folder sits at the workspace root.
 */
export interface Folder {
  id: unknown;
  name: string;
  workspace: unknown;
  parent?: unknown;
}

/**
 * components.schemas.FolderWithPermissions — wire 2-tuple `[Folder, PermissionLevel[]]`
 * (`minItems`/`maxItems`: 2, `prefixItems`). Element `[1]` is the current member's raw
 * (pre-closure) levels on that folder.
 */
export type FolderWithPermissions = [Folder, PermissionLevel[]];

/**
 * components.schemas.Graph — a document, wire shape ("document" is the user-facing name for
 * the backend "graph" entity — see implementation-details.md).
 *
 * `user` is the owner id (an `IdVariant`, NOT a `User` object — data-model.md D-006).
 * `comment` is the wire name for the document description. `created`/`lastEdit` are declared by
 * `twill-test/contracts/openapi.yaml` as `Timestamp` (`type: integer, format: int64`, epoch
 * MILLISECONDS) since bm-docs commit `30ee3ec` — which CORRECTED an earlier, wrong
 * `format: date-time` declaration. Live staging matches the corrected document: 40/40 graphs
 * returned a numeric millisecond `lastEdit` (measured 2026-08-12).
 *
 * The `string` typing below is therefore now NOMINALLY WRONG and is knowingly left alone: it
 * costs nothing at runtime, because `parseGraphWithFolders` (`./parse.ts`) reads these as
 * `unknown` and routes them through the total, unit-detecting `normalizeEpochToMs`
 * (`../shell/api/timestamp`) regardless of which shape arrives — the same defensive posture
 * that absorbed the seconds/ISO/ms churn this field has already been through. Retyping it is a
 * separate, deliberate change (it ripples into every consumer of this interface), not a
 * drive-by. See `docs/agents/timestamps.md` and the T063 thread in
 * `specs/009-document-library-folders/decisions-log.md`.
 */
export interface Graph {
  id: unknown;
  user: unknown;
  workspace: unknown;
  name: string;
  isPrivate: boolean;
  linkSharing: boolean;
  lastEdit: string;
  created: string;
  comment: string;
  tags: string[];
}

/**
 * components.schemas.GraphRole — the current member's effective role on a graph.
 */
export type GraphRole = 'viewer' | 'contentEditor' | 'metadataEditor';

/** components.schemas.GraphWithRole — a `Graph` plus the current member's effective role. */
export type GraphWithRole = Graph & { role: GraphRole };

/**
 * components.schemas.GraphWithFolders — the read-path source of truth for the document list
 * (`GET /workspace/{id}/graphs`, data-model.md D-001). `folders` (raw `IdVariant[]`) drives
 * folder document counts and the All/Unassigned special views.
 */
export interface GraphWithFolders {
  graph: GraphWithRole;
  folders: unknown[];
}

/**
 * components.schemas.FileInfo — one attachment on a document
 * (`GET /graphs/{id}/files`). `lastModified` is **epoch-millis**, not an ISO string; the
 * oldest attachment is treated as the source file (data-model.md D-008).
 */
export interface FileInfo {
  path: string;
  size: number;
  lastModified: number;
  contentType: string | null;
  etag: string;
}

/**
 * components.schemas.Team — a workspace team (reused from feature 008), wire shape.
 * `isPrimary` marks the implicit "Everyone" team. `id`/`workspace` are raw `IdVariant`
 * values (`unknown`) normalized by `./parse.ts`.
 */
export interface Team {
  id: unknown;
  workspace: unknown;
  name: string;
  isPrimary: boolean;
}

/**
 * components.schemas.TeamWithPermissions — wire 2-tuple `[Team, PermissionLevel[]]`: a
 * team's current assignment on a folder (`GET …/folders/{id}/teams`, data-model.md D-012).
 */
export type TeamWithPermissions = [Team, PermissionLevel[]];

/**
 * components.schemas.Error — the envelope returned on every non-200 response. Parsed
 * defensively by `./parse.ts` (`parseError`) since proxy/gateway failures may return a body
 * that doesn't match this shape at all.
 */
export interface Error {
  code: string;
  message: string;
}

// ---------------------------------------------------------------------------
// Internal types (parser outputs — normalized, consumed by the UI)
// ---------------------------------------------------------------------------

/**
 * The current member's implication-closed rights on a folder (data-model.md D-004,
 * FR-015). Produced by `deriveFolderCapabilities` (`./permissions.ts`) from the raw
 * `PermissionLevel[]` (folder tuple element `[1]`). `canRead` is always `true` for any
 * folder present in the tree (the backend returns only accessible folders); `canAdd` implies
 * `canRead`; `canRemove` implies `canAdd` (and transitively `canRead`).
 */
export interface FolderCapabilities {
  canRead: boolean;
  canAdd: boolean;
  canRemove: boolean;
}

/**
 * One real workspace folder as the tree consumes it — the normalized, flat counterpart of
 * the wire `Folder` (produced by `parseFolderTuple` in `./parse.ts`).
 */
export interface LibraryFolder {
  /** Normalized folder id. */
  id: string;
  /** Backend data, rendered verbatim. */
  name: string;
  /** Normalized parent folder id; `null` = workspace root. */
  parentId: string | null;
  /** Implication-closed rights on this folder. */
  permissions: FolderCapabilities;
}

/**
 * A tree row (derived client-side, never parsed directly from the wire): either a pinned
 * special view (`'all'` | `'unassigned'`) or a real folder (data-model.md D-003).
 */
export interface FolderNode {
  kind: 'all' | 'unassigned' | 'folder';
  /** `null` for `'all'`/`'unassigned'`; the folder id for `'folder'`. */
  id: string | null;
  /** Localized label for special views; `folder.name` for real folders. */
  label: string;
  parentId: string | null;
  children: FolderNode[];
  /** Derived document count (data-model.md D-002). */
  documentCount: number;
  /** Present only when `kind === 'folder'`. */
  folder?: LibraryFolder;
}

/**
 * A graph presented as a document — the normalized, UI-facing counterpart of the wire
 * `GraphWithFolders` (produced by `parseGraphWithFolders` in `./parse.ts`).
 */
export interface LibraryDocument {
  /** Normalized graph id. */
  id: string;
  name: string;
  /** = `graph.comment`. */
  description: string;
  /**
   * `graph.created`, normalized to epoch-MILLISECONDS (never the wire's raw unit) via the
   * shared `normalizeEpochToMs` (`../shell/api/timestamp`, T060/T061); `null` when the wire
   * value is absent or unparseable.
   */
  created: number | null;
  /**
   * `graph.lastEdit`, normalized to epoch-MILLISECONDS (never the wire's raw unit) via the
   * shared `normalizeEpochToMs` (`../shell/api/timestamp`, T060/T061); `null` when the wire
   * value is absent or unparseable.
   */
  lastEdit: number | null;
  /** Normalized `graph.user` (data-model.md D-006) — never a `User` object. */
  ownerId: string;
  /** `graph.tags`, verbatim — no dedup, no re-sort, no case-folding (data-model.md D-007). */
  tags: string[];
  /** The member's effective graph role. */
  role: GraphRole;
  /** Normalized `GraphWithFolders.folders` — drives All/Unassigned/folder counts. */
  folderIds: string[];
}

/**
 * Derived, UI-facing classification of a document's real-folder assignments.
 * The wire array remains untouched: duplicate ids are collapsed only for capability
 * evaluation, so a legacy response can never cause the same source to be removed twice.
 */
export type DocumentFolderAssignment =
  | { kind: 'unassigned'; folderIds: [] }
  | { kind: 'assigned'; folderId: string; folderIds: [string] }
  | { kind: 'legacy-multiple'; folderIds: [string, ...string[]] };

/** A truthful result returned by a document membership mutation. */
export interface LibraryMutationOutcome {
  status: 'success' | 'failed' | 'partial';
  errors: LibraryMutationError[];
}

/** One failed step of a document membership mutation. */
export interface LibraryMutationError {
  phase: 'add' | 'remove' | 'rollback' | 'delete';
  folderId?: string;
  message: string;
}

/** Lets a coordinating transaction defer the authoritative document refetch. */
export interface LibraryMutationOptions {
  refetch?: boolean;
}

/**
 * One attachment (`FileInfo`), normalized for source-file resolution
 * (`resolveSourceFile`, data-model.md D-008). Field shapes are unchanged from the wire
 * `FileInfo` — this alias exists to name the internal-model concept distinctly from the wire
 * type.
 */
export interface DocumentFile {
  path: string;
  size: number;
  /** Epoch-millis. */
  lastModified: number;
  contentType: string | null;
  etag: string;
}

/**
 * A workspace team as library UI components consume it (the `FolderAccessPanel` team picker's
 * `teams` prop, `FolderTeamAssignment.team`) — the normalized, flat counterpart of the wire
 * `Team` (produced by `parseTeamWithPermissions`/`parseWorkspaceTeam` in `./parse.ts`, T049).
 * Deliberately carries no `workspace` field (not needed by any consumer here).
 */
export interface LibraryTeam {
  /** Normalized team id. */
  id: string;
  /** Backend data, rendered verbatim. */
  name: string;
  /** Marks the implicit "Everyone" team. */
  isPrimary: boolean;
}

/**
 * A team currently assigned to a folder, with its implication-closed levels
 * (data-model.md D-012) — the normalized counterpart of the wire `TeamWithPermissions`.
 */
export interface FolderTeamAssignment {
  team: LibraryTeam;
  permissions: FolderCapabilities;
}
