/**
 * Public surface of the document library & folders feature
 * (feature 009-document-library-folders).
 *
 * T011 adds the page store's public surface (`LibraryContext` + its state
 * types) so `src/lib/components/library/DocumentLibrary.svelte` can import
 * from this barrel instead of reaching into `./context.svelte` directly —
 * mirroring `$lib/shell`'s `index.ts`, which is the ONLY sanctioned entry
 * point for consumers outside this feature. Internal modules under
 * `src/lib/library/` must never be imported directly from routes or
 * components; import from `$lib/library`. As the remaining leaf modules land
 * (`tree.ts`, `source-file.ts`, later `permissions`/`api` additions), this
 * file is EXTENDED, never replaced, to re-export their public members too.
 *
 * Also re-exports the internal-model types (`./types.ts`) that library
 * components render directly: `FolderNode` (tree rows, `FolderTree.svelte` /
 * `FolderTreeRow.svelte`), `LibraryDocument` (document rows, `DocumentList.svelte` /
 * `DocumentRow.svelte`), `LibraryFolder` (the real-folder payload nested in a
 * `FolderNode`), and `LibraryTeam` (the `FolderAccessPanel` team-picker shape, T049). Components
 * must import these from `$lib/library`, never from `./types` directly.
 *
 * T042 adds `canDeleteDocument` (`./permissions`) so `DocumentLibrary.svelte` can compute
 * per-row delete gating (`DocumentList`'s `canDeleteDoc` prop) for the row kebab's "Delete
 * document" action without importing `./permissions` directly.
 *
 * T053 adds `canAddToFolder`/`canRemoveFromFolder` (`./permissions`) so `DocumentLibrary.svelte`
 * can compute the add-to-folder kebab candidates and the detail panel's remove-from-folder
 * gating, plus the `PermissionLevel`/`FolderCapabilities`/`FolderTeamAssignment` internal-model
 * types those computations and the `FolderAccessPanel` bridge (`onAssign`) need.
 *
 * T050 (feature 010-document-upload-ingestion, US3) adds `getFolders` (`./api`),
 * `deriveFolderCapabilities` (`./permissions`), and the `ParsedFolder` type (`./parse`) for
 * feature 010's upload folder-picker. Actual usage split: the store `context.svelte.ts`
 * (browser context) fetches folders via `getFolders` through this barrel; the node-tested leaf
 * `src/lib/upload/folders.ts` instead imports the PURE predicates (`deriveFolderCapabilities`,
 * `canAddToFolder`) DIRECTLY from `./permissions` to stay free of the `$app`/`authFetch` chain
 * that this barrel's `getFolders` re-export drags in, and consumes `ParsedFolder`/`PermissionLevel`
 * type-only. The `deriveFolderCapabilities` re-export here is therefore a convenience surface for
 * future (non-leaf) consumers rather than the path 010's own leaf takes.
 *
 * Document ordering is exposed from `./sort` so UI consumers keep using this barrel while the
 * pure helper remains independently testable without importing the context or API layers.
 */

export {
  LibraryContext,
  type LibraryState,
  type LibraryOpenFolderSelection
} from './context.svelte';
// `getGraph` (op 12) is re-exported for the document graph view (openspec change
// `document-graph-visualizer`, D1): that page shows the document's NAME in its header and
// fetches the metadata in parallel with the graph content. It reads the document library's own
// endpoint, so the fetcher belongs to this feature and is consumed through this barrel rather
// than duplicated.
export {
  fetchSourceFileBlob,
  getFolders,
  getGraph,
  getGraphFiles
} from './api';
export { resolveSourceFile } from './source-file';
export {
  sortDocuments,
  type DocumentSortDirection,
  type DocumentSortKey
} from './sort';
export {
  canStartCreateFolder,
  CREATE_FOLDER_MAX_NAME_LENGTH,
  defaultCreateFolderParent,
  isValidCreateFolderName,
  resolveCreateFolderParent,
  WORKSPACE_ROOT_PARENT_VALUE
} from './create-folder';
export {
  canAddToFolder,
  canDeleteDocument,
  canDeleteDocuments,
  canRemoveFromFolder,
  canRemoveDocumentsFromFolder,
  canMoveDocumentToFolder,
  canMoveDocumentsToFolder,
  classifyDocumentAssignment,
  deriveFolderCapabilities,
  eligibleBulkMoveTargets,
  eligibleMoveTargets
} from './permissions';

export type { ParsedFolder } from './parse';
export type {
  DocumentFolderAssignment,
  FolderCapabilities,
  FolderNode,
  FolderTeamAssignment,
  GraphRole,
  LibraryDocument,
  LibraryFolder,
  LibraryMutationError,
  LibraryMutationOptions,
  LibraryMutationOutcome,
  LibraryTeam,
  PermissionLevel
} from './types';
