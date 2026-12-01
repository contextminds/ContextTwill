<script lang="ts">
  /**
   * DocumentLibrary — the three-pane responsive SHELL for the document
   * library page (`/w/[workspaceId]/documents`, feature 009). Owns a
   * per-mount `LibraryContext` instance, drives the `loading` / `error` /
   * `ready` page states (contracts/library-page.md "Page states"), and lays
   * out the three pane REGIONS: folder tree (left) · document list
   * (center) · document detail (right, only while a document is selected).
   *
   * SHELL (T011, tree wired by T020, list wired by T022, search/tag-filter
   * wired by T029, detail wired by T042): `FolderTree` (US1) now renders into both the
   * `.tree-pane` (desktop) and `.tree-drawer` (<=900px overlay) regions — the
   * same `nodes`/`selection` props both times; only `onSelect` differs: the
   * drawer instance also closes the drawer (`closeTreeDrawer()`) after
   * opening the folder, since there is no drawer on desktop to close.
   * `DocumentList` (US1, extended by US2, US3) now renders into the `.list-pane`
   * region, fed by the page store's derived `openFolderSelection`/
   * `openFolderNode`/`filteredDocuments` (already narrowed by the store's
   * `searchText`/`activeTags`) plus the raw `openFolderDocuments`/
   * `openFolderTagUniverse` needed for the no-match-vs-empty distinction and
   * the tag-pill universe. Its `onView` is now the REAL view action
   * (`context.viewDocument`, D-008 — replaces the T011 no-op seam); `onSelectDocument`/
   * `canDeleteDoc`/`onRequestDeleteDocument` (T042) open the detail panel and route the row
   * kebab's delete action there too (ONE shared danger confirm, in `DocumentDetail`).
   * `DocumentDetail` (US3, T042) mounts into EXACTLY ONE of the `.detail-pane` (desktop) /
   * `.detail-overlay` (<=900px) regions at a time — chosen by {@link isNarrowViewport}, a JS
   * `matchMedia` mirror of the CSS breakpoint below — never both simultaneously: unlike the
   * folder tree (whose drawer instance only ever mounts behind its own explicit
   * `treeDrawerOpen` toggle, itself only reachable through a CSS-hidden-at-desktop trigger
   * button), `detailOpen` alone gates both detail regions, so two simultaneously-mounted
   * `DocumentDetail` instances would duplicate every `data-testid` in the pinned T034 contract.
   * Fed by `LibraryContext`'s selection/gating/action surface (`selectedDocument`,
   * `canView/Edit/DeleteSelected`, `currentUserId`/`currentNick`,
   * `viewSelectedDocument`/`editSelectedDocument`/`deleteSelectedDocument`, `editError`), plus
   * (review-fix addition) `viewPending={context.sourceFileState === 'checking'}` — lets
   * `DocumentDetail` distinguish "still checking for a source file" from "checked, there is
   * none" instead of collapsing both into `canView === false`. Only the overlay instance
   * receives `onClose` (its `detail-close` button) — the desktop pane has no dedicated close
   * affordance, matching the tree pane's own precedent. (T053) Also fed
   * `canRemoveFromFolder`/`onRemoveFromFolder` — see {@link canRemoveFromSelected}/
   * {@link removeSelectedFromFolder} below.
   *
   * US4 folder-admin wiring (T053; contracts/library-page.md "Access panel", design-notes.md
   * "Document list"/"Access panel"):
   * - `FolderTree` (both instances) additionally receives `canManage={context.canManageFoldersHere}`
   *   and `onNewFolder`, which opens the shell-owned create dialog with the current real folder
   *   selected as its default parent.
   * - `DocumentList` additionally receives the open REAL folder ({@link manageFolder}, `null` for
   *   All/Unassigned) + `canManageFolders={context.canManageFoldersHere}` + the folder-mutation
   *   callbacks, which it threads into `FolderManageBar` (rename/nest/delete) — Access instead
   *   opens {@link accessPanelOpen} ({@link openFolderAccess}), swapping `DocumentList` for
   *   `FolderAccessPanel` in the SAME list-pane region (design-notes.md "Access panel": a panel
   *   in the center area, not a separate route) until Cancel/successful-open-elsewhere closes it
   *   ({@link closeFolderAccess}, also auto-closed by the `$effect` below if the open folder ever
   *   stops being a real folder). `FolderAccessPanel`'s `onAssign` hands back the FULL
   *   `PermissionLevel[]` closure for the chosen segmented-control level (its own D-012 concern) —
   *   {@link assignAccessLevel} is the BRIDGE down to `LibraryContext.assignTeamToFolder`'s
   *   single `'read' | 'add' | 'delete'` wire-level argument (`levels.includes('canRemove') ?
   *   'delete' : levels.includes('canAdd') ? 'add' : 'read'`; the store re-derives the full
   *   closure server-side-submission itself per D-012, so this bridge only needs the TOP level).
   * - `DocumentList` also receives {@link addableFoldersFor} + {@link addDocumentToFolder},
   *   threaded to each `DocumentRow`'s kebab "Add to folder" picker (FR-019, no confirm —
   *   D-013): the candidate set per document is every REAL folder the member may `canAdd` to
   *   (`canAddToFolder`, `$lib/library`) that the document isn't already a member of.
   *
   * REVIEW FIXES (US4 truthful-failure follow-up, Constitution II): `context.folderError` — set
   * by all six folder/membership mutations but previously never rendered anywhere — is now
   * passed to `DocumentList`'s `folderError` prop (its `folder-error-banner`), the single
   * visible surface for all six (see that component's own doc comment for the split rationale).
   * `context.folderMutationPending` disables the create dialog and, via `DocumentList`, the
   * `FolderManageBar` mutation controls; `context.accessPending` is threaded as `pending` to
   * `FolderAccessPanel` (its Assign button already had this prop — it was simply never fed).
   * Together these prevent a double-click from firing a second concurrent request while the
   * first is still in flight.
   *
   * Responsive behavior (design/design-notes.md "Responsive & theming",
   * design/tokens.md "Breakpoints", D-016). Media queries can't read custom
   * properties, so both breakpoints are written as literal px values (same
   * convention as `src/app.css`'s own note and `AppShell.svelte`):
   * - Desktop (> 900px / `--breakpoint-sidebar`): tree, list, and (when a
   *   document is selected) detail sit side by side — tree fixed 216px,
   *   list flexible, detail fixed 340px.
   * - <= 900px (`56.25rem`): tree and detail leave the normal flow. A
   *   folder-picker button in the list header opens the tree as a left
   *   drawer overlay; selecting a document opens detail as a full-screen
   *   overlay. Both overlays are dismissed by Escape or a scrim click, and
   *   move focus into themselves on open.
   * - <= 1100px (`68.75rem`): reserved for the later folder-management
   *   label collapse (a `DocumentList`-owned concern, T025+) — this shell
   *   has no management bar yet, so no rule is needed here beyond the
   *   comment.
   *
   * Props:
   * - `workspaceId`: the route's workspace id. `context.load()` is (re-)run
   *   whenever it changes.
   */
  import { goto } from '$app/navigation';
  import { resolve } from '$app/paths';

  import {
    LibraryContext,
    canStartCreateFolder,
    canDeleteDocument,
    canDeleteDocuments,
    canRemoveFromFolder,
    canRemoveDocumentsFromFolder,
    classifyDocumentAssignment,
    CREATE_FOLDER_MAX_NAME_LENGTH,
    defaultCreateFolderParent,
    eligibleMoveTargets,
    eligibleBulkMoveTargets,
    isValidCreateFolderName,
    resolveCreateFolderParent,
    type LibraryDocument,
    type LibraryFolder,
    type LibraryMutationOutcome,
    type PermissionLevel,
    WORKSPACE_ROOT_PARENT_VALUE
  } from '$lib/library';
  import { config } from '$lib/config';
  import { shell } from '$lib/shell';
  import Modal from '$lib/components/common/Modal.svelte';
  import LoadingOverlay from '$lib/components/common/LoadingOverlay.svelte';
  import SlideOverPanel from '$lib/components/common/SlideOverPanel.svelte';
  import { CaretDown, Folder, List, X } from '$lib/components/icons';
  import { m } from '$lib/paraglide/messages';
  import FolderTree from './FolderTree.svelte';
  import DocumentList from './DocumentList.svelte';
  import DocumentDetail from './DocumentDetail.svelte';
  import FolderAccessPanel from './FolderAccessPanel.svelte';

  let { workspaceId }: { workspaceId: string } = $props();

  const context = new LibraryContext();
  let checkedDocumentIds = $state<Set<string>>(new Set());
  let bulkPending = $state(false);
  let bulkProgress = $state<{ current: number; total: number } | null>(null);
  let bulkError = $state<string | null>(null);

  // Loads on mount and again whenever workspaceId changes (workspaceId is
  // read synchronously inside the effect, so Svelte tracks it).
  $effect(() => {
    context.load(workspaceId).catch(() => {
      // SessionExpiredError: authFetch already redirected to sign-in;
      // nothing more for this component to do. Any other rejection is
      // already surfaced via context.state (status: 'error'), so this
      // catch exists solely to prevent an unhandled promise rejection.
    });
  });

  const detailOpen = $derived(context.selectedDocumentId !== null);
  const selectedDocuments = $derived(
    context.filteredDocuments.filter((doc) => checkedDocumentIds.has(doc.id))
  );
  const bulkMoveTargets = $derived(
    context.state.status === 'ready'
      ? eligibleBulkMoveTargets(
          selectedDocuments,
          context.state.folders,
          shell.current?.role ?? ''
        )
      : []
  );
  const canBulkDelete = $derived(canDeleteDocuments(selectedDocuments));
  const documentMutationLabel = $derived(
    bulkProgress === null
      ? m.library_document_mutation_pending()
      : m.library_bulk_progress({
          current: bulkProgress.current,
          total: bulkProgress.total
        })
  );
  let requestedDetailAction = $state<'remove' | 'delete' | null>(null);

  $effect(() => {
    const visibleIds = new Set(context.filteredDocuments.map((doc) => doc.id));
    if ([...checkedDocumentIds].some((id) => !visibleIds.has(id))) {
      checkedDocumentIds = new Set(
        [...checkedDocumentIds].filter((id) => visibleIds.has(id))
      );
    }
  });

  // Structural open/close state for the <=900px folder-tree drawer. Purely
  // a UI affordance of this shell — unrelated to `openFolderSelection`
  // (which folder is open), only whether the drawer overlay is visible.
  let treeDrawerOpen = $state(false);
  let treeDrawerEl: HTMLDivElement | undefined = $state();
  let folderPickerButtonEl: HTMLButtonElement | undefined = $state();

  let createFolderDialogOpen = $state(false);
  let createFolderName = $state('');
  let createFolderParentId = $state(WORKSPACE_ROOT_PARENT_VALUE);
  let createFolderAttempted = $state(false);
  let createFolderTriggerEl = $state<HTMLButtonElement | null>(null);

  const visibleFolderParents: LibraryFolder[] = $derived(
    context.state.status === 'ready' ? context.state.folders : []
  );
  const selectedCreateFolderParent: LibraryFolder | null = $derived(
    visibleFolderParents.find((folder) => folder.id === createFolderParentId) ??
      null
  );
  const createFolderNameValid = $derived(
    isValidCreateFolderName(createFolderName)
  );
  const createFolderValidationError = $derived(
    createFolderAttempted && !createFolderNameValid
      ? m.library_folder_rename_validation_error()
      : null
  );

  // T042 focus-restore breadcrumb (T011): the element that triggered the currently-open detail
  // panel (a `DocumentRow`'s select button or kebab delete item) — captured via
  // `document.activeElement` at the moment of the triggering click, since neither `DocumentList`
  // nor `DocumentRow` hand this shell a direct element reference. Restored on close by the
  // detail effect below (falling back to `folderPickerButtonEl` if nothing was captured, e.g. a
  // programmatic selection). Plain field, not `$state` — it is written and read imperatively,
  // never rendered.
  let detailTriggerEl = $state<HTMLElement | null>(null);

  function openTreeDrawer(): void {
    treeDrawerOpen = true;
  }

  function closeTreeDrawer(): void {
    treeDrawerOpen = false;
  }

  function closeDetail(): void {
    requestedDetailAction = null;
    context.closeDocument();
  }

  async function saveDocumentMetadata(patch: {
    name: string;
    description: string;
    tags: string[];
  }): Promise<boolean> {
    context.editError = null;
    await context.editSelectedDocument(patch);
    return context.editError === null;
  }

  /** Opens the detail panel for `doc` (a row's select button OR its kebab's "Delete document"
   *  item — this ONE function is reused for both, since the delete confirm lives in the detail
   *  panel, not the row). Captures the currently-focused element first (T042 focus-restore
   *  breadcrumb, see {@link detailTriggerEl}). */
  function selectDocumentFromRow(
    doc: LibraryDocument,
    action: 'remove' | 'delete' | null = null
  ): void {
    detailTriggerEl =
      document.activeElement instanceof HTMLElement
        ? document.activeElement
        : null;
    requestedDetailAction = action;
    context.selectDocument(doc.id);
  }

  /** Per-document delete gating for `DocumentList`'s `canDeleteDoc` prop. The document's
   *  backend-provided effective role is the sole source of truth, matching
   *  `LibraryContext.canDeleteSelected` for the currently selected document. */
  function canDeleteDoc(doc: LibraryDocument): boolean {
    return canDeleteDocument(doc);
  }

  /**
   * US4 (T053) — the open folder, but ONLY when it's a REAL folder (`null` for All/Unassigned) —
   * `DocumentList`'s `manageFolder` prop (threaded into `FolderManageBar`) and the folder Access
   * panel's subject.
   */
  const manageFolder: LibraryFolder | null = $derived(
    context.openFolderSelection.kind === 'folder'
      ? (context.openFolderNode?.folder ?? null)
      : null
  );
  const canBulkRemove = $derived(
    canRemoveDocumentsFromFolder(
      selectedDocuments,
      manageFolder,
      shell.current?.role ?? '',
      shell.user?.id ?? ''
    )
  );

  function canRemoveDoc(doc: LibraryDocument): boolean {
    const folder = manageFolder;
    return (
      folder !== null &&
      canRemoveFromFolder(
        doc,
        folder.permissions,
        shell.current?.role ?? '',
        shell.user?.id ?? ''
      )
    );
  }

  function documentUrl(doc: LibraryDocument): string {
    const path = `/w/${encodeURIComponent(workspaceId)}/documents/${encodeURIComponent(doc.id)}`;
    return new URL(path, window.location.origin).href;
  }

  function openDocument(doc: LibraryDocument): void {
    const tab = window.open(documentUrl(doc), '_blank');
    if (tab === null) {
      context.editError = m.library_view_popup_blocked();
      return;
    }
    tab.opener = null;
  }

  function copyDocumentLink(doc: LibraryDocument): void {
    void navigator.clipboard?.writeText?.(documentUrl(doc));
  }

  function setDocumentChecked(doc: LibraryDocument, checked: boolean): void {
    checkedDocumentIds = checked
      ? new Set([...checkedDocumentIds, doc.id])
      : new Set([...checkedDocumentIds].filter((id) => id !== doc.id));
  }

  function setAllVisibleChecked(checked: boolean): void {
    checkedDocumentIds = checked
      ? new Set(context.filteredDocuments.map((doc) => doc.id))
      : new Set();
  }

  function clearCheckedDocuments(): void {
    checkedDocumentIds = new Set();
  }

  type BulkAction = 'move' | 'remove' | 'delete';

  async function runBulkAction(
    action: BulkAction,
    targetFolderId?: string
  ): Promise<void> {
    const documents = [...selectedDocuments];
    const sourceFolder = manageFolder;
    const targetAllowed =
      action !== 'move' ||
      (targetFolderId !== undefined &&
        bulkMoveTargets.some((folder) => folder.id === targetFolderId));
    const actionAllowed =
      targetAllowed &&
      (action === 'move' ||
        (action === 'remove' && canBulkRemove) ||
        (action === 'delete' && canBulkDelete));
    if (documents.length === 0 || !actionAllowed) {
      return;
    }

    const outcomes: Record<string, LibraryMutationOutcome> = {};
    const fallbackErrors: Record<string, string> = {};
    bulkError = null;
    context.folderError = null;
    context.editError = null;
    bulkPending = true;
    bulkProgress = { current: 0, total: documents.length };

    try {
      for (const [index, doc] of documents.entries()) {
        bulkProgress = { current: index + 1, total: documents.length };
        let outcome: LibraryMutationOutcome;
        if (action === 'move' && targetFolderId !== undefined) {
          outcome = await context.moveDocumentToFolder(doc.id, targetFolderId, {
            refetch: false
          });
        } else if (action === 'remove' && sourceFolder !== null) {
          outcome = await context.removeDocumentFromFolder(
            sourceFolder.id,
            doc.id,
            { refetch: false }
          );
        } else {
          outcome = await context.deleteDocument(doc.id, { refetch: false });
        }
        outcomes[doc.id] = outcome;
      }

      await context.refreshDocuments();

      const refreshedDocuments =
        context.state.status === 'ready'
          ? new Map(context.state.documents.map((doc) => [doc.id, doc]))
          : new Map<string, LibraryDocument>();
      const failedIds: string[] = [];

      for (const doc of documents) {
        const outcome = outcomes[doc.id];
        const refreshed = refreshedDocuments.get(doc.id);
        let confirmed = outcome?.status === 'success';
        if (confirmed && action === 'move' && targetFolderId !== undefined) {
          const assignment = refreshed
            ? classifyDocumentAssignment(refreshed.folderIds)
            : null;
          confirmed =
            assignment?.kind === 'assigned' &&
            assignment.folderId === targetFolderId;
        } else if (confirmed && action === 'remove' && sourceFolder !== null) {
          confirmed =
            refreshed !== undefined &&
            !refreshed.folderIds.includes(sourceFolder.id);
        } else if (confirmed && action === 'delete') {
          confirmed = refreshed === undefined;
        }

        if (!confirmed) {
          failedIds.push(doc.id);
          fallbackErrors[doc.id] =
            outcome?.errors.map((error) => error.message).join('; ') ||
            m.library_bulk_server_not_confirmed();
        }
      }

      const visibleIds = new Set(
        context.filteredDocuments.map((doc) => doc.id)
      );
      checkedDocumentIds = new Set(
        failedIds.filter((id) => visibleIds.has(id))
      );

      const detailedId = context.selectedDocumentId;
      if (
        detailedId !== null &&
        documents.some((doc) => doc.id === detailedId) &&
        !failedIds.includes(detailedId) &&
        (action === 'delete' ||
          !context.filteredDocuments.some((doc) => doc.id === detailedId))
      ) {
        closeDetail();
      }

      if (failedIds.length > 0) {
        const details = documents
          .filter((doc) => failedIds.includes(doc.id))
          .map(
            (doc) =>
              `${doc.name}: ${fallbackErrors[doc.id] ?? m.library_bulk_server_not_confirmed()}`
          )
          .join(' ');
        bulkError = m.library_bulk_failure({
          failed: failedIds.length,
          total: documents.length,
          details
        });
      }
    } catch (error) {
      checkedDocumentIds = new Set(documents.map((doc) => doc.id));
      bulkError = m.library_bulk_failure({
        failed: documents.length,
        total: documents.length,
        details: error instanceof Error ? error.message : String(error)
      });
    } finally {
      bulkProgress = null;
      bulkPending = false;
    }
  }

  function openCreateFolderDialog(trigger: HTMLButtonElement): void {
    if (!canStartCreateFolder(context.canManageFoldersHere)) {
      return;
    }

    createFolderName = '';
    createFolderAttempted = false;
    createFolderTriggerEl = trigger;
    createFolderParentId = defaultCreateFolderParent(
      context.openFolderSelection,
      visibleFolderParents
    );
    createFolderDialogOpen = true;
  }

  function closeCreateFolderDialog(): void {
    if (context.folderMutationPending) {
      return;
    }

    createFolderDialogOpen = false;
  }

  async function submitCreateFolder(): Promise<void> {
    if (context.folderMutationPending) {
      return;
    }

    createFolderAttempted = true;
    if (!isValidCreateFolderName(createFolderName)) {
      return;
    }
    const name = createFolderName.trim();

    const parentId = resolveCreateFolderParent(
      createFolderParentId,
      visibleFolderParents
    );

    await context.createFolder(name, parentId);
    createFolderDialogOpen = false;
  }

  /** Returns every valid destination for moving one document. */
  function moveTargetsFor(doc: LibraryDocument): LibraryFolder[] {
    if (context.state.status !== 'ready') {
      return [];
    }

    return eligibleMoveTargets(
      doc,
      context.state.folders,
      shell.current?.role ?? ''
    );
  }

  function moveDocumentToFolder(doc: LibraryDocument, folderId: string): void {
    void context.moveDocumentToFolder(doc.id, folderId);
  }

  /**
   * US4 (T053) — offered "Remove from folder" gating for `context.selectedDocument`, scoped to
   * the CURRENTLY OPEN real folder (contracts/library-page.md "Document detail": "the document
   * leaves this folder only") — `false` whenever the open view isn't a real folder
   * ({@link manageFolder} `null`), nothing is selected, or the selected document does not belong
   * to the open folder. Reuses `canRemoveFromFolder` (`$lib/library`) — doc owner OR the open
   * folder's own `canRemove` OR workspace owner/admin.
   */
  function canRemoveFromSelected(): boolean {
    const doc = context.selectedDocument;
    const folder = manageFolder;
    if (doc === null || folder === null || !doc.folderIds.includes(folder.id)) {
      return false;
    }

    return canRemoveFromFolder(
      doc,
      folder.permissions,
      shell.current?.role ?? '',
      shell.user?.id ?? ''
    );
  }

  /** US4 (T053) — `DocumentDetail`'s `onRemoveFromFolder`: removes the selected document from
   *  the CURRENTLY OPEN real folder only (never the document itself — FR-018). No-op if the open
   *  view isn't a real folder or the document does not belong to it (defensive; unreachable via
   *  the gated affordance). */
  function removeSelectedFromFolder(): void {
    const doc = context.selectedDocument;
    const folder = manageFolder;
    if (doc === null || folder === null || !doc.folderIds.includes(folder.id)) {
      return;
    }

    closeDetail();
    void context.removeDocumentFromFolder(folder.id, doc.id);
  }

  /**
   * The workspace configuration's `features.documentGraphView` (openspec change
   * `document-graph-visualizer`, D12). Read HERE rather than in `LibraryContext`, which stays
   * config-free by design; a non-active config offers nothing.
   */
  const canBrowseGraph = $derived(
    config.state.status === 'active'
      ? config.state.resolved.features.documentGraphView
      : false
  );

  /** `DocumentDetail`'s `onBrowseGraph` (openspec change `document-graph-visualizer`, spec
   *  document-library-folders FR-024): navigates to the selected document's extracted-data
   *  route. `resolve()` (`$app/paths`, same precedent as `WorkspaceSwitcher.svelte`'s own
   *  `goto`) type-checks the route id against this app's real route manifest instead of a raw
   *  template string. No-op if nothing is selected (defensive; unreachable via the gated
   *  affordance, which only renders while a document is open in the detail panel). */
  function browseSelectedGraph(): void {
    const doc = context.selectedDocument;
    if (doc === null) return;
    void goto(
      resolve('/(app)/w/[workspaceId]/documents/[documentId]/graph', {
        workspaceId,
        documentId: doc.id
      })
    );
  }

  function deleteSelectedDocument(): void {
    const doc = context.selectedDocument;
    if (doc === null) {
      return;
    }

    closeDetail();
    void context.deleteDocument(doc.id);
  }

  // US4 (T053) — the folder Access panel's open/closed state (`DocumentList`'s
  // `onOpenFolderAccess` prop -> `openFolderAccess` below). Swaps `DocumentList` for
  // `FolderAccessPanel` in the SAME `.list-pane` region (design-notes.md "Access panel"; Cancel
  // returns to the list via `closeFolderAccess`).
  let accessPanelOpen = $state(false);
  let accessFolderId = $state<string | null>(null);

  function openFolderAccess(): void {
    const folder = manageFolder;
    if (folder === null) {
      return;
    }

    accessPanelOpen = !accessPanelOpen;
    if (!accessPanelOpen) {
      return;
    }
    void context.loadFolderAccess(folder.id);
    accessFolderId = folder.id;
  }

  function closeFolderAccess(): void {
    accessPanelOpen = false;
  }

  // Defensive auto-close: if the open folder ever stops being a real folder (deleted
  // server-side, or the member navigates away) while the Access panel is open, close it rather
  // than leaving it showing a panel for a folder that's no longer the open one.
  $effect(() => {
    const folderId = manageFolder?.id ?? null;
    if (folderId !== accessFolderId) {
      accessFolderId = folderId;
      if (accessPanelOpen && folderId !== null) {
        void context.loadFolderAccess(folderId);
      }
    }
    if (folderId === null) {
      accessPanelOpen = false;
    }
  });

  /** Saves the complete, implication-closed permission selection, including an empty set. */
  function assignAccessLevel(teamId: string, levels: PermissionLevel[]): void {
    const folder = manageFolder;
    if (folder === null) {
      return;
    }

    void context.assignTeamToFolder(folder.id, teamId, levels);
  }

  // Accessibility fix (Polish T057, FIX 3) — Tab-wrap containment idiom mirrored from
  // `MobileNavDrawer.svelte`'s `focusableSelector`/`handlePanelKeydown`: without it, a keyboard
  // user tabbing past the last focusable element inside either overlay reaches the
  // CSS-hidden-behind-the-scrim `.list-pane`, which is still in the a11y tree.
  const focusableSelector =
    'a[href], button:not([disabled]), input:not([disabled]), select:not([disabled]), textarea:not([disabled]), [tabindex]:not([tabindex="-1"])';

  function trapTabWithin(
    container: HTMLElement | undefined,
    event: KeyboardEvent
  ): void {
    if (event.key !== 'Tab' || !container) {
      return;
    }

    const focusable = Array.from(
      container.querySelectorAll<HTMLElement>(focusableSelector)
    );
    if (focusable.length === 0) {
      return;
    }

    const first = focusable[0];
    const last = focusable[focusable.length - 1];
    const active = document.activeElement;

    if (event.shiftKey && active === first) {
      event.preventDefault();
      last.focus();
    } else if (!event.shiftKey && active === last) {
      event.preventDefault();
      first.focus();
    }
  }

  function handleTreeDrawerKeydown(event: KeyboardEvent): void {
    if (event.key === 'Escape') {
      event.preventDefault();
      closeTreeDrawer();
      return;
    }

    trapTabWithin(treeDrawerEl, event);
  }

  // Dialog semantics for both overlays (same idiom as MobileNavDrawer.svelte):
  // moves focus in on open, locks body scroll while open, traps Tab within
  // the overlay (see `trapTabWithin` above), and restores focus + scroll on
  // close.
  $effect(() => {
    if (!treeDrawerOpen) {
      return;
    }

    const previousOverflow = document.body.style.overflow;
    document.body.style.overflow = 'hidden';
    treeDrawerEl?.focus();

    return () => {
      document.body.style.overflow = previousOverflow;
      // The folder-picker button is the drawer's sole opener, so it's
      // always the correct focus-restore target.
      folderPickerButtonEl?.focus();
    };
  });
</script>

<div class="document-library">
  {#if context.state.status === 'loading'}
    <p class="status-message" role="status">{m.library_loading()}</p>
  {:else if context.state.status === 'error'}
    {@const errorState = context.state}
    <div class="status-message error" role="alert">
      <p class="error-title">{m.library_error_title()}</p>
      <p class="error-detail">{errorState.message}</p>
      <button
        type="button"
        class="retry-button"
        onclick={() => errorState.retry()}
      >
        {m.library_retry()}
      </button>
    </div>
  {:else}
    <div class="panes">
      <aside class="tree-pane" aria-label={m.library_tree_region_label()}>
        <FolderTree
          nodes={context.tree}
          selection={context.openFolderSelection}
          onSelect={(selection) => context.openFolder(selection)}
          canManage={context.canManageFoldersHere}
          onNewFolder={openCreateFolderDialog}
        />
      </aside>

      <section class="list-pane" aria-label={m.library_list_region_label()}>
        <LoadingOverlay
          active={bulkPending || context.documentMutationPending}
          label={documentMutationLabel}
          testId="document-list-loading-overlay"
        >
          <div class="document-list-surface">
            <div class="list-header">
              <button
                type="button"
                class="folder-picker-button"
                bind:this={folderPickerButtonEl}
                onclick={openTreeDrawer}
              >
                <List size="1.125rem" aria-hidden="true" />
                {m.library_folder_picker_label()}
              </button>
            </div>
            <DocumentList
              selection={context.openFolderSelection}
              folderLabel={context.openFolderNode?.label ?? ''}
              documents={context.sortedDocuments}
              sortKey={context.documentSortKey}
              sortDirection={context.documentSortDirection}
              onSortChange={(key) => context.selectOrToggleDocumentSort(key)}
              onView={openDocument}
              searchText={context.searchText}
              onSearchChange={(text) => context.setSearchText(text)}
              hasUnfilteredDocuments={context.openFolderDocuments.length > 0}
              onSelectDocument={(doc) => selectDocumentFromRow(doc)}
              {canDeleteDoc}
              onRequestDeleteDocument={(doc) =>
                selectDocumentFromRow(doc, 'delete')}
              {canRemoveDoc}
              onRequestRemoveDocument={(doc) =>
                selectDocumentFromRow(doc, 'remove')}
              onCopyDocumentLink={copyDocumentLink}
              {manageFolder}
              canManageFolders={context.canManageFoldersHere}
              onRenameFolder={(newName) =>
                manageFolder && context.renameFolder(manageFolder.id, newName)}
              onOpenFolderAccess={openFolderAccess}
              onDeleteFolder={() =>
                manageFolder && context.deleteFolder(manageFolder.id)}
              addableFoldersFor={moveTargetsFor}
              onAddToFolder={moveDocumentToFolder}
              {checkedDocumentIds}
              onCheckedChange={setDocumentChecked}
              onSelectAll={setAllVisibleChecked}
              onClearChecked={clearCheckedDocuments}
              {bulkMoveTargets}
              {canBulkRemove}
              {canBulkDelete}
              onBulkMove={(folderId) => void runBulkAction('move', folderId)}
              onBulkRemove={() => void runBulkAction('remove')}
              onBulkDelete={() => void runBulkAction('delete')}
              folderError={bulkError ??
                context.folderError ??
                context.editError}
              folderMutationPending={context.folderMutationPending}
              permissionsOpen={accessPanelOpen}
              onRenameModeChange={(renaming) => {
                if (renaming) closeFolderAccess();
              }}
            >
              {#if accessPanelOpen && manageFolder}
                {#key manageFolder.id}
                  <FolderAccessPanel
                    folder={manageFolder}
                    assignments={context.folderTeams}
                    teams={context.workspaceTeams}
                    error={context.accessError}
                    pending={context.accessPending}
                    onClose={closeFolderAccess}
                    onAssign={assignAccessLevel}
                  />
                {/key}
              {/if}
            </DocumentList>
          </div>
        </LoadingOverlay>
      </section>

      {#if context.selectedDocument}
        <SlideOverPanel
          open={detailOpen}
          ariaLabel={m.library_detail_region_label()}
          testId="document-detail-panel"
          onClose={closeDetail}
          returnFocusTo={detailTriggerEl}
          focusKey={context.selectedDocument.id}
          panelClass="documents-detail-panel"
        >
          <DocumentDetail
            document={context.selectedDocument}
            currentUserId={context.currentUserId}
            currentNick={context.currentNick}
            canView={context.canViewSelected}
            canEdit={context.canEditSelected}
            canDelete={context.canDeleteSelected}
            viewPending={context.sourceFileState === 'checking'}
            onView={() =>
              context.selectedDocument &&
              openDocument(context.selectedDocument)}
            onEdit={saveDocumentMetadata}
            onDelete={deleteSelectedDocument}
            onClose={closeDetail}
            editError={context.editError}
            canRemoveFromFolder={canRemoveFromSelected()}
            onRemoveFromFolder={removeSelectedFromFolder}
            initialConfirm={requestedDetailAction}
            {canBrowseGraph}
            onBrowseGraph={browseSelectedGraph}
          />
        </SlideOverPanel>
      {/if}
    </div>

    {#if treeDrawerOpen}
      <button
        type="button"
        class="scrim"
        aria-hidden="true"
        tabindex="-1"
        onclick={closeTreeDrawer}
      ></button>
      <div
        class="tree-drawer"
        role="dialog"
        aria-modal="true"
        aria-label={m.library_tree_region_label()}
        tabindex="-1"
        bind:this={treeDrawerEl}
        onkeydown={handleTreeDrawerKeydown}
      >
        <div class="overlay-header">
          <span class="overlay-title">{m.library_tree_region_label()}</span>
          <button
            type="button"
            class="icon-button"
            aria-label={m.library_folder_drawer_close()}
            onclick={closeTreeDrawer}
          >
            <X size="1.125rem" aria-hidden="true" />
          </button>
        </div>
        <div class="tree-drawer-body">
          <FolderTree
            nodes={context.tree}
            selection={context.openFolderSelection}
            onSelect={(selection) => {
              context.openFolder(selection);
              closeTreeDrawer();
            }}
            canManage={context.canManageFoldersHere}
            onNewFolder={openCreateFolderDialog}
          />
        </div>
      </div>
    {/if}

    {#if createFolderDialogOpen && context.canManageFoldersHere}
      <Modal
        ariaLabelledby="create-folder-title"
        returnFocusTo={createFolderTriggerEl}
        onClose={closeCreateFolderDialog}
        testId="create-folder-dialog"
      >
        <form
          class="create-folder-form"
          onsubmit={(event) => {
            event.preventDefault();
            void submitCreateFolder();
          }}
        >
          <div class="create-folder-header">
            <h2 id="create-folder-title">{m.library_folder_create_title()}</h2>
            <button
              type="button"
              class="create-folder-close"
              aria-label={m.library_folder_create_close()}
              disabled={context.folderMutationPending}
              onclick={closeCreateFolderDialog}
            >
              <X size="1rem" aria-hidden="true" />
            </button>
          </div>

          <div class="create-folder-body">
            <label for="create-folder-name"
              >{m.library_folder_name_label()}</label
            >
            <input
              id="create-folder-name"
              data-modal-initial-focus
              data-testid="create-folder-name"
              type="text"
              placeholder={m.library_folder_create_placeholder()}
              maxlength={CREATE_FOLDER_MAX_NAME_LENGTH + 1}
              required
              aria-invalid={createFolderValidationError ? 'true' : undefined}
              aria-describedby={createFolderValidationError
                ? 'create-folder-name-error'
                : undefined}
              disabled={context.folderMutationPending}
              bind:value={createFolderName}
              oninput={() => (createFolderAttempted = true)}
            />
            {#if createFolderValidationError}
              <p
                id="create-folder-name-error"
                class="create-folder-error"
                role="alert"
              >
                {createFolderValidationError}
              </p>
            {/if}

            <label for="create-folder-parent"
              >{m.library_folder_parent_label()}</label
            >
            <div class="create-folder-select-wrap">
              <Folder class="create-folder-select-icon" aria-hidden="true" />
              <select
                id="create-folder-parent"
                data-testid="create-folder-parent"
                disabled={context.folderMutationPending}
                bind:value={createFolderParentId}
              >
                <option value={WORKSPACE_ROOT_PARENT_VALUE}
                  >{m.library_folder_parent_root()}</option
                >
                {#each visibleFolderParents as folder (folder.id)}
                  <option value={folder.id}>{folder.name}</option>
                {/each}
              </select>
              <span class="create-folder-select-caret" aria-hidden="true">
                <CaretDown size="0.75rem" />
              </span>
            </div>
            <p class="create-folder-hint">
              {selectedCreateFolderParent
                ? m.library_folder_parent_hint_nested({
                    name: selectedCreateFolderParent.name
                  })
                : m.library_folder_parent_hint_root()}
            </p>
          </div>

          <div class="create-folder-footer">
            <button
              type="button"
              class="create-folder-cancel"
              disabled={context.folderMutationPending}
              onclick={closeCreateFolderDialog}
            >
              {m.library_action_cancel()}
            </button>
            <button
              type="submit"
              class="create-folder-submit"
              data-testid="create-folder-submit"
              disabled={!createFolderNameValid || context.folderMutationPending}
            >
              {m.library_folder_create_action()}
            </button>
          </div>
        </form>
      </Modal>
    {/if}
  {/if}
</div>

<style>
  .document-library {
    display: flex;
    flex-direction: column;
    height: 100%;
    min-height: 0;
  }

  .status-message {
    display: flex;
    flex: 1;
    flex-direction: column;
    align-items: center;
    justify-content: center;
    gap: 0.75rem;
    padding: clamp(3rem, 10vh, 6rem) var(--space-page);
    text-align: center;
    color: var(--color-text-muted);
  }

  .status-message.error {
    color: var(--color-text);
  }

  .error-title {
    margin: 0;
    font-weight: 600;
    color: var(--color-text);
  }

  .error-detail {
    margin: 0;
    max-width: 30rem;
    color: var(--color-text-muted);
  }

  .retry-button {
    padding: 0.5rem 1rem;
    border: 1px solid var(--color-accent-line);
    border-radius: var(--radius-control);
    background: var(--color-accent-soft);
    color: var(--color-accent);
    font: inherit;
    font-weight: 600;
    cursor: pointer;
  }

  .retry-button:hover {
    background: var(--color-accent-line);
  }

  .retry-button:focus-visible {
    outline: none;
    box-shadow: var(--focus-ring-accent);
  }

  .panes {
    display: flex;
    flex: 1;
    min-height: 0;
    position: relative;
    overflow: hidden;
  }

  .tree-pane {
    display: flex;
    flex-direction: column;
    width: 13.5rem; /* 216px */
    flex-shrink: 0;
    min-height: 0;
    overflow: hidden;
    background: var(--color-bg);
    border-inline-end: 1px solid var(--color-border);
  }

  .list-pane {
    display: flex;
    flex: 1;
    min-width: 0;
    flex-direction: column;
    min-height: 0;
  }

  .document-list-surface {
    display: flex;
    flex: 1;
    min-width: 0;
    min-height: 0;
    flex-direction: column;
  }

  .list-header {
    display: none;
    flex-shrink: 0;
    padding: 0.5rem var(--space-page);
    border-block-end: 1px solid var(--color-border-soft);
  }

  .folder-picker-button {
    display: inline-flex;
    align-items: center;
    gap: 0.5rem;
    padding: 0.375rem 0.75rem;
    border: 1px solid var(--color-border);
    border-radius: var(--radius-control);
    background: var(--color-surface);
    color: var(--color-text);
    font: inherit;
    cursor: pointer;
  }

  .folder-picker-button:hover {
    background: var(--color-hover);
  }

  .folder-picker-button:focus-visible {
    outline: none;
    box-shadow: var(--focus-ring-accent);
  }

  .scrim {
    position: fixed;
    inset: 0;
    z-index: 40;
    border: 0;
    padding: 0;
    background: var(--color-overlay);
    cursor: pointer;
  }

  .tree-drawer {
    position: fixed;
    inset-block: 0;
    inset-inline-start: 0;
    z-index: 41;
    display: flex;
    flex-direction: column;
    width: 17.5rem; /* 280px */
    background: var(--color-sidebar);
    border-inline-end: 1px solid var(--color-border);
  }

  .tree-drawer-body {
    flex: 1;
    min-height: 0;
    overflow-y: auto;
  }

  .overlay-header {
    display: flex;
    flex-shrink: 0;
    align-items: center;
    justify-content: space-between;
    gap: 0.5rem;
    height: 3.25rem;
    padding: 0 0.75rem 0 1rem;
    border-block-end: 1px solid var(--color-border);
    color: var(--color-text);
    font-size: 0.8125rem;
    font-weight: 600;
  }

  .icon-button {
    display: inline-flex;
    flex-shrink: 0;
    align-items: center;
    justify-content: center;
    width: 2.25rem;
    height: 2.25rem;
    min-height: 0;
    padding: 0;
    border: 0;
    border-radius: var(--radius-control);
    background: transparent;
    color: var(--color-text-muted);
    cursor: pointer;
    transition: background-color 0.1s ease;
  }

  .icon-button:hover {
    background: var(--color-hover);
  }

  .icon-button:focus-visible {
    outline: none;
    box-shadow: var(--focus-ring-accent);
  }

  .create-folder-form {
    display: flex;
    flex-direction: column;
  }

  .create-folder-header {
    display: flex;
    align-items: center;
    padding: 1.125rem 1.25rem 1rem;
    border-block-end: 1px solid var(--color-border-soft);
  }

  .create-folder-header h2 {
    flex: 1;
    margin: 0;
    color: var(--color-text);
    font-size: 0.9375rem;
    font-weight: 600;
  }

  .create-folder-close {
    display: inline-flex;
    align-items: center;
    justify-content: center;
    width: 1.5rem;
    height: 1.5rem;
    min-height: 0;
    padding: 0;
    border: 0;
    border-radius: 0.25rem;
    background: transparent;
    color: var(--color-text-faint);
    cursor: pointer;
  }

  .create-folder-close:not(:disabled):hover {
    background: var(--color-hover);
  }

  .create-folder-close:disabled {
    cursor: not-allowed;
    opacity: 0.6;
  }

  .create-folder-body {
    padding: 1.25rem 1.25rem 0.5rem;
  }

  .create-folder-body label {
    display: block;
    margin-block-end: 0.375rem;
    color: var(--color-text-faint);
    font-family: var(--font-mono);
    font-size: 0.65625rem;
    font-weight: 600;
    letter-spacing: 0.07em;
    text-transform: uppercase;
  }

  .create-folder-body label:not(:first-child) {
    margin-block-start: 1rem;
  }

  .create-folder-body input,
  .create-folder-body select {
    width: 100%;
    min-height: 2.5rem;
    border: 1px solid var(--color-border);
    border-radius: var(--radius-control);
    background: var(--color-bg);
    color: var(--color-text);
    font-size: 0.8125rem;
  }

  .create-folder-body input {
    padding: 0.5625rem 0.75rem;
  }

  .create-folder-body input::placeholder {
    color: var(--color-text-faint);
  }

  .create-folder-body input:focus,
  .create-folder-body select:focus {
    border-color: var(--color-accent);
    outline: none;
    box-shadow: var(--focus-ring-accent);
  }

  .create-folder-body input[aria-invalid='true'] {
    border-color: var(--color-danger);
  }

  .create-folder-select-wrap {
    position: relative;
  }

  .create-folder-select-wrap select {
    appearance: none;
    padding: 0.5625rem 2rem;
    cursor: pointer;
  }

  .create-folder-select-wrap :global(.create-folder-select-icon),
  .create-folder-select-caret {
    position: absolute;
    inset-block-start: 50%;
    z-index: 1;
    display: inline-flex;
    align-items: center;
    justify-content: center;
    color: var(--color-text-faint);
    pointer-events: none;
    transform: translateY(-50%);
  }

  .create-folder-select-wrap :global(.create-folder-select-icon) {
    inset-inline-start: 0.6875rem;
    width: 0.875rem;
    height: 0.875rem;
  }

  .create-folder-select-caret {
    inset-inline-end: 0.6875rem;
  }

  .create-folder-error,
  .create-folder-hint {
    margin: 0.5rem 0 0;
    font-size: 0.71875rem;
    line-height: 1.5;
  }

  .create-folder-error {
    color: var(--color-danger);
  }

  .create-folder-hint {
    color: var(--color-text-faint);
  }

  .create-folder-footer {
    display: flex;
    justify-content: flex-end;
    gap: 0.5rem;
    padding: 1rem 1.25rem 1.25rem;
  }

  .create-folder-footer button {
    min-height: 0;
    padding: 0.4375rem 1rem;
    border-radius: var(--radius-control);
    font-size: 0.8125rem;
    font-weight: 600;
    cursor: pointer;
  }

  .create-folder-cancel {
    border: 1px solid var(--color-border);
    background: transparent;
    color: var(--color-text-muted);
  }

  .create-folder-submit {
    border: 0;
    background: var(--color-accent);
    color: var(--color-accent-contrast);
  }

  .create-folder-footer button:disabled {
    background: var(--color-border);
    color: var(--color-text-faint);
    cursor: not-allowed;
  }

  .create-folder-footer button:not(:disabled):hover {
    filter: brightness(1.05);
  }

  /* <=900px (--breakpoint-sidebar, 56.25rem): tree and detail panes leave
     the flow; the list gains a folder-picker button; drawer/overlay take
     over. Literal px per src/app.css's note (media queries can't read
     custom properties). */
  @media (max-width: 56.25rem) {
    .tree-pane {
      display: none;
    }

    .list-header {
      display: block;
    }
  }

  /* >900px: no drawer/overlay, ever. */
  @media (min-width: 56.2501rem) {
    .scrim,
    .tree-drawer {
      display: none;
    }
  }

  /* <=1100px (68.75rem): reserved for the folder-management label collapse
     owned by a later DocumentList story component (T025+); no rule needed
     in this shell yet. */
</style>
