/**
 * Client-side folder tree derivation for the document library & folders feature
 * (009-document-library-folders) — normative behavior in
 * specs/009-document-library-folders/data-model.md ("Internal model" — `FolderNode`,
 * "Derived, never stored" — `buildTree`/`openFolderDocuments`) and
 * specs/009-document-library-folders/research.md D-002 (per-folder counts), D-003 (All /
 * Unassigned are derived, immutable, never real folder entities).
 *
 * LEAF MODULE — imports ONLY `./types` (mirrors `src/lib/shell/api/id.ts`): no Paraglide, no
 * `$lib`/`$app`. Because a leaf module cannot import Paraglide, `buildTree` takes the two
 * special-view labels ("All" / "Unassigned") as an explicit `TreeLabels` parameter — the
 * caller (the page store / component) supplies the already-localized strings
 * (`m.library_folder_all()` / `m.library_folder_unassigned()`).
 */

import type { FolderNode, LibraryDocument, LibraryFolder } from './types';

/**
 * The already-localized strings for the two pinned special views. Supplied by the caller
 * because this leaf module cannot import Paraglide.
 */
export interface TreeLabels {
  all: string;
  unassigned: string;
}

/**
 * Derives the client-side folder tree (data-model.md D-003) from a flat snapshot of folders
 * and documents.
 *
 * Returns a FLAT top-level array: `[allNode, unassignedNode, ...rootFolderNodes]` — the two
 * pinned special views are siblings of the real root folders, not wrapped in an extra layer.
 * Special nodes have `id: null`, `parentId: null`, and no `folder` key. Real-folder nodes
 * mirror the `LibraryFolder`'s `id`/`parentId`/`name` and carry the full `LibraryFolder` on
 * `folder`.
 *
 * Real folders are nested by `parentId`: a folder is a root when its `parentId` is `null` OR
 * points to a folder id absent from `folders` (a dangling reference is treated as root, never
 * dropped or thrown). Sibling order is the STABLE INPUT ORDER of `folders` (no sort), at every
 * depth. A folder is only included in the returned forest if it is reachable from a root by
 * following `parentId` links without revisiting an id already on the current descent path —
 * folders caught in a pure cycle are therefore excluded entirely; the function always
 * terminates and never renders a folder twice.
 *
 * `documentCount` (data-model.md D-002) is DIRECT membership only, never rolled up from
 * descendant folders: All = `documents.length`; Unassigned = documents with
 * `folderIds.length === 0`; a real folder = documents whose `folderIds` includes that
 * folder's id.
 */
export function buildTree(
  folders: LibraryFolder[],
  documents: LibraryDocument[],
  labels: TreeLabels
): FolderNode[] {
  const allNode: FolderNode = {
    kind: 'all',
    id: null,
    label: labels.all,
    parentId: null,
    children: [],
    documentCount: documents.length
  };

  const unassignedNode: FolderNode = {
    kind: 'unassigned',
    id: null,
    label: labels.unassigned,
    parentId: null,
    children: [],
    documentCount: documents.filter((doc) => doc.folderIds.length === 0).length
  };

  const byId = new Map(folders.map((folder) => [folder.id, folder]));
  const childrenOf = new Map<string, LibraryFolder[]>();
  const roots: LibraryFolder[] = [];

  for (const folder of folders) {
    const { parentId } = folder;
    if (parentId !== null && byId.has(parentId)) {
      const siblings = childrenOf.get(parentId) ?? [];
      siblings.push(folder);
      childrenOf.set(parentId, siblings);
    } else {
      roots.push(folder);
    }
  }

  const documentCountFor = (folderId: string): number =>
    documents.filter((doc) => doc.folderIds.includes(folderId)).length;

  const buildNode = (
    folder: LibraryFolder,
    path: ReadonlySet<string>
  ): FolderNode => {
    const nextPath = new Set(path);
    nextPath.add(folder.id);
    const childFolders = childrenOf.get(folder.id) ?? [];
    const children = childFolders
      .filter((child) => !nextPath.has(child.id))
      .map((child) => buildNode(child, nextPath));

    return {
      kind: 'folder',
      id: folder.id,
      label: folder.name,
      parentId: folder.parentId,
      children,
      documentCount: documentCountFor(folder.id),
      folder
    };
  };

  const rootNodes = roots.map((folder) => buildNode(folder, new Set()));

  return [allNode, unassignedNode, ...rootNodes];
}

/**
 * Resolves the documents shown for a currently-open `FolderNode` (data-model.md D-002/D-003).
 *
 * Reads only `node.kind`/`node.id` — every other field (`label`, `children`, `documentCount`,
 * …) is ignored, so callers may pass a fully-populated `FolderNode` straight from `buildTree`.
 * `'all'` returns every document; `'unassigned'` returns documents with an empty `folderIds`;
 * `'folder'` returns documents whose `folderIds` includes `node.id`.
 */
export function openFolderDocuments(
  documents: LibraryDocument[],
  node: FolderNode
): LibraryDocument[] {
  switch (node.kind) {
    case 'all':
      return documents;
    case 'unassigned':
      return documents.filter((doc) => doc.folderIds.length === 0);
    case 'folder': {
      const folderId = node.id;
      if (folderId === null) {
        return [];
      }
      return documents.filter((doc) => doc.folderIds.includes(folderId));
    }
  }
}
