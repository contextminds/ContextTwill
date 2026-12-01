/**
 * Document-library page store SKELETON (feature 009-document-library-folders, T009):
 * `LibraryContext` — a per-page runes-class instance (`new LibraryContext()` in the
 * `/w/[workspaceId]/documents` route), NOT a module-scope singleton (unlike `$lib/shell`'s
 * `shell` or `$lib/config`'s `config` — this route owns exactly one instance per mount, no
 * `setContext`/`getContext`).
 *
 * Normative sources: `specs/009-document-library-folders/data-model.md` "State & transitions"
 * (`loading -> ready (tree + open-folder list; detail closed) | error(truthful message +
 * retry)`; initial open folder = "All", D-003) and "Wire shapes consumed"/"Internal model";
 * `research.md` D-001 (the whole browse surface is powered by exactly two parallel GETs —
 * never serialized, never a per-folder GET), D-003 ("All"/"Unassigned" are derived, never
 * fetched), D-010 (errors surface truthfully, with a retry that re-issues the same load).
 *
 * SCOPE (T009 skeleton only): the parallel two-GET `load`, the `loading | error | ready` state
 * machine, the ready snapshot's shape (`LibraryFolder[]` with implication-closed permissions +
 * the raw `LibraryDocument[]` snapshot), and the two pieces of page-level SELECTION state
 * (open-folder, selected-document) with their setters. Later story tasks EXTEND this same file
 * — do not duplicate its state machine elsewhere:
 * - T019 derives the tree (`buildTree`) + per-node document counts + `openFolderDocuments` on
 *   top of the `ready` snapshot and `openFolderSelection`.
 * - T028 adds search/tag-filter state layered on the open folder's document list.
 * - T040 extends `selectedDocumentId` with actually loading detail content (files, teams).
 * - T050 adds folder mutation methods (create/rename/nest/delete/assign-team), each ending in a
 *   refetch via `load` (D-009 — the UI observes server-enforced lifecycle via refetch, never by
 *   locally patching the snapshot).
 *
 * T040 ADDITIONS (this task) — US3 document-detail orchestration layered on `selectedDocumentId`:
 * `selectedDocument` (derived), capability gating (`canEditSelected`/`canDeleteSelected`, reusing
 * `./permissions`' role-based `canEditDocument`/`canDeleteDocument`), lazy source-file resolution
 * for the "Open document" affordance (`canViewSelected`
 * + the resolved `DocumentFile`, D-008), the view-in-new-tab actions (`viewSelectedDocument` for
 * the detail panel, `viewDocument(doc)` for an arbitrary list row — both share D-008's
 * synchronous-`window.open` popup-blocker contract), metadata edit (`editSelectedDocument`,
 * op 13) and delete (`deleteSelectedDocument`, op 14) — both refetching the document snapshot on
 * success (D-009) and surfacing a truthful `editError` on failure (D-005/D-010; reused for both
 * edit and delete failures, matching `DocumentDetail.svelte.test.ts`'s (T034) single
 * `detail-error` line). See each member's own doc comment below for the exact contract.
 *
 * REVIEW FIXES (truthful-failure follow-up, Constitution II): `viewSelectedDocument`/
 * `viewDocument` now surface a truthful `editError` (`m.library_view_popup_blocked()`) when the
 * synchronous `window.open` itself returns `null` (popup blocked) — previously this was a
 * silent no-op. `sourceFileState` (`'checking' | 'available' | 'none'`) exposes the lazy
 * source-file fetch's IN-FLIGHT status (not just its resolved boolean, `canViewSelected`) so
 * `DocumentDetail.svelte` can show a pending Open affordance instead of a transient false-
 * negative "no source file" note while the check is still running.
 *
 * REVIEW FIXES (US4 truthful-failure follow-up, Constitution II): {@link folderError} was
 * already SET by the six folder/membership mutations but never RENDERED anywhere — a failure
 * was a silent no-op. It is now also CLEARED at the start of each of those six mutations (not
 * only on success), so a retry after a fix starts from a clean error state instead of showing a
 * stale message; `DocumentLibrary`/`DocumentList` now render it as a banner. Two new pending
 * flags, {@link folderMutationPending} (shared by the six folder/membership mutations) and
 * {@link accessPending} (`loadFolderAccess`/`assignTeamToFolder`), back per-control `disabled`
 * states on `FolderManageBar`/`FolderTree`/`FolderAccessPanel` so a double-click can no longer
 * fire a second concurrent request while the first is still in flight.
 *
 * T019 ADDITIONS (this task): three reactive `$derived` members layered on `state` +
 * `openFolderSelection` + the active interface locale — `tree`, `openFolderNode`, and
 * `openFolderDocuments`. See their own doc comments below for the derivation rules
 * (data-model.md "Derived, never stored"; `./tree.ts`'s `buildTree`/`openFolderDocuments`).
 * T028 layers search/tag-filter state on top of `openFolderDocuments`.
 *
 * T050 ADDITIONS (this task) — US4 folder + document-membership + team-assignment
 * orchestration (FR-012–FR-019, D-009/D-011/D-012): {@link LibraryContext.folderNestCandidates}
 * (the FR-013 acyclic guard offered candidates are filtered through); folder CRUD
 * ({@link LibraryContext.createFolder}/{@link LibraryContext.renameFolder}/
 * {@link LibraryContext.nestFolder}/{@link LibraryContext.deleteFolder}, each refetching the
 * folder tree — {@link LibraryContext.deleteFolder} ALSO refetches the document snapshot, D-009);
 * document<->folder membership ({@link LibraryContext.addDocumentToFolder}/
 * {@link LibraryContext.removeDocumentFromFolder}, refetching the document snapshot); folder
 * team assignment ({@link LibraryContext.loadFolderAccess}/{@link LibraryContext.assignTeamToFolder},
 * the latter submitting D-012's full implication closure); and
 * {@link LibraryContext.canManageFoldersHere} for the shell's owner/admin gating. Every mutation
 * surfaces a truthful failure on {@link LibraryContext.folderError} (folder/membership
 * mutations) or {@link LibraryContext.accessError} (team-assignment load/save) — kept separate
 * from US3's {@link LibraryContext.editError} so a folder-surface failure never shows on the
 * document-detail panel and vice versa (D-005/D-010).
 *
 * Mirrors the runes-class idiom in `src/lib/config/context/index.svelte.ts`, adapted for a
 * per-instance (not singleton) store: a monotonic per-instance sequence guard makes a stale
 * `load` call's late settle a no-op once a newer call (including a `retry()`) has started,
 * without changing the externally-observable single-call behavior the T009 tests pin down.
 *
 * NOT a leaf module: imports `./api` (network), `./permissions` (capability derivation),
 * `./source-file` (source-file resolution, T040), `./tree` (client-side tree derivation —
 * itself a leaf module), and (T040) `$lib/shell`'s `shell` singleton for the signed-in
 * identity/role the detail gating and D-006 owner display need. Also imports Paraglide's `m`
 * (T019) to localize the two pinned special-view labels ("All"/"Unassigned") — calling
 * `m.library_folder_all()`/`m.library_folder_unassigned()` INSIDE the `tree` derived's body
 * (rather than once at module scope) keeps the tree reactive to a locale switch, mirroring how
 * `resolveText` is called per-render rather than cached (004's D-005 posture).
 * `SessionExpiredError` (`$lib/auth`) from a failed fetch means the page is being left (the
 * auth redirect already happened) — this store lets it propagate UNCHANGED rather than
 * converting it to an `error` state, mirroring the posture of `src/lib/shell/api/index.ts` and
 * this feature's own `./api.ts`. Only `LibraryApiError` and other rejections become `error`.
 */

import { SvelteSet } from 'svelte/reactivity';

import { SessionExpiredError } from '$lib/auth';
import { m } from '$lib/paraglide/messages';
import { getLocale } from '$lib/paraglide/runtime';
import { shell } from '$lib/shell';

import {
  addGraphToFolder,
  addTeamToFolder,
  createFolder as apiCreateFolder,
  deleteFolder as apiDeleteFolder,
  deleteGraph,
  getFolders,
  getFolderTeams,
  getGraphFiles,
  getWorkspaceGraphs,
  getWorkspaceTeams,
  openInNewTab,
  removeGraphFromFolder,
  removeTeamFromFolder,
  updateFolder,
  updateGraph
} from './api';
import type { ParsedFolder, ParsedTeam } from './parse';
import {
  canMoveDocumentToFolder,
  classifyDocumentAssignment,
  canDeleteDocument,
  canEditDocument,
  canManageFolders,
  deriveFolderCapabilities
} from './permissions';
import { resolveSourceFile } from './source-file';
import {
  sortDocuments,
  type DocumentSortDirection,
  type DocumentSortKey
} from './sort';
import {
  buildTree,
  openFolderDocuments as deriveOpenFolderDocuments
} from './tree';
import type {
  DocumentFile,
  LibraryMutationError,
  LibraryMutationOptions,
  LibraryMutationOutcome,
  FolderTeamAssignment,
  LibraryDocument,
  LibraryFolder,
  LibraryTeam,
  PermissionLevel,
  FolderNode
} from './types';

/**
 * `LibraryContext.state`'s discriminated union (data-model.md "State & transitions"). `loading`
 * is also the value before `.load()` is ever called — the page always loads immediately on
 * mount, so there is no separate `idle` state (unlike 004's config engine, which activates per
 * workspace switch).
 */
export type LibraryState =
  | { status: 'loading' }
  | {
      status: 'error';
      /** A truthful, non-empty message (D-010) — the underlying `LibraryApiError`/fetch
       *  rejection's message, never a generic placeholder. */
      message: string;
      /** Re-issues the SAME `.load()` call (same `workspaceId`) that produced this error. */
      retry: () => void;
    }
  | {
      status: 'ready';
      /** Each `getFolders` tuple combined into a `LibraryFolder` via
       *  `deriveFolderCapabilities` (implication-closed permissions). */
      folders: LibraryFolder[];
      /** `getWorkspaceGraphs`'s result, unmodified. */
      documents: LibraryDocument[];
    };

/**
 * The open-folder page-selection state (data-model.md D-003): either of the two pinned derived
 * views (`'all'`/`'unassigned'`, never real folders) or a real folder by id. Persists across
 * `.load()` calls — a reload never resets which folder is open.
 */
export type LibraryOpenFolderSelection =
  { kind: 'all' } | { kind: 'unassigned' } | { kind: 'folder'; id: string };

/**
 * The document-library page store — one instance per `/w/[workspaceId]/documents` mount. See
 * the module header for the full state machine and the seams later story tasks extend.
 */
export class LibraryContext {
  /** {@link LibraryState}. Starts `{ status: 'loading' }` even before `.load()` is ever
   *  called. */
  state = $state<LibraryState>({ status: 'loading' });

  /** {@link LibraryOpenFolderSelection}. Page-level selection state — PERSISTS across
   *  `.load()` calls. Initial value `{ kind: 'all' }` (D-003). */
  openFolderSelection = $state<LibraryOpenFolderSelection>({ kind: 'all' });

  /** The currently open document's id, or `null` when the detail panel is closed. Page-level
   *  selection state — PERSISTS across `.load()` calls. Initial value `null`. */
  selectedDocumentId = $state<string | null>(null);

  /**
   * The client-side folder tree (T019; data-model.md "Derived, never stored"), built via
   * `buildTree` (`./tree.ts`) from the `ready` snapshot's `folders`/`documents`. Empty (`[]`)
   * whenever `.state.status !== 'ready'` (`loading`/`error`) — there is nothing to render yet.
   *
   * The two pinned special-view labels ("All"/"Unassigned") are resolved from Paraglide
   * (`m.library_folder_all()`/`m.library_folder_unassigned()`) INSIDE this derived's body, not
   * hoisted out — so a locale switch (which changes what those calls return) recomputes the
   * tree with newly-localized labels, without this store doing anything special.
   */
  tree: FolderNode[] = $derived.by(() => {
    if (this.state.status !== 'ready') {
      return [];
    }

    return buildTree(this.state.folders, this.state.documents, {
      all: m.library_folder_all(),
      unassigned: m.library_folder_unassigned()
    });
  });

  /**
   * The `FolderNode` (from {@link tree}) matching `.openFolderSelection` (T019). Resolution:
   * - `{ kind: 'all' }` / `{ kind: 'unassigned' }` — the matching flat special node.
   * - `{ kind: 'folder'; id }` — the real-folder node with that id, found by recursing the
   *   forest (folders can be nested arbitrarily deep, so this is not a flat lookup).
   *
   * FALLBACK (documented behavior, not an error state): if a `'folder'` selection's id is no
   * longer present in a fresh `tree` — e.g. a refetch (`load()`) ran after the folder was
   * deleted server-side — this falls back to the "All" node rather than resolving to `null`
   * and leaving the browse surface pointed at nothing. The underlying `.openFolderSelection`
   * value itself is left untouched by this fallback; only the resolved node changes.
   *
   * `null` only when `.tree` is empty (`.state.status !== 'ready'`).
   */
  openFolderNode: FolderNode | null = $derived.by(() => {
    const tree = this.tree;

    if (tree.length === 0) {
      return null;
    }

    const selection = this.openFolderSelection;

    if (selection.kind !== 'folder') {
      return tree.find((node) => node.kind === selection.kind) ?? null;
    }

    return (
      findFolderNode(tree, selection.id) ??
      tree.find((node) => node.kind === 'all') ??
      null
    );
  });

  /**
   * The documents shown for the currently open folder (T019) — `openFolderDocuments` (from
   * `./tree.ts`) applied to the `ready` snapshot's `documents` and {@link openFolderNode}.
   * Empty (`[]`) whenever `.state.status !== 'ready'` or `openFolderNode` is `null` (nothing
   * open yet). T028 layers search/tag-filter state on top of this list.
   */
  openFolderDocuments: LibraryDocument[] = $derived.by(() => {
    if (this.state.status !== 'ready' || this.openFolderNode === null) {
      return [];
    }

    return deriveOpenFolderDocuments(this.state.documents, this.openFolderNode);
  });

  /**
   * US2 (T028) — free-text search over the open folder's document names (FR-007). `$state`,
   * initial `''` (no active search). Set via {@link setSearchText}; cleared by setting an
   * empty string. PERSISTS across a folder switch (`openFolder`) — {@link
   * filteredDocuments} re-applies it to the newly-open folder rather than resetting it
   * (US2 scenario 4 / FR-021).
   */
  searchText = $state('');

  /** Active document ordering, retained while this page context remains mounted. */
  documentSortKey = $state<DocumentSortKey>('created');
  documentSortDirection = $state<DocumentSortDirection>('descending');

  /**
   * Documents in the open view narrowed only by case-insensitive name search. Stored tags stay
   * on the document model for lossless metadata updates, but are not a Documents UI filter.
   */
  filteredDocuments: LibraryDocument[] = $derived.by(() => {
    const search = this.searchText.toLowerCase();
    return this.openFolderDocuments.filter(
      (doc) => search === '' || doc.name.toLowerCase().includes(search)
    );
  });

  /** The filtered current view ordered without mutating its source arrays. */
  sortedDocuments: LibraryDocument[] = $derived.by(() =>
    sortDocuments(
      this.filteredDocuments,
      this.documentSortKey,
      this.documentSortDirection,
      getLocale()
    )
  );

  /**
   * US3 (T040) — the `ready` snapshot's document whose `id` === {@link selectedDocumentId}
   * (data-model.md "Document detail"). `null` when the detail panel is closed
   * (`selectedDocumentId === null`), while `.state` isn't `ready` yet, or — a documented
   * fallback, not an error — when the id no longer matches any document in a fresh snapshot
   * (e.g. another member deleted it and a refetch just landed): the panel has nothing left to
   * show, so callers close it (see {@link deleteSelectedDocument}) rather than this derived
   * inventing a "not found" state.
   */
  selectedDocument: LibraryDocument | null = $derived.by(() => {
    if (this.state.status !== 'ready' || this.selectedDocumentId === null) {
      return null;
    }

    return (
      this.state.documents.find((doc) => doc.id === this.selectedDocumentId) ??
      null
    );
  });

  /**
   * US3 (T040) — offered-edit gating for {@link selectedDocument} (FR-011, D-005):
   * `canEditDocument` uses only the backend-provided effective graph role and grants metadata
   * editing exclusively to `metadataEditor`. Backend rejections remain visible through
   * {@link editSelectedDocument}.
   */
  canEditSelected: boolean = $derived.by(() => {
    const doc = this.selectedDocument;
    return doc !== null && canEditDocument(doc);
  });

  /**
   * US3 (T040) — offered-delete gating for {@link selectedDocument} (FR-010, D-005):
   * `canDeleteDocument` (`./permissions`) uses only the selected document's backend-provided
   * effective graph role and grants deletion exclusively to `metadataEditor`. `false` when
   * nothing is selected.
   */
  canDeleteSelected: boolean = $derived.by(() => {
    const doc = this.selectedDocument;
    if (doc === null) {
      return false;
    }

    return canDeleteDocument(doc);
  });

  /**
   * US3 (T040) — the signed-in member's normalized id (`shell.user.id`), for D-006's owner
   * display (`document.ownerId === currentUserId` -> show {@link currentNick} instead of the
   * raw id). `''` when `shell.user` isn't populated yet (defensive fallback; unreachable in
   * practice on this member-gated route) — never `null`/`undefined`, matching the plain
   * `string` prop `DocumentDetail.svelte` (T042) expects.
   */
  get currentUserId(): string {
    return shell.user?.id ?? '';
  }

  /**
   * US3 (T040) — the signed-in member's display nick (`shell.user.nick`), shown by
   * `DocumentDetail.svelte` (T042) in place of the raw owner id when
   * {@link selectedDocument}'s `ownerId` equals {@link currentUserId} (D-006). `''` when
   * `shell.user` isn't populated yet (same defensive fallback as {@link currentUserId}).
   */
  get currentNick(): string {
    return shell.user?.nick ?? '';
  }

  /**
   * US3 (T040) — the lazily-resolved source file for {@link selectedDocument} (D-008):
   * `resolveSourceFile` applied to that document's `getGraphFiles` (op 16) response, fetched
   * by {@link selectDocument} (never eagerly for every row — only the currently-open detail).
   * `null` while the fetch is in flight, when the document has zero files, or the fetch
   * itself failed (treated the same as "we don't know of a source file to view" for gating
   * purposes — a background failure here does not raise {@link editError}; only the explicit
   * {@link viewSelectedDocument} action surfaces a view failure, since that is the
   * user-visible action the D-010 truthfulness requirement is actually about). Reset to
   * `null` on every {@link selectDocument}/{@link closeDocument} call.
   */
  #resolvedSourceFile = $state<DocumentFile | null>(null);

  /**
   * Review fix (US3 truthful-failure follow-up) — whether {@link #loadSourceFile}'s fetch for
   * the CURRENT selection is in flight. Backs {@link sourceFileState}'s `'checking'` value so
   * `DocumentDetail.svelte` can distinguish "we don't know yet" from "we checked and there is
   * none" (previously both were indistinguishable via {@link canViewSelected} alone, which
   * caused a transient false-negative "no source file" note right after selecting a
   * document). Set at the top of {@link #loadSourceFile} (synchronously, before its first
   * `await`, so it is already `true` by the time {@link selectDocument} returns); cleared
   * either when that fetch settles for the still-current selection, or by
   * {@link closeDocument} if the selection changes away before it does.
   */
  #sourceFileLoading = $state(false);

  /**
   * Review fix (US3 truthful-failure follow-up) — the tri-state resolution status of
   * {@link selectedDocument}'s source file (D-008): `'checking'` while {@link #loadSourceFile}'s
   * fetch for the current selection is in flight, `'available'` once
   * {@link #resolvedSourceFile} resolves non-null, `'none'` once the fetch has settled with no
   * file (or nothing is selected). `DocumentDetail.svelte`'s `viewPending` prop is driven by
   * `sourceFileState === 'checking'` so it can show a pending Open affordance instead of
   * flashing the "no source file available" note while the check is still running.
   */
  sourceFileState: 'checking' | 'available' | 'none' = $derived.by(() => {
    if (this.#resolvedSourceFile !== null) {
      return 'available';
    }

    return this.#sourceFileLoading ? 'checking' : 'none';
  });

  /**
   * US3 (T040) — whether {@link selectedDocument} has a source file to view (D-008): true once
   * {@link sourceFileState} resolves to `'available'`. Gates the "Open document" affordance
   * (`DocumentDetail.svelte`'s `canView` prop, T042). Kept alongside {@link sourceFileState}
   * (a review-fix addition) for backward compatibility with existing callers/tests.
   */
  canViewSelected: boolean = $derived.by(
    () => this.sourceFileState === 'available'
  );

  /**
   * US3 (T040) — truthful edit/delete failure surfaced on the detail panel (D-005/D-010):
   * the backend error message from {@link editSelectedDocument} or {@link deleteSelectedDocument}
   * (an authorization rejection or any other failure) — NEVER a generic placeholder, and NEVER
   * set on success. `null` = no active error. One shared field
   * (not split edit/delete) matching `DocumentDetail.svelte.test.ts`'s (T034) pinned single
   * `detail-error` line, which the panel reuses for both failure kinds. Cleared on a
   * successful edit/delete, on {@link selectDocument}/{@link closeDocument}, and via
   * {@link clearEditError}.
   */
  editError: string | null = $state(null);

  /**
   * US4 (T050) — whether the signed-in member may create/rename/nest/delete folders and assign
   * folder teams (FR-012/FR-013/FR-014): `canManageFolders` (`./permissions.ts`) applied to
   * `shell.current.role` — `false` (most-restricted fallback) when `shell.current` isn't
   * populated yet (defensive; unreachable in practice on this member-gated route, D-014). The
   * shell reads this to gate the `FolderManageBar`/New-folder affordances (T051) rather than
   * importing `canManageFolders` itself — keeping the role source (`$lib/shell`) an
   * implementation detail of this store.
   */
  canManageFoldersHere: boolean = $derived.by(() =>
    canManageFolders(shell.current?.role ?? '')
  );

  /**
   * US4 (T050) — truthful failure surfaced by a folder-management or document<->folder
   * membership mutation ({@link createFolder}/{@link renameFolder}/{@link nestFolder}/
   * {@link deleteFolder}/{@link addDocumentToFolder}/{@link removeDocumentFromFolder}) — the
   * backend's message on a `403` (folder-admin gating, or an add/remove permission miss) or any
   * other rejection (D-005/D-010). Kept SEPARATE from {@link editError} (US3's document
   * edit/delete surface) so a folder-op failure never bleeds onto the document-detail panel, and
   * separate from {@link accessError} (the team-assignment surface) for the same reason. `null`
   * = no active error; NEVER set on success.
   */
  folderError: string | null = $state(null);

  /**
   * REVIEW FIX (US4 truthful-failure follow-up, Constitution II) — whether one of the six
   * folder/membership mutations ({@link createFolder}/{@link renameFolder}/{@link nestFolder}/
   * {@link deleteFolder}/{@link addDocumentToFolder}/{@link removeDocumentFromFolder}) is
   * currently in flight for THIS instance. One SHARED flag for all six (rather than six
   * separate ones) — the affordances it gates (`FolderManageBar`'s rename-save/delete-confirm/
   * nest-select, `FolderTree`'s new-folder-save) are never more than one apart in the same
   * folder-title row/tree header, so a single flag is sufficient to prevent a double-click from
   * firing a second concurrent request while the first is still in flight (e.g. re-entering
   * Rename and hitting Save again before the first `renameFolder` settles). Set `true` at the
   * start of the mutation (after any purely-local/defensive guard, e.g. {@link nestFolder}'s
   * cycle check, which never issues a request) and reset `false` in every mutation's `finally`
   * block, so it clears on both success and failure alike.
   */
  folderMutationPending = $state(false);

  /** True while a document move, folder removal, or permanent deletion and its refetch run. */
  documentMutationPending = $state(false);

  /**
   * US4 (T050) — the folder currently shown by the Access panel's team assignments
   * ({@link loadFolderAccess}), each raw `[ParsedTeam, PermissionLevel[]]` pair (`getFolderTeams`,
   * op 9) closed into a {@link FolderTeamAssignment} via `deriveFolderCapabilities`
   * (D-012/FR-014). Empty (`[]`) before the Access panel has ever been opened, and replaced
   * wholesale (never merged) by every successful {@link loadFolderAccess}/
   * {@link assignTeamToFolder} refetch.
   */
  folderTeams = $state<FolderTeamAssignment[]>([]);

  /**
   * US4 (T050) — the workspace's teams (`getWorkspaceTeams`, op 11), loaded alongside
   * {@link folderTeams} to populate the Access panel's assign-team picker (D-012). Empty (`[]`)
   * before the Access panel has ever been opened.
   */
  workspaceTeams = $state<LibraryTeam[]>([]);

  /**
   * US4 (T050) — truthful failure surfaced by {@link loadFolderAccess} or
   * {@link assignTeamToFolder} (D-005/D-010) — kept separate from {@link folderError}/
   * {@link editError} so a team-assignment failure shows only on the Access panel. `null` = no
   * active error; NEVER set on success.
   */
  accessError: string | null = $state(null);

  /**
   * REVIEW FIX (US4 truthful-failure follow-up, Constitution II) — whether
   * {@link loadFolderAccess} or {@link assignTeamToFolder} is currently in flight for THIS
   * instance, backing `FolderAccessPanel`'s `pending` prop (which disables its Assign button —
   * the panel already had this prop, this store simply now drives it). Set `true` at the start
   * of each method and reset `false` once it settles (success or failure alike) — not staleness-
   * guarded like {@link #accessSeq} itself, since the Assign button it disables is the very
   * affordance that would otherwise let a user fire a second concurrent request in the first
   * place.
   */
  accessPending = $state(false);

  /** Per-instance sequence guarding {@link loadFolderAccess}'s parallel fetch (mirrors
   *  {@link #detailSeq}'s idiom): a fast re-open of the Access panel for a DIFFERENT folder
   *  before the previous folder's `getFolderTeams`/`getWorkspaceTeams` settle must never let
   *  that stale response land against the wrong folder's {@link folderTeams}. Also guards
   *  {@link assignTeamToFolder}'s post-assign `getFolderTeams` refetch, for the same reason a
   *  fresh {@link loadFolderAccess} call sharing this counter with a slower in-flight assign
   *  supersedes it. */
  #accessSeq = 0;
  #accessFolderId: string | null = null;

  /** Monotonic per-instance call sequence — guards against a stale `load()` (superseded by a
   *  newer call, e.g. a fast `retry()` after another `load()` started) clobbering a newer
   *  result once its `Promise.all` settles late. ALSO guards the post-mutation documents-only
   *  refetch (T040's `#refetchDocuments`) and (T050) the folder-only refetch
   *  (`#refetchFolders`) and the combined folder+document refetch (`#refetchFoldersAndDocuments`,
   *  {@link deleteFolder}'s dual refetch) against the same staleness — sharing one counter across
   *  all of `load()`/these refetches means whichever is issued LAST is the one whose result is
   *  ever allowed to land, regardless of settle order. Plain field, not reactive state: it is
   *  never read by a consumer, only compared internally. Mirrors `$lib/config`'s `activationSeq`
   *  idiom, scoped per instance instead of per module. */
  #seq = 0;

  /** The `workspaceId` most recently passed to {@link load} — remembered so T040's
   *  post-mutation `#refetchDocuments` can re-issue `getWorkspaceGraphs` without the caller
   *  having to thread the workspace id through every detail action. `null` before the first
   *  `load()` call (defensive; `editSelectedDocument`/`deleteSelectedDocument` are unreachable
   *  before then in practice, since the detail panel can't be open without a `ready` snapshot). */
  #workspaceId: string | null = null;

  /** Per-instance sequence guarding {@link selectDocument}'s lazy source-file fetch: a
   *  selection change bumps this before the previous fetch's `getGraphFiles` call resolves, so
   *  switching the open document mid-fetch never lets a stale response overwrite
   *  {@link #resolvedSourceFile} for whichever document is ACTUALLY selected by the time it
   *  settles. Mirrors {@link #seq}'s idiom, kept separate because selection changes far more
   *  often than a full `load()`/mutation refetch and the two staleness concerns are
   *  independent. */
  #detailSeq = 0;

  /**
   * Loads (or reloads) the page for `workspaceId`: sets `.state` to `loading` synchronously,
   * then issues `getFolders(workspaceId)` and `getWorkspaceGraphs(workspaceId)` in PARALLEL
   * (`Promise.all`, never sequential awaits — D-001) and resolves `.state` to `ready` with the
   * combined snapshot, or to `error` with a truthful message and a `retry()` that re-invokes
   * this same call.
   *
   * `openFolderSelection`/`selectedDocumentId` are untouched by this method (page state,
   * persists across loads). Remembers `workspaceId` (`#workspaceId`, T040) so a later
   * edit/delete's post-mutation refetch can re-issue `getWorkspaceGraphs` without the caller
   * threading the workspace id through every detail action.
   *
   * A `SessionExpiredError` from either fetch (the auth redirect has already fired) PROPAGATES
   * unchanged — it is not converted to an `error` state, since the page is being left.
   */
  async load(workspaceId: string): Promise<void> {
    const seq = ++this.#seq;
    this.#workspaceId = workspaceId;
    this.state = { status: 'loading' };

    try {
      const [folderTuples, documents] = await Promise.all([
        getFolders(workspaceId),
        getWorkspaceGraphs(workspaceId)
      ]);

      if (seq !== this.#seq) {
        return; // superseded by a newer load() while the fetches were in flight
      }

      this.state = {
        status: 'ready',
        folders: toLibraryFolders(folderTuples),
        documents
      };
    } catch (err) {
      if (err instanceof SessionExpiredError) {
        throw err;
      }

      if (seq !== this.#seq) {
        return; // superseded by a newer load() while the fetches were in flight
      }

      this.state = {
        status: 'error',
        message: err instanceof Error ? err.message : String(err),
        // Declared `() => void` (the pinned `LibraryState` surface), but returning the
        // `load()` promise is assignable (TS allows any return value for a void-typed
        // function) and lets callers `await retry()` for the reload to actually settle —
        // exercised by the T009 retry-recovery test.
        retry: () => this.load(workspaceId)
      };
    }
  }

  /** Sets the open-folder selection (page state; T019 derives the resulting document list from
   *  it). */
  openFolder(selection: LibraryOpenFolderSelection): void {
    this.openFolderSelection = selection;
  }

  /**
   * Opens the detail panel for `id` (page state) and (T040) kicks off the lazy source-file
   * fetch that {@link canViewSelected} and {@link viewSelectedDocument} depend on: issues
   * `getGraphFiles(id)` (op 16) and resolves it via `resolveSourceFile` into
   * {@link #resolvedSourceFile}, guarded by {@link #detailSeq} so a fast re-selection before
   * the fetch settles never lets a stale response land against the wrong document. Also clears
   * any {@link editError} left over from a previous selection — a fresh selection starts with
   * a clean error state.
   *
   * Chosen over a `$derived`+`$effect` pair (the task's other offered option) because the
   * fetch is an explicit, imperative side effect tied 1:1 to a user gesture (opening a
   * document), not a value derivable from other reactive state — an imperative call from the
   * setter keeps that side effect obvious at the call site and avoids `$effect`'s
   * batching/timing subtleties for something this store already handles via a plain seq guard
   * everywhere else (`load()`, `#refetchDocuments`).
   */
  selectDocument(id: string): void {
    this.selectedDocumentId = id;
    this.#resolvedSourceFile = null;
    this.editError = null;
    void this.#loadSourceFile(id);
  }

  /** Closes the detail panel (`selectedDocumentId` back to `null`), clears the resolved
   *  source file, {@link #sourceFileLoading} (review fix — a fetch that was in flight for the
   *  closed selection must not leave {@link sourceFileState} stuck at `'checking'`), and any
   *  {@link editError} (T040), and invalidates any still-in-flight {@link selectDocument}
   *  source-file fetch via {@link #detailSeq} so its late settle is a no-op. */
  closeDocument(): void {
    this.selectedDocumentId = null;
    this.#resolvedSourceFile = null;
    this.#sourceFileLoading = false;
    this.editError = null;
    this.#detailSeq++;
  }

  /**
   * US3 (T040) — resolves {@link #resolvedSourceFile} for `graphId` (D-008): fetches
   * `getGraphFiles(graphId)` (op 16) and applies `resolveSourceFile` (`./source-file`).
   * Guarded by {@link #detailSeq}: bumped by every {@link selectDocument}/{@link closeDocument}
   * call, so a response that settles after a newer selection (or the panel closing) is
   * discarded rather than applied to the wrong document.
   *
   * A fetch FAILURE here is treated the same as "no source file resolved yet" — silently
   * leaves {@link #resolvedSourceFile} `null` (so {@link canViewSelected} stays `false`,
   * hiding the "Open document" affordance) rather than raising {@link editError}: this is a
   * background gating fetch, not the user-visible view action itself (that truthful-error
   * contract belongs to {@link viewSelectedDocument}, D-010). A `SessionExpiredError`
   * propagates unchanged (the page is being left).
   *
   * Review fix (US3 truthful-failure follow-up): sets {@link #sourceFileLoading} `true` as its
   * very first statement — synchronously, before the first `await` — so {@link sourceFileState}
   * already reads `'checking'` by the time the caller ({@link selectDocument}) returns, and
   * clears it once this fetch settles for the still-current selection (both the success and
   * failure paths, each still guarded by {@link #detailSeq}).
   */
  async #loadSourceFile(graphId: string): Promise<void> {
    this.#sourceFileLoading = true;
    const seq = ++this.#detailSeq;

    try {
      const files = await getGraphFiles(graphId);

      if (seq !== this.#detailSeq) {
        return; // superseded by a newer selectDocument()/closeDocument() call
      }

      this.#resolvedSourceFile = resolveSourceFile(files);
      this.#sourceFileLoading = false;
    } catch (err) {
      if (err instanceof SessionExpiredError) {
        throw err;
      }

      if (seq !== this.#detailSeq) {
        return; // superseded by a newer selectDocument()/closeDocument() call
      }

      this.#resolvedSourceFile = null;
      this.#sourceFileLoading = false;
    }
  }

  /**
   * US3 (T040) — the view action for {@link selectedDocument} (FR-023, D-008). Does NOTHING
   * (no tab is ever opened) if nothing is selected or {@link canViewSelected} is `false` (no
   * resolved source file) — the affordance calling this is expected to already be gated on
   * `canViewSelected`, so this guard is defensive, not a user-facing error path; it is checked
   * BEFORE `window.open` so a gating miss never flashes a stray blank tab.
   *
   * POPUP-BLOCKER CONTRACT (D-008, load-bearing — mirrors `openInNewTab`'s own TSDoc in
   * `./api.ts`): this method itself is SYNCHRONOUS (`() => void`, matching
   * `DocumentDetail.svelte`'s (T042) `onView: () => void` prop) and — once past the gating
   * guard above — its FIRST statement is the synchronous `window.open('about:blank')`,
   * required because browsers only allow `window.open` to succeed as a direct result of a
   * user gesture (a click handler); an `await`ed continuation runs too late (popup-blocked).
   * Everything after opening the tab (the actual blob fetch + `tab.location` assignment, via
   * `openInNewTab`) happens in a fire-and-forget async continuation (`#completeView`) —
   * callers must NOT `await` this method for the view to "have happened"; they observe
   * {@link editError} reactively if it fails.
   *
   * POPUP-BLOCKED TRUTHFUL ERROR (review fix, D-010/Constitution II): `window.open` can itself
   * return `null` synchronously (the browser blocked the popup) — previously this was silently
   * swallowed by `openInNewTab` no-op'ing on a `null` tab, so a popup-blocked click produced no
   * feedback at all. Now, when `tab` is `null`, this sets a truthful {@link editError}
   * (`m.library_view_popup_blocked()`) and returns WITHOUT fetching the source-file blob (no
   * wasted request for a tab that was never going to receive it) — the blob-fetch-FAILURE path
   * (tab opened successfully, the fetch itself rejects) is unchanged, still handled by
   * {@link #completeView}.
   */
  viewSelectedDocument(): void {
    const doc = this.selectedDocument;
    const file = this.#resolvedSourceFile;

    if (doc === null || file === null) {
      return; // no source file to view — affordance is gated by canViewSelected upstream
    }

    const tab = window.open('about:blank');

    if (tab === null) {
      this.editError = m.library_view_popup_blocked();
      return; // popup blocked — no tab to fetch the blob into, so don't fetch at all
    }

    void this.#completeView(tab, doc.id, file.path);
  }

  /**
   * US3 (T040) — completes the view action `viewSelectedDocument` already opened `tab`
   * (already-open, synchronous constraint) for: delegates to `openInNewTab` (`./api.ts`),
   * which fetches the source file as a Bearer-guarded blob and points `tab.location` at it.
   * On failure, `openInNewTab` has already closed `tab` and rethrown (D-008/D-010) — this
   * catches that and surfaces it truthfully via {@link editError} (never presented as
   * success); on success, clears any stale {@link editError}. A `SessionExpiredError`
   * propagates unchanged (the page is being left).
   */
  async #completeView(
    tab: Window | null,
    graphId: string,
    filePath: string
  ): Promise<void> {
    try {
      await openInNewTab(tab, graphId, filePath);
      this.editError = null;
    } catch (err) {
      if (err instanceof SessionExpiredError) {
        throw err;
      }

      this.editError = err instanceof Error ? err.message : String(err);
    }
  }

  /**
   * US3 (T040) — the view action for an arbitrary `doc`, not necessarily
   * {@link selectedDocument} (e.g. a list row's own view affordance —
   * `DocumentRow.svelte`'s `onView: (doc) => void`, wired by a later task; `DocumentList`'s
   * `onView` prop already has this exact `(doc: LibraryDocument) => void` shape). Same
   * POPUP-BLOCKER CONTRACT as {@link viewSelectedDocument} (D-008): SYNCHRONOUS,
   * `window.open('about:blank')` is its FIRST statement — unconditionally here, since (unlike
   * the detail panel) a list row has no precomputed `canView` to gate on upfront.
   *
   * Unlike {@link viewSelectedDocument}, there is no cached {@link #resolvedSourceFile} for an
   * arbitrary row (that cache is scoped to the CURRENTLY selected document only, see point 3
   * of this task) — this resolves `doc`'s source file itself (`getGraphFiles` +
   * `resolveSourceFile`) inside its fire-and-forget continuation before delegating to
   * `openInNewTab`.
   *
   * POPUP-BLOCKED TRUTHFUL ERROR (review fix, D-010/Constitution II): same posture as
   * {@link viewSelectedDocument} — if `window.open` itself returns `null` (popup blocked), sets
   * a truthful {@link editError} (`m.library_view_popup_blocked()`) and returns WITHOUT
   * resolving/fetching `doc`'s source file (no wasted request).
   */
  viewDocument(doc: LibraryDocument): void {
    const tab = window.open('about:blank');

    if (tab === null) {
      this.editError = m.library_view_popup_blocked();
      return; // popup blocked — no tab to fetch the blob into, so don't fetch at all
    }

    void this.#completeRowView(tab, doc.id);
  }

  /**
   * US3 (T040) — completes {@link viewDocument}'s already-opened `tab`: resolves `graphId`'s
   * source file (`getGraphFiles` + `resolveSourceFile`), then delegates to `openInNewTab`.
   *
   * If `doc` turns out to have NO source file: closes the already-opened tab and does
   * nothing further — mirrors {@link viewSelectedDocument}'s "no source file -> no-op"
   * posture; this is not a fetch failure, so it does not set {@link editError}. An ACTUAL
   * fetch failure (either `getGraphFiles` or `openInNewTab`'s own blob fetch) closes the tab
   * (harmless if `openInNewTab` already closed it — closing an already-closed window is a
   * no-op) and surfaces the truthful message via {@link editError} (D-005/D-010, never
   * presented as success). A `SessionExpiredError` propagates unchanged.
   */
  async #completeRowView(tab: Window | null, graphId: string): Promise<void> {
    try {
      const files = await getGraphFiles(graphId);
      const file = resolveSourceFile(files);

      if (file === null) {
        tab?.close();
        return;
      }

      await openInNewTab(tab, graphId, file.path);
      this.editError = null;
    } catch (err) {
      if (err instanceof SessionExpiredError) {
        throw err;
      }

      tab?.close();
      this.editError = err instanceof Error ? err.message : String(err);
    }
  }

  /**
   * US3 (T040) — edits {@link selectedDocument}'s metadata (FR-011, op 13): sends the FULL
   * `{ name, description, tags }` triple via `updateGraph` (`comment` is the wire name for
   * `description` — `./api.ts`'s own TSDoc), matching `updateGraph`'s undocumented
   * partial-update semantics (D-009: callers send the full editable field set, never a sparse
   * diff). No-op if nothing is selected.
   *
   * On success: REFETCHES the document snapshot ({@link #refetchDocuments}, D-009 — the UI
   * observes the server-enforced result via refetch rather than locally patching the
   * snapshot) and clears {@link editError}.
   *
   * On failure (including a backend authorization rejection): sets {@link editError} to the
   * backend's truthful message — NEVER presented as success (D-005/D-010). A
   * `SessionExpiredError` propagates unchanged (the page is being left).
   */
  async editSelectedDocument(patch: {
    name: string;
    description: string;
    tags: string[];
  }): Promise<void> {
    const doc = this.selectedDocument;
    if (doc === null) {
      return;
    }

    try {
      await updateGraph(doc.id, {
        name: patch.name,
        comment: patch.description,
        tags: patch.tags
      });
      await this.#refetchDocuments();
      this.editError = null;
    } catch (err) {
      if (err instanceof SessionExpiredError) {
        throw err;
      }

      this.editError = err instanceof Error ? err.message : String(err);
    }
  }

  /**
   * US3 (T040) — deletes {@link selectedDocument} (FR-010, op 14), behind the caller's danger
   * confirmation (D-013 — this method itself performs no confirmation, it IS the confirmed
   * action). No-op if nothing is selected.
   *
   * On success: REFETCHES the document snapshot ({@link #refetchDocuments}, D-009) — so the
   * deleted document disappears from every view including "All" (FR-010) — clears
   * {@link editError}, and closes the detail panel ({@link closeDocument}).
   *
   * On failure (including a backend authorization rejection): sets {@link editError} truthfully
   * (D-005/D-010) and leaves the detail panel open/unchanged — a failed delete must not be
   * presented as success. A `SessionExpiredError` propagates unchanged (the page is being
   * left).
   */
  async deleteSelectedDocument(): Promise<LibraryMutationOutcome> {
    const doc = this.selectedDocument;
    if (doc === null) {
      return failedOutcome('delete', 'No document is selected.');
    }

    const outcome = await this.deleteDocument(doc.id);
    if (outcome.status === 'success') {
      this.closeDocument();
    }

    return outcome;
  }

  /**
   * Permanently deletes one document and reports the authoritative result. The
   * optional deferred refetch is for a higher-level transaction only; existing
   * callers retain the prior one-request, one-refetch behavior by default.
   */
  async deleteDocument(
    documentId: string,
    options: LibraryMutationOptions = {}
  ): Promise<LibraryMutationOutcome> {
    this.editError = null;
    this.documentMutationPending = true;
    try {
      await deleteGraph(documentId);
      if (options.refetch ?? true) {
        await this.#refetchDocuments();
      }
      return successfulOutcome();
    } catch (err) {
      if (err instanceof SessionExpiredError) {
        throw err;
      }

      const outcome = failedOutcome('delete', errorMessage(err));
      this.editError = outcome.errors[0]?.message ?? null;
      return outcome;
    } finally {
      this.documentMutationPending = false;
    }
  }

  /**
   * Refreshes the authoritative document snapshot after a caller-coordinated
   * batch. Bulk workflows defer each item-level refresh and call this once.
   */
  async refreshDocuments(): Promise<void> {
    await this.#refetchDocuments();
  }

  /** US3 (T040) — clears {@link editError} without any other side effect (e.g. a caller
   *  dismissing the error line, or re-attempting the same action after fixing the input). */
  clearEditError(): void {
    this.editError = null;
  }

  /**
   * US3 (T040) — re-fetches ONLY `getWorkspaceGraphs(#workspaceId)` (op 6) and replaces the
   * `ready` state's `documents` in place, WITHOUT flipping `.state` back to `loading` (unlike
   * `load()`) — an edit/delete's refetch happens while the detail panel (and the tree/list
   * behind it) is already rendered, and flipping the whole page back to a loading skeleton for
   * a single-document mutation would be a jarring, unnecessary UI reset for state the user can
   * already see. `folders` are left untouched (a document edit/delete does not change folder
   * definitions or permissions); {@link tree}/{@link openFolderNode}'s derived counts still
   * recompute correctly since they derive from `documents`, which THIS DOES replace.
   *
   * Shares {@link #seq} with `load()` (not a separate counter) so the two staleness concerns
   * compose correctly: whichever of a fresh `load()` or this refetch is issued LAST wins,
   * regardless of settle order. No-op if `.state` isn't `ready` or no `load()` has ever run
   * (`#workspaceId === null` — unreachable in practice, since the detail panel can't be open
   * without a `ready` snapshot). A `SessionExpiredError` propagates unchanged.
   */
  async #refetchDocuments(): Promise<void> {
    const workspaceId = this.#workspaceId;
    if (workspaceId === null) {
      return;
    }

    const seq = ++this.#seq;
    const documents = await getWorkspaceGraphs(workspaceId);

    if (seq !== this.#seq || this.state.status !== 'ready') {
      return; // superseded by a newer load()/refetch, or no longer ready
    }

    this.state = { ...this.state, documents };
  }

  /** US2 (T028) — sets {@link searchText} verbatim (no trimming/normalization). */
  setSearchText(text: string): void {
    this.searchText = text;
  }

  /** Selects another sort key ascending, or reverses the active key. */
  selectOrToggleDocumentSort(key: DocumentSortKey): void {
    if (this.documentSortKey !== key) {
      this.documentSortKey = key;
      this.documentSortDirection = 'ascending';
      return;
    }

    this.documentSortDirection =
      this.documentSortDirection === 'ascending' ? 'descending' : 'ascending';
  }

  /**
   * US4 (T050) — the valid nest targets for `folderId` (FR-013 "one parent or none"; D-011
   * "the tree enforces the one-parent-or-none invariant structurally — a folder cannot be
   * nested under its own descendant"): every real folder in `.state.folders` EXCEPT `folderId`
   * itself and every folder that is a TRANSITIVE DESCENDANT of it (walked via `parentId`).
   * `[]` when `.state.status !== 'ready'`. Preserves `.state.folders`' own order (a plain
   * filter, no re-sort) — `FolderManageBar`'s `candidateParents` prop (T051) is populated from
   * this verbatim, so the CALLER (this store), not the component, is what makes the guard
   * airtight; {@link nestFolder} also re-asserts against this same list before issuing the
   * request (belt-and-suspenders).
   */
  folderNestCandidates(folderId: string): LibraryFolder[] {
    if (this.state.status !== 'ready') {
      return [];
    }

    // A one-shot local lookup built and consumed entirely within this call, never stored/reactive.
    // eslint-disable-next-line svelte/prefer-svelte-reactivity
    const childIdsByParent = new Map<string, string[]>();
    for (const folder of this.state.folders) {
      if (folder.parentId !== null) {
        const siblings = childIdsByParent.get(folder.parentId) ?? [];
        siblings.push(folder.id);
        childIdsByParent.set(folder.parentId, siblings);
      }
    }

    // Breadth/depth order doesn't matter here — `excluded` is a set, only membership is used;
    // same one-shot-local rationale as `childIdsByParent` above.
    // eslint-disable-next-line svelte/prefer-svelte-reactivity
    const excluded = new Set<string>([folderId]);
    const stack = [folderId];
    while (stack.length > 0) {
      const current = stack.pop() as string;
      for (const childId of childIdsByParent.get(current) ?? []) {
        if (!excluded.has(childId)) {
          excluded.add(childId);
          stack.push(childId);
        }
      }
    }

    return this.state.folders.filter((folder) => !excluded.has(folder.id));
  }

  /**
   * US4 (T050) — creates a folder (FR-012; offered only when {@link canManageFoldersHere} is
   * `true` — the backend authorizes independently, and a `403` surfaces truthfully via
   * {@link folderError} rather than this method gating anything itself). `parentId` `null`/
   * `undefined` creates at the workspace root (`createFolder`'s wire `parent` field is OMITTED
   * — never an empty string; the quirk-2 empty-string-means-root convention belongs to
   * {@link nestFolder}/`updateFolder`, for MOVING an existing folder, not creating one).
   *
   * On success: REFETCHES the folder tree ({@link #refetchFolders}, D-009 — the new folder's
   * server-assigned id/tree position is observed via the normal read path, never fabricated
   * locally) and clears {@link folderError}. On failure: sets {@link folderError} to the
   * backend's truthful message (D-005/D-010), never presented as success. A
   * `SessionExpiredError` propagates unchanged. No-op if `.load()` has never run
   * (`#workspaceId === null`; unreachable in practice — this affordance only renders once
   * `.state` is `ready`).
   */
  async createFolder(name: string, parentId?: string | null): Promise<void> {
    const workspaceId = this.#workspaceId;
    if (workspaceId === null) {
      return;
    }

    this.folderError = null;
    this.folderMutationPending = true;
    try {
      await apiCreateFolder(workspaceId, {
        name,
        parent: parentId ?? undefined
      });
      await this.#refetchFolders();
      this.folderError = null;
    } catch (err) {
      if (err instanceof SessionExpiredError) {
        throw err;
      }

      this.folderError = err instanceof Error ? err.message : String(err);
    } finally {
      this.folderMutationPending = false;
    }
  }

  /**
   * US4 (T050) — renames `folderId` (FR-012). On success: REFETCHES the folder tree
   * ({@link #refetchFolders}, D-009) and clears {@link folderError}. On failure: sets
   * {@link folderError} truthfully (D-005/D-010). A `SessionExpiredError` propagates unchanged.
   * No-op if `#workspaceId === null` (unreachable in practice).
   */
  async renameFolder(folderId: string, name: string): Promise<void> {
    const workspaceId = this.#workspaceId;
    if (workspaceId === null) {
      return;
    }

    this.folderError = null;
    this.folderMutationPending = true;
    try {
      await updateFolder(workspaceId, folderId, { name });
      await this.#refetchFolders();
      this.folderError = null;
    } catch (err) {
      if (err instanceof SessionExpiredError) {
        throw err;
      }

      this.folderError = err instanceof Error ? err.message : String(err);
    } finally {
      this.folderMutationPending = false;
    }
  }

  /**
   * US4 (T050) — nests/moves `folderId` under `parentId` (FR-012/FR-013), or to the workspace
   * root when `parentId` is `null` — sent as the wire's explicit EMPTY STRING (`parent: ''`,
   * quirk 2: an omitted `parent` means "no change", so a root-move must pass `''` explicitly,
   * never `undefined`).
   *
   * CYCLE GUARD (FR-013/D-011, belt-and-suspenders): when `parentId` is non-null, this
   * re-asserts it is a member of {@link folderNestCandidates}`(folderId)` before issuing the
   * request — a defensive check, since the offered `candidateParents` list (T051) is already
   * built from that same method, so this should be unreachable via the normal UI; it guards
   * against the guard being bypassed by a future caller building its own target list. When the
   * assertion fails, this is a silent no-op (no request issued, no {@link folderError} set) —
   * mirrors {@link viewSelectedDocument}'s "affordance already gated upstream" posture, not a
   * user-facing failure.
   *
   * On success: REFETCHES the folder tree ({@link #refetchFolders}, D-009) and clears
   * {@link folderError}. On failure: sets {@link folderError} truthfully (D-005/D-010). A
   * `SessionExpiredError` propagates unchanged. No-op if `#workspaceId === null` (unreachable
   * in practice).
   */
  async nestFolder(folderId: string, parentId: string | null): Promise<void> {
    const workspaceId = this.#workspaceId;
    if (workspaceId === null) {
      return;
    }

    if (
      parentId !== null &&
      !this.folderNestCandidates(folderId).some((f) => f.id === parentId)
    ) {
      return; // defensive: parentId isn't an offered candidate — see doc comment above
    }

    this.folderError = null;
    this.folderMutationPending = true;
    try {
      await updateFolder(workspaceId, folderId, { parent: parentId ?? '' });
      await this.#refetchFolders();
      this.folderError = null;
    } catch (err) {
      if (err instanceof SessionExpiredError) {
        throw err;
      }

      this.folderError = err instanceof Error ? err.message : String(err);
    } finally {
      this.folderMutationPending = false;
    }
  }

  /**
   * US4 (T050) — deletes `folderId` (FR-012), behind the caller's confirm (data-model.md: a
   * deleted folder's documents are NOT deleted, they become folder-less ⇒ Unassigned).
   *
   * DUAL REFETCH (load-bearing): refetches BOTH the folder tree AND the document snapshot in
   * one combined call ({@link #refetchFoldersAndDocuments}), never just the folder tree alone
   * — the deleted folder's documents becoming folder-less changes `documents`' derived
   * per-folder counts and the Unassigned view too, so both halves of the `ready` snapshot must
   * move together for {@link tree}/{@link openFolderNode} to recompute consistently in one
   * step, rather than the UI observing a folder gone but its former documents still shown
   * against a folder id that no longer exists.
   *
   * On success: clears {@link folderError}. On failure: sets {@link folderError} truthfully
   * (D-005/D-010). A `SessionExpiredError` propagates unchanged. No-op if
   * `#workspaceId === null` (unreachable in practice).
   */
  async deleteFolder(folderId: string): Promise<void> {
    const workspaceId = this.#workspaceId;
    if (workspaceId === null) {
      return;
    }

    this.folderError = null;
    this.folderMutationPending = true;
    try {
      await apiDeleteFolder(workspaceId, folderId);
      await this.#refetchFoldersAndDocuments();
      this.folderError = null;
    } catch (err) {
      if (err instanceof SessionExpiredError) {
        throw err;
      }

      this.folderError = err instanceof Error ? err.message : String(err);
    } finally {
      this.folderMutationPending = false;
    }
  }

  /**
   * US4 (T050) — adds `documentId` to `folderId` (FR-019, D-009). On success: REFETCHES the
   * document snapshot ({@link #refetchDocuments} — folder definitions are untouched by a
   * membership change, so only the documents half needs refetching) and clears
   * {@link folderError}. On failure: sets {@link folderError} truthfully (D-005/D-010). A
   * `SessionExpiredError` propagates unchanged. No-op if `#workspaceId === null` (unreachable
   * in practice).
   */
  async addDocumentToFolder(
    folderId: string,
    documentId: string,
    options: LibraryMutationOptions = {}
  ): Promise<LibraryMutationOutcome> {
    const workspaceId = this.#workspaceId;
    if (workspaceId === null) {
      return failedOutcome('add', 'The document library has not loaded.');
    }

    this.folderError = null;
    this.folderMutationPending = true;
    try {
      await addGraphToFolder(workspaceId, folderId, documentId);
      if (options.refetch ?? true) {
        await this.#refetchDocuments();
      }
      return successfulOutcome();
    } catch (err) {
      if (err instanceof SessionExpiredError) {
        throw err;
      }

      const outcome = failedOutcome('add', errorMessage(err), folderId);
      this.folderError = outcome.errors[0]?.message ?? null;
      return outcome;
    } finally {
      this.folderMutationPending = false;
    }
  }

  /**
   * US4 (T050) — removes `documentId` from `folderId` (FR-018, D-009): the document itself is
   * NEVER deleted by this — it merely leaves that one folder, and if that was its last folder
   * it surfaces under Unassigned (derived, {@link tree}). On success: REFETCHES the document
   * snapshot ({@link #refetchDocuments}) and clears {@link folderError}. On failure: sets
   * {@link folderError} truthfully (D-005/D-010). A `SessionExpiredError` propagates unchanged.
   * No-op if `#workspaceId === null` (unreachable in practice).
   */
  async removeDocumentFromFolder(
    folderId: string,
    documentId: string,
    options: LibraryMutationOptions = {}
  ): Promise<LibraryMutationOutcome> {
    const workspaceId = this.#workspaceId;
    if (workspaceId === null) {
      return failedOutcome('remove', 'The document library has not loaded.');
    }

    this.folderError = null;
    this.folderMutationPending = true;
    this.documentMutationPending = true;
    try {
      await removeGraphFromFolder(workspaceId, folderId, documentId);
      if (options.refetch ?? true) {
        await this.#refetchDocuments();
      }
      return successfulOutcome();
    } catch (err) {
      if (err instanceof SessionExpiredError) {
        throw err;
      }

      const outcome = failedOutcome('remove', errorMessage(err), folderId);
      this.folderError = outcome.errors[0]?.message ?? null;
      return outcome;
    } finally {
      this.folderMutationPending = false;
      this.documentMutationPending = false;
    }
  }

  /**
   * Replaces every current source assignment with one target assignment. This
   * is the only membership-composition entry point for later UI packages.
   */
  async moveDocumentToFolder(
    documentId: string,
    targetFolderId: string,
    options: LibraryMutationOptions = {}
  ): Promise<LibraryMutationOutcome> {
    const workspaceId = this.#workspaceId;
    if (workspaceId === null || this.state.status !== 'ready') {
      return failedOutcome('add', 'The document library has not loaded.');
    }

    const document = this.state.documents.find((doc) => doc.id === documentId);
    const target = this.state.folders.find(
      (folder) => folder.id === targetFolderId
    );
    if (document === undefined || target === undefined) {
      return failedOutcome(
        'add',
        'The document or destination folder is unavailable.'
      );
    }

    if (
      !canMoveDocumentToFolder(
        document,
        target,
        this.state.folders,
        shell.current?.role ?? ''
      )
    ) {
      return failedOutcome(
        'add',
        'You do not have permission to move this document.',
        targetFolderId
      );
    }

    const sourceIds = [...new SvelteSet(document.folderIds)];
    const errors: LibraryMutationError[] = [];
    const removedSourceIds: string[] = [];
    this.folderError = null;
    this.folderMutationPending = true;
    this.documentMutationPending = true;

    try {
      for (const sourceId of sourceIds) {
        try {
          await removeGraphFromFolder(workspaceId, sourceId, documentId);
          removedSourceIds.push(sourceId);
        } catch (err) {
          if (err instanceof SessionExpiredError) throw err;
          errors.push(mutationError('remove', errorMessage(err), sourceId));
          break;
        }
      }

      if (errors.length === 0) {
        try {
          await addGraphToFolder(workspaceId, targetFolderId, documentId);
        } catch (err) {
          if (err instanceof SessionExpiredError) throw err;
          errors.push(mutationError('add', errorMessage(err), targetFolderId));
        }
      }

      if (errors.length > 0) {
        for (const sourceId of removedSourceIds) {
          try {
            await addGraphToFolder(workspaceId, sourceId, documentId);
          } catch (err) {
            if (err instanceof SessionExpiredError) throw err;
            errors.push(mutationError('rollback', errorMessage(err), sourceId));
          }
        }
      }

      const shouldRefetch = options.refetch ?? true;
      let moved = errors.length === 0;
      if (shouldRefetch) {
        try {
          await this.#refetchDocuments();
        } catch (err) {
          if (err instanceof SessionExpiredError) throw err;
          errors.push(mutationError('rollback', errorMessage(err)));
        }

        const refreshed =
          this.state.status === 'ready'
            ? this.state.documents.find((doc) => doc.id === documentId)
            : undefined;
        const assignment = refreshed
          ? classifyDocumentAssignment(refreshed.folderIds)
          : null;
        moved =
          assignment?.kind === 'assigned' &&
          assignment.folderId === targetFolderId;

        if (!moved && errors.length === 0) {
          errors.push(
            mutationError(
              'add',
              'The server did not confirm the requested folder assignment.',
              targetFolderId
            )
          );
        }
      }

      const outcome: LibraryMutationOutcome =
        moved && errors.length === 0
          ? successfulOutcome()
          : {
              status: errors.some((error) => error.phase === 'rollback')
                ? 'partial'
                : 'failed',
              errors
            };
      this.folderError = outcome.errors[0]?.message ?? null;
      return outcome;
    } finally {
      this.folderMutationPending = false;
      this.documentMutationPending = false;
    }
  }

  /**
   * US4 (T050) — loads the Access panel's state for `folderId` (FR-014/FR-015): issues
   * `getFolderTeams(workspaceId, folderId)` (op 9) and `getWorkspaceTeams(workspaceId)` (op 11)
   * in PARALLEL (mirrors {@link load}'s D-001 posture, though not itself normatively required
   * to be parallel — the two are independent reads with no ordering dependency), closes each
   * op-9 `[ParsedTeam, PermissionLevel[]]` pair into a {@link FolderTeamAssignment} via
   * `deriveFolderCapabilities` (D-012), and replaces {@link folderTeams} wholesale; sets
   * {@link workspaceTeams} from the op-11 result.
   *
   * Guarded by {@link #accessSeq}, mirroring {@link #detailSeq}'s idiom: a fast re-open of the
   * Access panel for a DIFFERENT folder before this settles must never let the stale response
   * land against the wrong folder — the late settle is silently discarded.
   *
   * On failure: sets {@link accessError} truthfully (D-005/D-010) — {@link folderTeams}/
   * {@link workspaceTeams} are left at whatever they held before (no partial/fabricated
   * update). A `SessionExpiredError` propagates unchanged. No-op if `#workspaceId === null`
   * (unreachable in practice).
   */
  async loadFolderAccess(folderId: string): Promise<void> {
    const workspaceId = this.#workspaceId;
    if (workspaceId === null) {
      return;
    }

    const seq = ++this.#accessSeq;
    const isNewFolder = this.#accessFolderId !== folderId;
    this.#accessFolderId = folderId;
    if (isNewFolder) {
      this.folderTeams = [];
    }
    this.accessError = null;
    this.accessPending = true;

    try {
      const [teamTuples, teams] = await Promise.all([
        getFolderTeams(workspaceId, folderId),
        getWorkspaceTeams(workspaceId)
      ]);

      if (seq !== this.#accessSeq) {
        return; // superseded by a newer loadFolderAccess()/assignTeamToFolder() refetch
      }

      this.folderTeams = toFolderTeamAssignments(teamTuples);
      this.workspaceTeams = teams;
      this.accessError = null;
    } catch (err) {
      if (err instanceof SessionExpiredError) {
        throw err;
      }

      if (seq !== this.#accessSeq) {
        return; // superseded by a newer loadFolderAccess()/assignTeamToFolder() refetch
      }

      this.accessError = err instanceof Error ? err.message : String(err);
    } finally {
      this.accessPending = false;
    }
  }

  /**
   * Assigns `teamId` to `folderId` with a complete permission selection. An empty selection
   * intentionally removes all folder access for the team. Legacy single-level callers remain
   * supported while the permission UI migrates to the multi-select contract.
   *
   * On success: REFETCHES only `folderId`'s teams (`getFolderTeams`, guarded by
   * {@link #accessSeq} the same way {@link loadFolderAccess} is) and clears {@link accessError}.
   * On failure: sets {@link accessError} truthfully (D-005/D-010), leaving {@link folderTeams}
   * unchanged (no optimistic local patch). A `SessionExpiredError` propagates unchanged. No-op
   * if `#workspaceId === null` (unreachable in practice).
   */
  async assignTeamToFolder(
    folderId: string,
    teamId: string,
    permissions: PermissionLevel[] | 'read' | 'add' | 'delete'
  ): Promise<void> {
    const workspaceId = this.#workspaceId;
    if (workspaceId === null) {
      return;
    }

    this.accessError = null;
    this.accessPending = true;
    try {
      const levels = Array.isArray(permissions)
        ? permissions
        : folderPermissionClosure(permissions);
      if (levels.length === 0) {
        await removeTeamFromFolder(workspaceId, folderId, teamId);
      } else {
        await addTeamToFolder(workspaceId, folderId, {
          team: teamId,
          permissionLevel: levels
        });
      }

      const seq = ++this.#accessSeq;
      const teamTuples = await getFolderTeams(workspaceId, folderId);

      if (seq !== this.#accessSeq) {
        return; // superseded by a newer loadFolderAccess()/assignTeamToFolder() call
      }

      this.folderTeams = toFolderTeamAssignments(teamTuples);
      this.accessError = null;
    } catch (err) {
      if (err instanceof SessionExpiredError) {
        throw err;
      }

      this.accessError = err instanceof Error ? err.message : String(err);
    } finally {
      this.accessPending = false;
    }
  }

  /**
   * US4 (T050) — re-fetches ONLY `getFolders(#workspaceId)` (op 1) and replaces the `ready`
   * state's `folders` in place, WITHOUT flipping `.state` back to `loading` — mirrors
   * {@link #refetchDocuments}'s posture (a folder mutation happens while the tree is already
   * rendered; a full loading-skeleton reset would be jarring for state the user can already
   * see). `documents` are left untouched. Shares {@link #seq} with {@link load}/
   * {@link #refetchDocuments}/{@link #refetchFoldersAndDocuments} (staleness composes: last
   * issued wins). No-op if `.state` isn't `ready` or `#workspaceId === null`. A
   * `SessionExpiredError` propagates unchanged.
   */
  async #refetchFolders(): Promise<void> {
    const workspaceId = this.#workspaceId;
    if (workspaceId === null) {
      return;
    }

    const seq = ++this.#seq;
    const folderTuples = await getFolders(workspaceId);

    if (seq !== this.#seq || this.state.status !== 'ready') {
      return; // superseded by a newer load()/refetch, or no longer ready
    }

    this.state = { ...this.state, folders: toLibraryFolders(folderTuples) };
  }

  /**
   * US4 (T050) — {@link deleteFolder}'s DUAL refetch (see its own doc comment for why both
   * halves must move together): re-issues `getFolders`/`getWorkspaceGraphs` in PARALLEL
   * (mirrors {@link load}'s D-001 shape) and replaces BOTH `folders` and `documents` in one
   * `state` assignment, WITHOUT flipping `.state` back to `loading` (same non-jarring posture
   * as {@link #refetchFolders}/{@link #refetchDocuments}). Shares {@link #seq} with every other
   * load/refetch on this instance. No-op if `.state` isn't `ready` (checked after the fetches
   * settle) or `#workspaceId === null`. A `SessionExpiredError` propagates unchanged.
   */
  async #refetchFoldersAndDocuments(): Promise<void> {
    const workspaceId = this.#workspaceId;
    if (workspaceId === null) {
      return;
    }

    const seq = ++this.#seq;
    const [folderTuples, documents] = await Promise.all([
      getFolders(workspaceId),
      getWorkspaceGraphs(workspaceId)
    ]);

    if (seq !== this.#seq || this.state.status !== 'ready') {
      return; // superseded by a newer load()/refetch, or no longer ready
    }

    this.state = {
      status: 'ready',
      folders: toLibraryFolders(folderTuples),
      documents
    };
  }
}

/**
 * Finds the real-folder `FolderNode` with id `folderId` by recursing `tree`'s forest (T019's
 * `openFolderNode`). Folders may be nested arbitrarily deep (`buildTree`, `./tree.ts`), so this
 * cannot be a flat lookup; it only ever visits `kind: 'folder'` nodes (special nodes have
 * `id: null` and never match a real folder id). Returns `null` if no node matches.
 */
function findFolderNode(
  tree: FolderNode[],
  folderId: string
): FolderNode | null {
  for (const node of tree) {
    if (node.kind === 'folder' && node.id === folderId) {
      return node;
    }

    if (node.children.length > 0) {
      const found = findFolderNode(node.children, folderId);
      if (found) {
        return found;
      }
    }
  }

  return null;
}

/**
 * Maps `getFolders`'s (op 1) raw `[ParsedFolder, PermissionLevel[]]` tuples into
 * {@link LibraryFolder}s (implication-closed permissions via `deriveFolderCapabilities`) —
 * shared by {@link LibraryContext.load}, {@link LibraryContext.#refetchFolders}, and
 * {@link LibraryContext.#refetchFoldersAndDocuments} (T050) so the mapping is defined once.
 */
function toLibraryFolders(
  tuples: [ParsedFolder, PermissionLevel[]][]
): LibraryFolder[] {
  return tuples.map(([folder, levels]) => ({
    id: folder.id,
    name: folder.name,
    parentId: folder.parentId,
    permissions: deriveFolderCapabilities(levels)
  }));
}

/**
 * Maps `getFolderTeams`'s (op 9) raw `[ParsedTeam, PermissionLevel[]]` tuples into
 * {@link FolderTeamAssignment}s (implication-closed permissions via `deriveFolderCapabilities`,
 * D-012) — shared by {@link LibraryContext.loadFolderAccess} and
 * {@link LibraryContext.assignTeamToFolder}'s post-assign refetch (T050).
 */
function toFolderTeamAssignments(
  tuples: [ParsedTeam, PermissionLevel[]][]
): FolderTeamAssignment[] {
  return tuples.map(([team, levels]) => ({
    team: { id: team.id, name: team.name, isPrimary: team.isPrimary },
    permissions: deriveFolderCapabilities(levels)
  }));
}

/**
 * The wire `permissionLevel` array {@link LibraryContext.assignTeamToFolder} submits for a
 * given Access-panel level selection (FR-014/FR-015, D-012 — decisions-log.md T048, live-pinned
 * 2026-07-12: the backend does NOT derive the implication closure server-side, so the caller
 * MUST submit it). `'read'` -> `['canRead']`; `'add'` -> `['canRead', 'canAdd']`; `'delete'` ->
 * `['canRead', 'canAdd', 'canRemove']` — each strictly the previous level's array plus one more
 * entry, mirroring `deriveFolderCapabilities`' own `canRemove ⇒ canAdd ⇒ canRead` implication
 * rule in the opposite (closure-construction) direction.
 */
function folderPermissionClosure(
  level: 'read' | 'add' | 'delete'
): PermissionLevel[] {
  switch (level) {
    case 'read':
      return ['canRead'];
    case 'add':
      return ['canRead', 'canAdd'];
    case 'delete':
      return ['canRead', 'canAdd', 'canRemove'];
  }
}

function successfulOutcome(): LibraryMutationOutcome {
  return { status: 'success', errors: [] };
}

function mutationError(
  phase: LibraryMutationError['phase'],
  message: string,
  folderId?: string
): LibraryMutationError {
  return { phase, folderId, message };
}

function failedOutcome(
  phase: LibraryMutationError['phase'],
  message: string,
  folderId?: string
): LibraryMutationOutcome {
  return {
    status: 'failed',
    errors: [mutationError(phase, message, folderId)]
  };
}

function errorMessage(error: unknown): string {
  return error instanceof Error ? error.message : String(error);
}
