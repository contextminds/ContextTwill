<script lang="ts">
  /**
   * DocumentList — renders the document library's list-pane content for the currently open
   * folder/view (feature 009-document-library-folders, T022, extended T029; contracts/
   * library-page.md "Document list", design-notes.md "Document list", data-model.md D-013).
   * `documents` is already the fully-resolved slice to render (in US1 that is
   * `LibraryContext.openFolderDocuments`; in US2 it is `LibraryContext.filteredDocuments`,
   * already narrowed by search/tag) — this component performs NO filtering itself, it only
   * renders the search/tag-filter CONTROLS (US2) and the resulting rows / empty / no-match
   * state.
   *
   * Renders:
   * - The folder-title row: an `<h2>` with `folderLabel`, `FolderManageBar` (T053, US4 — Rename/
   *   Access/Delete, owner/admin only, real folders only; structurally absent for the two
   *   special views or a non-admin viewer, `FolderManageBar`'s own gating), and a `{n} docs`
   *   count pill.
   * - US2: a search input (leading MagnifyingGlass + clear X) and tag-filter pills (one per
   *   `tagUniverse` entry + a Clear-filters pill), design-notes.md "Document list" — Search /
   *   Tag filter.
   * - The sortable Name / Created column header + one `DocumentRow` per document, when
   *   `documents` is non-empty. Ordering remains the caller's responsibility.
   * - Exactly one of THREE distinct empty states (D-013), based on `documents`/
   *   `hasUnfilteredDocuments`:
   *   - `no-match` (US2, FR-021): `documents.length === 0 && hasUnfilteredDocuments === true` —
   *     the open folder had documents before the active search/tag filter narrowed it to zero.
   *   - `empty-folder`: `documents.length === 0 && hasUnfilteredDocuments === false &&
   *     selection.kind !== 'all'` — the open folder (or Unassigned) genuinely has zero
   *     documents.
   *   - `empty-all`: same, but `selection.kind === 'all'` — the whole workspace library is
   *     empty.
   *
   * Props:
   * - `selection`: the open folder/view selection — used only to distinguish the empty-folder
   *   vs empty-All state (D-013); row rendering itself doesn't care which view is open.
   * - `folderLabel`: the open folder/view's label, verbatim (already localized upstream for the
   *   two special views).
   * - `documents`: the already-resolved documents to render (US1: open folder's slice; US2:
   *   filtered slice).
   * - `onView`: forwarded to each `DocumentRow`'s view (open-in-new-tab) button and its kebab's
   *   matching menu item.
   * - `searchText`/`onSearchChange` (US2, default `''`): the search input's controlled value +
   *   change callback.
   * - `tagUniverse`/`activeTags`/`onToggleTag` (US2, default `[]`): the open folder's tag
   *   filter-pill universe, which are active, and the toggle callback.
   * - `onClearFilters` (US2): resets both search text and tag selection; also wired to the
   *   no-match empty state's Clear-filters button.
   * - `hasUnfilteredDocuments` (US2, default `false`): whether the open folder had >=1 document
   *   BEFORE search/tag narrowing — distinguishes `no-match` from a genuinely empty folder.
   * - `onSelectDocument` (US3, T042): forwarded to each `DocumentRow`'s `onSelect` — opens the
   *   detail panel for that row's document.
   * - `canDeleteDoc` (US3, T042): per-document delete-gating predicate, applied to each row to
   *   produce `DocumentRow`'s `canDelete` prop (controls whether its kebab offers "Delete
   *   document"). Optional — rows default to not-deletable when omitted.
   * - `onRequestDeleteDocument` (US3, T042): forwarded to each `DocumentRow`'s
   *   `onRequestDelete` — the kebab's "Delete document" action. This component performs no
   *   deletion itself; the confirm strip lives in `DocumentDetail` (ONE shared confirm
   *   implementation).
   * - `manageFolder`/`canManageFolders` (US4, T053, default `null`/`false`): the open REAL
   *   folder (`null` for All/Unassigned) and owner/admin gating, threaded straight into
   *   `FolderManageBar`'s `folder`/`canManage` props — this component performs no gating of its
   *   own, `FolderManageBar` decides its own (structural) absence.
   * - `onRenameFolder`/`onOpenFolderAccess`/`onDeleteFolder` (US4, T053): forwarded
   *   to `FolderManageBar`'s matching callbacks.
   * - `addableFoldersFor` (US4, T053): per-document candidate-folder function forwarded to each
   *   `DocumentRow`'s `addableFolders` prop (the row kebab's "Add to folder" picker) — optional,
   *   rows default to no addable folders (no "Add to folder" item) when omitted.
   * - `onAddToFolder` (US4, T053): forwarded to each `DocumentRow`'s `onAddToFolder`.
   * - `folderError` (optional, default `null` — review fix, US4 truthful-failure follow-up,
   *   Constitution II): `LibraryContext.folderError`, the truthful failure from the caller's
   *   most recent folder/membership mutation (create/rename/nest/delete folder, add/remove
   *   document). Rendered as a `folder-error-banner` (`role="alert"`) near the folder-title row
   *   when non-empty — the ONE visible surface for all six mutation kinds (avoids double-
   *   rendering the same message that `FolderManageBar`'s own optional `error` prop could also
   *   show; this component intentionally does NOT feed that prop). A single shared surface is
   *   simplest and covers `createFolder` (triggered from `FolderTree`, not this bar, so it has
   *   no other natural surface) as well as add/remove-document (triggered from a row kebab or
   *   the detail panel, not the manage bar either).
   * - `folderMutationPending` (optional, default `false` — same follow-up):
   *   `LibraryContext.folderMutationPending`, forwarded to `FolderManageBar`'s `pending` prop
   *   (disables rename-save / delete-confirm / nest-select while a folder mutation triggered
   *   from the bar is in flight).
   * - `sortKey`/`sortDirection`/`onSortChange`: controlled presentation state and activation
   *   callback for the sortable Name and Created headings; this component does not reorder rows.
   */
  import { tick, type Snippet } from 'svelte';
  import { m } from '$lib/paraglide/messages';
  import {
    CaretDown,
    Check,
    Folder,
    MagnifyingGlass,
    Trash,
    X
  } from '$lib/components/icons';
  import ActionButton from '$lib/components/common/ActionButton.svelte';
  import MenuButton from '$lib/components/common/MenuButton.svelte';
  import MenuDivider from '$lib/components/common/MenuDivider.svelte';
  import Popup from '$lib/components/common/Popup.svelte';
  import SortableColumnHeading from '$lib/components/common/SortableColumnHeading.svelte';
  import type {
    DocumentSortDirection,
    DocumentSortKey,
    LibraryDocument,
    LibraryFolder,
    LibraryOpenFolderSelection
  } from '$lib/library';
  import DocumentRow from './DocumentRow.svelte';
  import ConfirmStrip from '$lib/components/common/ConfirmStrip.svelte';
  import EmptyState from './EmptyState.svelte';
  import FolderManageBar from './FolderManageBar.svelte';

  let {
    selection,
    folderLabel,
    documents,
    onView,
    searchText = '',
    onSearchChange,
    hasUnfilteredDocuments = false,
    onSelectDocument,
    canDeleteDoc,
    onRequestDeleteDocument,
    canRemoveDoc,
    onRequestRemoveDocument,
    onCopyDocumentLink,
    manageFolder = null,
    canManageFolders = false,
    onRenameFolder,
    onOpenFolderAccess,
    onDeleteFolder,
    addableFoldersFor,
    onAddToFolder,
    folderError = null,
    folderMutationPending = false,
    checkedDocumentIds,
    onCheckedChange,
    onSelectAll,
    onClearChecked,
    bulkMoveTargets = [],
    canBulkRemove = false,
    canBulkDelete = false,
    onBulkMove,
    onBulkRemove,
    onBulkDelete,
    permissionsOpen = false,
    onRenameModeChange,
    sortKey = 'created',
    sortDirection = 'descending',
    onSortChange,
    children
  }: {
    selection: LibraryOpenFolderSelection;
    folderLabel: string;
    documents: LibraryDocument[];
    onView?: (doc: LibraryDocument) => void;
    searchText?: string;
    onSearchChange?: (text: string) => void;
    hasUnfilteredDocuments?: boolean;
    onSelectDocument?: (doc: LibraryDocument) => void;
    canDeleteDoc?: (doc: LibraryDocument) => boolean;
    onRequestDeleteDocument?: (doc: LibraryDocument) => void;
    canRemoveDoc?: (doc: LibraryDocument) => boolean;
    onRequestRemoveDocument?: (doc: LibraryDocument) => void;
    onCopyDocumentLink?: (doc: LibraryDocument) => void;
    manageFolder?: LibraryFolder | null;
    canManageFolders?: boolean;
    onRenameFolder?: (newName: string) => void;
    onOpenFolderAccess?: () => void;
    onDeleteFolder?: () => void;
    addableFoldersFor?: (doc: LibraryDocument) => LibraryFolder[];
    onAddToFolder?: (doc: LibraryDocument, folderId: string) => void;
    folderError?: string | null;
    folderMutationPending?: boolean;
    checkedDocumentIds?: ReadonlySet<string>;
    onCheckedChange?: (doc: LibraryDocument, checked: boolean) => void;
    onSelectAll?: (checked: boolean) => void;
    onClearChecked?: () => void;
    bulkMoveTargets?: LibraryFolder[];
    canBulkRemove?: boolean;
    canBulkDelete?: boolean;
    onBulkMove?: (folderId: string) => void;
    onBulkRemove?: () => void;
    onBulkDelete?: () => void;
    permissionsOpen?: boolean;
    onRenameModeChange?: (renaming: boolean) => void;
    sortKey?: DocumentSortKey;
    sortDirection?: DocumentSortDirection;
    onSortChange?: (key: DocumentSortKey) => void;
    children?: Snippet;
  } = $props();

  const isNoMatch = $derived(
    documents.length === 0 && hasUnfilteredDocuments === true
  );
  const isEmpty = $derived(documents.length === 0 && !isNoMatch);
  const selectedCount = $derived(checkedDocumentIds?.size ?? 0);
  const allVisibleSelected = $derived(
    documents.length > 0 &&
      documents.every((doc) => checkedDocumentIds?.has(doc.id) === true)
  );
  const someVisibleSelected = $derived(
    documents.some((doc) => checkedDocumentIds?.has(doc.id) === true)
  );
  const hasBulkActions = $derived(
    bulkMoveTargets.length > 0 || canBulkRemove || canBulkDelete
  );
  let renamingFolder = $state(false);
  let selectAllEl: HTMLInputElement | undefined = $state();
  let bulkButtonEl: HTMLButtonElement | undefined = $state();
  let firstBulkActionEl: HTMLButtonElement | undefined = $state();
  let firstBulkFolderEl: HTMLButtonElement | undefined = $state();
  let bulkMenuOpen = $state(false);
  let bulkMovePickerOpen = $state(false);
  let bulkConfirmation = $state<'remove' | 'delete' | null>(null);

  $effect(() => {
    if (selectAllEl) {
      selectAllEl.indeterminate = someVisibleSelected && !allVisibleSelected;
    }
  });

  $effect(() => {
    if (selectedCount === 0) {
      bulkMenuOpen = false;
      bulkMovePickerOpen = false;
      bulkConfirmation = null;
    }
  });

  async function focusFirstBulkItem(): Promise<void> {
    await tick();
    firstBulkActionEl?.focus();
  }

  async function openBulkMovePicker(): Promise<void> {
    bulkMovePickerOpen = true;
    await tick();
    firstBulkFolderEl?.focus();
  }

  function closeBulkMenu(): void {
    bulkMovePickerOpen = false;
  }

  function requestBulkConfirmation(action: 'remove' | 'delete'): void {
    bulkMenuOpen = false;
    bulkConfirmation = action;
  }

  function commitBulkMove(folderId: string): void {
    bulkMenuOpen = false;
    bulkMovePickerOpen = false;
    onBulkMove?.(folderId);
  }

  function commitBulkConfirmation(): void {
    const action = bulkConfirmation;
    bulkConfirmation = null;
    if (action === 'remove') {
      onBulkRemove?.();
    } else if (action === 'delete') {
      onBulkDelete?.();
    }
  }

  function sortAccessibleLabel(key: DocumentSortKey): string {
    if (key === 'name') {
      if (sortKey !== key) return m.library_sort_name_inactive();
      return sortDirection === 'ascending'
        ? m.library_sort_name_ascending()
        : m.library_sort_name_descending();
    }

    if (sortKey !== key) return m.library_sort_created_inactive();
    return sortDirection === 'ascending'
      ? m.library_sort_created_ascending()
      : m.library_sort_created_descending();
  }
</script>

{#snippet folderMenuIcon()}
  <Folder />
{/snippet}

{#snippet trashMenuIcon()}
  <Trash />
{/snippet}

<div class="document-list">
  <div class="title-row" class:renaming-folder={renamingFolder}>
    <h2 class="title" data-testid="doc-list-title">{folderLabel}</h2>
    <FolderManageBar
      folder={manageFolder}
      canManage={canManageFolders}
      onRename={(newName) => onRenameFolder?.(newName)}
      onOpenAccess={() => onOpenFolderAccess?.()}
      accessOpen={permissionsOpen}
      onDelete={() => onDeleteFolder?.()}
      bind:renaming={renamingFolder}
      onRenamingChange={(renaming) => {
        onRenameModeChange?.(renaming);
      }}
      pending={folderMutationPending}
    />
    {#if selectedCount > 0}
      <div class="bulk-controls" data-testid="document-bulk-controls">
        <span class="bulk-count" aria-live="polite">
          {m.library_bulk_selected({ count: selectedCount })}
        </span>
        <ActionButton
          tone="neutral"
          appearance="outline"
          class="bulk-cancel"
          data-testid="document-bulk-cancel"
          onclick={() => onClearChecked?.()}
        >
          {m.library_action_cancel()}
        </ActionButton>
        <div class="bulk-menu-anchor">
          <ActionButton
            tone="friendly"
            appearance="solid"
            class="bulk-button"
            data-testid="document-bulk-actions"
            aria-haspopup="menu"
            aria-expanded={bulkMenuOpen}
            disabled={!hasBulkActions}
            bind:element={bulkButtonEl}
          >
            {m.library_bulk_actions()}
            <CaretDown size="0.6875rem" aria-hidden="true" />
          </ActionButton>
          <Popup
            anchor={bulkButtonEl}
            bind:open={bulkMenuOpen}
            gap={4}
            width="12rem"
            role="menu"
            ariaLabel={m.library_bulk_actions()}
            testId="document-bulk-menu"
            onOpen={() => void focusFirstBulkItem()}
            onClose={closeBulkMenu}
          >
            <div class="bulk-menu">
              {#if bulkMovePickerOpen}
                {#each bulkMoveTargets as folder, index (folder.id)}
                  {#if index === 0}
                    <MenuButton
                      icon={folderMenuIcon}
                      data-testid={`document-bulk-move-target-${folder.id}`}
                      bind:element={firstBulkFolderEl}
                      onclick={() => commitBulkMove(folder.id)}
                    >
                      {folder.name}
                    </MenuButton>
                  {:else}
                    <MenuButton
                      icon={folderMenuIcon}
                      data-testid={`document-bulk-move-target-${folder.id}`}
                      onclick={() => commitBulkMove(folder.id)}
                    >
                      {folder.name}
                    </MenuButton>
                  {/if}
                {/each}
              {:else}
                {#if bulkMoveTargets.length > 0}
                  <MenuButton
                    icon={folderMenuIcon}
                    bind:element={firstBulkActionEl}
                    onclick={() => void openBulkMovePicker()}
                  >
                    {m.library_add_to_folder()}
                  </MenuButton>
                {/if}
                {#if canBulkRemove}
                  {#if bulkMoveTargets.length > 0}
                    <MenuDivider />
                    <MenuButton
                      tone="danger"
                      icon={trashMenuIcon}
                      onclick={() => requestBulkConfirmation('remove')}
                    >
                      {m.library_bulk_remove_from_folder()}
                    </MenuButton>
                  {:else}
                    <MenuButton
                      tone="danger"
                      icon={trashMenuIcon}
                      bind:element={firstBulkActionEl}
                      onclick={() => requestBulkConfirmation('remove')}
                    >
                      {m.library_bulk_remove_from_folder()}
                    </MenuButton>
                  {/if}
                {/if}
                {#if canBulkDelete}
                  {#if bulkMoveTargets.length > 0 || canBulkRemove}
                    <MenuDivider />
                    <MenuButton
                      tone="danger"
                      icon={trashMenuIcon}
                      onclick={() => requestBulkConfirmation('delete')}
                    >
                      {m.library_bulk_delete()}
                    </MenuButton>
                  {:else}
                    <MenuButton
                      tone="danger"
                      icon={trashMenuIcon}
                      bind:element={firstBulkActionEl}
                      onclick={() => requestBulkConfirmation('delete')}
                    >
                      {m.library_bulk_delete()}
                    </MenuButton>
                  {/if}
                {/if}
              {/if}
            </div>
          </Popup>
        </div>
      </div>
    {:else}
      <span class="count-pill" data-testid="doc-list-count"
        >{m.library_document_count({ count: documents.length })}</span
      >
    {/if}
  </div>

  {#if folderError}
    <p
      class="folder-error-banner"
      data-testid="folder-error-banner"
      role="alert"
    >
      {folderError}
    </p>
  {/if}

  {#if bulkConfirmation === 'remove'}
    <div
      class="bulk-confirmation"
      data-testid="document-bulk-remove-confirmation"
    >
      <ConfirmStrip
        tone="amber"
        title={m.library_bulk_remove_confirm_title({ count: selectedCount })}
        message={m.library_bulk_remove_confirm_message({
          folderName: manageFolder?.name ?? folderLabel
        })}
        confirmLabel={m.library_bulk_remove_confirm_action()}
        onConfirm={commitBulkConfirmation}
        onCancel={() => (bulkConfirmation = null)}
      />
    </div>
  {:else if bulkConfirmation === 'delete'}
    <div
      class="bulk-confirmation"
      data-testid="document-bulk-delete-confirmation"
    >
      <ConfirmStrip
        tone="danger"
        title={m.library_bulk_delete_confirm_title({ count: selectedCount })}
        message={m.library_bulk_delete_confirm_message({
          count: selectedCount
        })}
        confirmLabel={m.library_bulk_delete_confirm_action()}
        onConfirm={commitBulkConfirmation}
        onCancel={() => (bulkConfirmation = null)}
      />
    </div>
  {/if}

  {@render children?.()}

  <div class="filters-row">
    <div class="search-field">
      <MagnifyingGlass class="search-icon" aria-hidden="true" />
      <input
        type="text"
        class="search-input"
        data-testid="doc-list-search"
        placeholder={m.library_search_placeholder()}
        aria-label={m.library_search_placeholder()}
        value={searchText}
        oninput={(event) =>
          onSearchChange?.((event.currentTarget as HTMLInputElement).value)}
      />
      {#if searchText !== ''}
        <button
          type="button"
          class="search-clear"
          data-testid="doc-list-search-clear"
          aria-label={m.library_search_clear()}
          onclick={() => onSearchChange?.('')}
        >
          <X size="0.75rem" aria-hidden="true" />
        </button>
      {/if}
    </div>
  </div>

  {#if isNoMatch}
    <div data-testid="doc-list-no-match">
      <EmptyState
        variant="no-match"
        onClearFilters={() => onSearchChange?.('')}
      />
    </div>
  {:else if isEmpty}
    <EmptyState
      variant={selection.kind === 'all' ? 'empty-all' : 'empty-folder'}
    />
  {:else}
    <div class="list-header" data-testid="doc-list-header">
      <label class="select-all-control">
        <input
          type="checkbox"
          data-testid="document-select-all"
          checked={allVisibleSelected}
          aria-label={allVisibleSelected
            ? m.library_document_clear_all()
            : m.library_document_select_all()}
          bind:this={selectAllEl}
          onchange={(event) => onSelectAll?.(event.currentTarget.checked)}
        />
        <span class="select-all-visual" aria-hidden="true">
          <Check size="0.5625rem" />
        </span>
      </label>
      <div class="col-name">
        <SortableColumnHeading
          label={m.library_column_name()}
          active={sortKey === 'name'}
          direction={sortDirection}
          accessibleLabel={sortAccessibleLabel('name')}
          onActivate={() => onSortChange?.('name')}
        />
      </div>
      <div class="col-created">
        <SortableColumnHeading
          label={m.library_column_created()}
          active={sortKey === 'created'}
          direction={sortDirection}
          accessibleLabel={sortAccessibleLabel('created')}
          onActivate={() => onSortChange?.('created')}
        />
      </div>
      <span class="col-actions" aria-hidden="true"></span>
    </div>
    <div class="rows" role="list" data-testid="doc-list-rows">
      {#each documents as doc (doc.id)}
        <DocumentRow
          {doc}
          {onView}
          onSelect={onSelectDocument}
          canDelete={canDeleteDoc?.(doc) ?? false}
          onRequestDelete={onRequestDeleteDocument}
          canRemove={canRemoveDoc?.(doc) ?? false}
          onRequestRemove={onRequestRemoveDocument}
          onCopyLink={onCopyDocumentLink}
          addableFolders={addableFoldersFor?.(doc) ?? []}
          {onAddToFolder}
          checked={checkedDocumentIds?.has(doc.id) ?? false}
          {onCheckedChange}
        />
      {/each}
    </div>
  {/if}
</div>

<style>
  .document-list {
    --library-list-inline-space: 1.125rem;

    display: flex;
    flex: 1;
    flex-direction: column;
    min-height: 0;
    overflow-y: auto;
  }

  .title-row {
    display: flex;
    flex-shrink: 0;
    flex-wrap: wrap;
    align-items: center;
    gap: 0.75rem;
    padding: 0.875rem var(--library-list-inline-space) 0.625rem;
  }

  .title {
    flex: 0 1 auto;
    min-width: 0;
    margin: 0;
    overflow: hidden;
    color: var(--color-text);
    font-size: 1rem;
    font-weight: 600;
    white-space: nowrap;
    text-overflow: ellipsis;
  }

  .title-row.renaming-folder .title {
    display: none;
  }

  .title-row.renaming-folder .count-pill {
    display: none;
  }

  .folder-error-banner {
    flex-shrink: 0;
    margin: 0 var(--library-list-inline-space) 0.625rem;
    padding: 0.5rem 0.75rem;
    border: 1px solid var(--color-danger-line);
    border-radius: var(--radius-control);
    background: var(--color-danger-soft);
    color: var(--color-danger);
    font-size: 0.8125rem;
  }

  .count-pill {
    flex-shrink: 0;
    margin-inline-start: auto;
    padding: 0.1875rem 0.625rem;
    border-radius: 99px;
    background: var(--color-surface-alt);
    color: var(--color-text-faint);
    font-family: var(--font-mono);
    font-size: 0.71875rem;
  }

  .bulk-controls {
    display: flex;
    flex-shrink: 0;
    align-items: center;
    gap: 0.5rem;
    margin-inline-start: auto;
  }

  .bulk-count {
    color: var(--color-text-faint);
    font-family: var(--font-mono);
    font-size: 0.71875rem;
    white-space: nowrap;
  }

  .bulk-controls :global(.bulk-cancel),
  .bulk-controls :global(.bulk-button) {
    min-height: 1.75rem;
    padding: 0.3125rem 0.75rem;
    font-size: 0.78125rem;
  }

  .bulk-controls :global(.bulk-cancel) {
    background: transparent;
  }

  .bulk-menu-anchor {
    position: relative;
    display: flex;
  }

  .bulk-menu {
    width: 100%;
  }

  .bulk-confirmation {
    flex-shrink: 0;
    margin: 0 var(--library-list-inline-space) 0.625rem;
  }

  .filters-row {
    display: flex;
    flex-shrink: 0;
    flex-wrap: wrap;
    align-items: center;
    gap: 0.5rem;
    padding: 0 var(--library-list-inline-space) 0.625rem;
  }

  .search-field {
    position: relative;
    display: flex;
    flex: 1;
    min-width: 10rem;
    max-width: 18rem;
    align-items: center;
  }

  .search-field :global(.search-icon) {
    position: absolute;
    inset-inline-start: 0.625rem;
    width: 0.875rem;
    height: 0.875rem;
    color: var(--color-text-faint);
    pointer-events: none;
  }

  .search-input {
    width: 100%;
    padding: 0.375rem 1.875rem;
    border-radius: var(--radius-control);
    background: var(--color-surface);
    color: var(--color-text);
    font: inherit;
    font-size: 0.8125rem;
  }

  .search-input::placeholder {
    color: var(--color-text-faint);
  }

  .search-clear {
    position: absolute;
    inset-inline-end: 0.375rem;
    display: inline-flex;
    align-items: center;
    justify-content: center;
    width: 1.25rem;
    height: 1.25rem;
    padding: 0;
    border: 0;
    border-radius: var(--radius-control);
    background: transparent;
    color: var(--color-text-faint);
    cursor: pointer;
  }

  .search-clear :global(svg) {
    width: 0.75rem;
    height: 0.75rem;
  }

  .search-clear:hover {
    background: var(--color-hover);
    color: var(--color-text);
  }

  .search-clear:focus-visible {
    outline: none;
    box-shadow: var(--focus-ring-accent);
  }

  .list-header {
    display: flex;
    flex-shrink: 0;
    align-items: center;
    gap: 0.625rem;
    padding: 0.375rem var(--library-list-inline-space);
    border-block-end: 1px solid var(--color-border-soft);
    color: var(--color-text-faint);
    font-family: var(--font-mono);
    font-size: 0.65625rem;
    font-weight: 600;
    text-transform: uppercase;
    letter-spacing: 0.04em;
  }

  .col-name {
    flex: 1;
    min-width: 0;
  }

  .select-all-control {
    flex-shrink: 0;
    width: 1.25rem;
  }

  .select-all-control {
    position: relative;
    display: inline-flex;
    align-items: center;
    justify-content: center;
    height: 1rem;
  }

  .select-all-control input {
    position: absolute;
    inset: 0;
    margin: 0;
    opacity: 0;
    cursor: pointer;
  }

  .select-all-visual {
    display: inline-flex;
    align-items: center;
    justify-content: center;
    box-sizing: border-box;
    width: 1rem;
    height: 1rem;
    border: 2px solid var(--color-border);
    border-radius: 0.25rem;
    background: transparent;
    color: transparent;
  }

  .select-all-control input:checked + .select-all-visual,
  .select-all-control input:indeterminate + .select-all-visual {
    border-color: var(--color-accent);
    background: var(--color-accent);
    color: var(--color-accent-contrast);
  }

  .select-all-control input:indeterminate + .select-all-visual::before {
    width: 0.5rem;
    height: 2px;
    background: currentColor;
    content: '';
  }

  .select-all-control input:indeterminate + .select-all-visual :global(svg) {
    display: none;
  }

  .select-all-control input:focus-visible + .select-all-visual {
    box-shadow: var(--focus-ring-accent);
  }

  .col-created {
    flex-shrink: 0;
    width: 6rem; /* 96px */
  }

  .col-created :global(.sortable-column-heading) {
    justify-content: flex-start;
  }

  .col-actions {
    flex-shrink: 0;
    width: 4.25rem; /* 68px — view + kebab */
  }

  .rows {
    display: flex;
    flex-direction: column;
  }

  @media (max-width: 42rem) {
    .document-list {
      --library-list-inline-space: 0.75rem;
    }

    .title-row {
      gap: 0.5rem;
      padding-block: 0.75rem 0.5rem;
    }

    .bulk-controls {
      flex-basis: 100%;
      flex-wrap: wrap;
      justify-content: flex-end;
    }

    .bulk-count {
      margin-inline-end: auto;
    }

    .bulk-controls :global(.bulk-cancel),
    .bulk-controls :global(.bulk-button) {
      min-height: 2.25rem;
    }

    .filters-row {
      padding-block-end: 0.5rem;
    }

    .search-field {
      max-width: none;
    }

    .col-created {
      width: 5rem;
      text-align: end;
    }

    .col-created :global(.sortable-column-heading) {
      justify-content: flex-end;
    }

    .col-actions {
      width: 4.75rem;
    }
  }
</style>
