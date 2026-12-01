/**
 * Capability derivation and offered-action predicates for the document library & folders
 * feature (009-document-library-folders). Pure functions only — no fetches, no state.
 *
 * Source of truth: `specs/009-document-library-folders/data-model.md` ("Capability
 * derivation") and `research.md` D-004/D-005. `canManageWorkspace` (the single gating source
 * for workspace management, reused unmodified from `src/lib/shell/roles/`) combines with
 * folder-level `PermissionLevel`s and per-document signals (`role`, `ownerId`) to decide
 * which actions this feature offers.
 *
 * LEAF-ish module: the only non-local import is `canManageWorkspace` from `$lib/shell` (not
 * consumed by the live tier, so this is fine — see T007 dispatch notes).
 */

import { canManageWorkspace } from '$lib/shell';

import type {
  DocumentFolderAssignment,
  FolderCapabilities,
  LibraryDocument,
  LibraryFolder,
  PermissionLevel
} from './types';

/**
 * Classifies a wire-preserved folder-id array without modifying it. Duplicate ids
 * represent one source for move permission and mutation purposes.
 */
export function classifyDocumentAssignment(
  folderIds: readonly string[]
): DocumentFolderAssignment {
  const uniqueFolderIds = [...new Set(folderIds)];

  if (uniqueFolderIds.length === 0) {
    return { kind: 'unassigned', folderIds: [] };
  }

  if (uniqueFolderIds.length === 1) {
    return {
      kind: 'assigned',
      folderId: uniqueFolderIds[0],
      folderIds: [uniqueFolderIds[0]]
    };
  }

  return {
    kind: 'legacy-multiple',
    folderIds: uniqueFolderIds as [string, ...string[]]
  };
}

/**
 * Closes a folder's raw, member-scoped `PermissionLevel[]` (wire tuple element `[1]`) under
 * the implication rule `canRemove ⇒ canAdd ⇒ canRead` (data-model.md D-004, FR-015).
 *
 * Pure and order/duplicate-insensitive: `['canRead', 'canRemove']` and `['canRemove']` close
 * to the same result. An empty array closes to all-`false` — this function does NOT apply the
 * "folder present in tree ⇒ canRead" tree/context rule; that is the caller's (tree-building)
 * responsibility, not this closure's.
 */
export function deriveFolderCapabilities(
  levels: PermissionLevel[]
): FolderCapabilities {
  const has = (level: PermissionLevel) => levels.includes(level);
  const canRemove = has('canRemove');
  const canAdd = canRemove || has('canAdd');
  const canRead = canAdd || has('canRead');

  return { canRead, canAdd, canRemove };
}

/**
 * Whether the current member owns `doc` (data-model.md D-005/D-006). Strict string equality —
 * both `doc.ownerId` and `currentUserId` are expected to already be normalized (e.g. via
 * `normalizeId` in `./parse.ts`); this function performs no further normalization or
 * case-folding.
 */
export function isOwner(doc: LibraryDocument, currentUserId: string): boolean {
  return doc.ownerId === currentUserId;
}

/**
 * Offered action: add a document to `folder` (FR-019). True for a workspace manager
 * (owner/admin, via `canManageWorkspace`) regardless of folder-level rights, or for any
 * member whose implication-closed folder capabilities include `canAdd`.
 */
export function canAddToFolder(
  folder: FolderCapabilities,
  role: string
): boolean {
  return canManageWorkspace(role) || folder.canAdd;
}

/**
 * Offered action: remove `doc` from `folder` (FR-018/FR-019). True when the current member
 * owns the document, when the folder's implication-closed capabilities include `canRemove`,
 * or for a workspace manager (owner/admin) — any one of the three suffices.
 */
export function canRemoveFromFolder(
  doc: LibraryDocument,
  folder: FolderCapabilities,
  role: string,
  currentUserId: string
): boolean {
  return (
    isOwner(doc, currentUserId) || folder.canRemove || canManageWorkspace(role)
  );
}

/**
 * Whether a document can move to a particular real folder. A regular member
 * needs target add permission and remove permission on every source; ownership
 * deliberately does not substitute for source removal permission.
 */
export function canMoveDocumentToFolder(
  doc: LibraryDocument,
  target: LibraryFolder,
  folders: readonly LibraryFolder[],
  role: string
): boolean {
  const assignment = classifyDocumentAssignment(doc.folderIds);
  const sourceFolderIds: readonly string[] = assignment.folderIds;
  if (sourceFolderIds.includes(target.id)) {
    return false;
  }

  if (!canAddToFolder(target.permissions, role)) {
    return false;
  }

  if (canManageWorkspace(role) || assignment.kind === 'unassigned') {
    return true;
  }

  const foldersById = new Map(folders.map((folder) => [folder.id, folder]));
  return sourceFolderIds.every(
    (sourceId) => foldersById.get(sourceId)?.permissions.canRemove === true
  );
}

/** All real folders that are valid destinations for one document. */
export function eligibleMoveTargets(
  doc: LibraryDocument,
  folders: readonly LibraryFolder[],
  role: string
): LibraryFolder[] {
  return folders.filter((target) =>
    canMoveDocumentToFolder(doc, target, folders, role)
  );
}

/** A bulk move is safe only if every selected document can move to the target. */
export function canMoveDocumentsToFolder(
  docs: readonly LibraryDocument[],
  target: LibraryFolder,
  folders: readonly LibraryFolder[],
  role: string
): boolean {
  return (
    docs.length > 0 &&
    docs.every((doc) => canMoveDocumentToFolder(doc, target, folders, role))
  );
}

/**
 * The intersection of destinations valid for every selected document.
 */
export function eligibleBulkMoveTargets(
  docs: readonly LibraryDocument[],
  folders: readonly LibraryFolder[],
  role: string
): LibraryFolder[] {
  return folders.filter((target) =>
    canMoveDocumentsToFolder(docs, target, folders, role)
  );
}

/** Bulk removal is available only in a real folder and only for every document. */
export function canRemoveDocumentsFromFolder(
  docs: readonly LibraryDocument[],
  folder: LibraryFolder | null,
  role: string,
  currentUserId: string
): boolean {
  return (
    folder !== null &&
    docs.length > 0 &&
    docs.every((doc) =>
      canRemoveFromFolder(doc, folder.permissions, role, currentUserId)
    )
  );
}

/** Permanent bulk deletion is available only when every selected document is deletable. */
export function canDeleteDocuments(docs: readonly LibraryDocument[]): boolean {
  return docs.length > 0 && docs.every(canDeleteDocument);
}

/**
 * Offered action: edit document metadata. The backend-provided effective graph role is the
 * sole source of truth; only a metadata editor may edit the document name and description.
 */
export function canEditDocument(doc: LibraryDocument): boolean {
  return doc.role === 'metadataEditor';
}

/**
 * Offered action: delete a document. The backend-provided effective graph role is the sole
 * source of truth; only a metadata editor may delete the document.
 */
export function canDeleteDocument(doc: LibraryDocument): boolean {
  return doc.role === 'metadataEditor';
}

/**
 * Offered action: create, rename, nest, or delete a folder, and assign a team to a folder
 * (FR-012/FR-013/FR-014). Gated exclusively on workspace role via `canManageWorkspace`
 * (owner/admin) — folder-level capabilities never substitute for workspace management rights,
 * and unknown/empty role values fall back to the most-restricted treatment (`false`).
 */
export function canManageFolders(role: string): boolean {
  return canManageWorkspace(role);
}
