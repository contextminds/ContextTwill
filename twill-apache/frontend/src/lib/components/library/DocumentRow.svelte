<script lang="ts">
  /**
   * DocumentRow — renders one document row inside `DocumentList` (feature
   * 009-document-library-folders, T022, extended T042; contracts/library-page.md "Document
   * list", design-notes.md "Document list" row anatomy). Purely presentational: a flex row (not
   * a `<table>` row) with a file glyph, the document's name (itself a select button opening the
   * detail panel, T042), its tags (neutral `TagChip`s, D-007 — no per-tag color map), a
   * locale-formatted creation date, a view (open-in-new-tab) affordance, and a kebab popover
   * (Open in new tab / Delete document, T042; Add to folder, T053 — Remove-from-folder lives on
   * `DocumentDetail` instead, scoped to the currently open folder, per the US4 e2e contract).
   *
   * Root carries `role="listitem"` (the parent `.rows` container in `DocumentList.svelte` carries
   * `role="list"`) so screen readers announce the document count as a list, since the markup is
   * `<div>`-based rather than `<ul>`/`<li>`.
   *
   * Props:
   * - `doc`: the `LibraryDocument` this row renders.
   * - `onView`: called with `doc` when the view (open-in-new-tab) button OR the kebab's "Open in
   *   new tab" menu item is clicked.
   * - `onSelect` (T042): called with `doc` when the row's name/body area is clicked — opens the
   *   detail panel for this document (`document-select-<id>`).
   * - `canDelete` (T042, default `false`): per-row delete gating (caller-computed, e.g.
   *   `canDeleteDocument`) — controls whether the kebab menu offers "Delete document".
   * - `onRequestDelete` (T042): called with `doc` when the kebab's "Delete document" menu item is
   *   clicked. This row never confirms the deletion itself — ONE shared confirm implementation
   *   lives in `DocumentDetail`'s danger `ConfirmStrip`; the caller (`DocumentLibrary.svelte`)
   *   routes this to selecting the row (opening its detail panel) where that confirm lives.
   * - `addableFolders` (T053, US4 "Add to folder", FR-019, default `[]`): the REAL folders this
   *   row's document may be added to right now — caller-computed (`DocumentLibrary.svelte`'s
   *   `addableFoldersFor`, `canAddToFolder` + "not already a member") — empty hides the
   *   `document-menu-add-<id>` kebab item entirely (this row performs no gating of its own).
   * - `onAddToFolder` (T053): called with `(doc, folderId)` when a `document-add-folder-<id>`
   *   picker entry is clicked — added IMMEDIATELY, no confirm step (research.md D-013). Closes
   *   the whole kebab menu on click (mirrors `onRequestDelete`'s posture).
   *
   * The kebab popover (`document-kebab-<id>`) is a small, non-modal menu (`role="menu"`):
   * keyboard-operable (Enter/Space opens it, focus moves to the first item; Escape closes it and
   * returns focus to the kebab button) and dismissed by a click outside. Mirrors
   * `ConfirmStrip.svelte`'s document-level Escape-listener idiom, scoped to this row's own
   * `menuOpen` flag rather than a shared one.
   */
  import { tick } from 'svelte';
  import { m } from '$lib/paraglide/messages';
  import { getLocale } from '$lib/paraglide/runtime';
  import type { LibraryDocument, LibraryFolder } from '$lib/library';
  import MenuButton from '$lib/components/common/MenuButton.svelte';
  import MenuDivider from '$lib/components/common/MenuDivider.svelte';
  import Popup from '$lib/components/common/Popup.svelte';
  import {
    ArrowSquareOut,
    Check,
    Copy,
    DotsThreeVertical,
    File,
    Folder,
    Trash
  } from '$lib/components/icons';

  let {
    doc,
    onView,
    onSelect,
    canDelete = false,
    onRequestDelete,
    canRemove = false,
    onRequestRemove,
    onCopyLink,
    addableFolders = [],
    onAddToFolder,
    checked = false,
    onCheckedChange
  }: {
    doc: LibraryDocument;
    onView?: (doc: LibraryDocument) => void;
    onSelect?: (doc: LibraryDocument) => void;
    canDelete?: boolean;
    onRequestDelete?: (doc: LibraryDocument) => void;
    canRemove?: boolean;
    onRequestRemove?: (doc: LibraryDocument) => void;
    onCopyLink?: (doc: LibraryDocument) => void;
    addableFolders?: LibraryFolder[];
    onAddToFolder?: (doc: LibraryDocument, folderId: string) => void;
    checked?: boolean;
    onCheckedChange?: (doc: LibraryDocument, checked: boolean) => void;
  } = $props();

  // Re-evaluated on every render, so a locale switch (`setLocale`) re-formats this without any
  // extra wiring here — mirrors how `m.*()` calls are called per-render rather than cached
  // (004's D-005 posture, restated by this feature's LibraryContext header comment).
  // `doc.created` is `number | null` (T060 — `../shell/api/timestamp`'s `normalizeEpochToMs`);
  // `null` when the wire value was absent/unparseable. Mirrors 005's `TableView.svelte`
  // missing-cell-value idiom (a literal em dash, no message key — it's punctuation, not
  // language) rather than feeding `null` to `new Date(...)`.
  const createdLabel = $derived(
    doc.created === null
      ? '—'
      : new Intl.DateTimeFormat(getLocale(), { dateStyle: 'medium' }).format(
          new Date(doc.created)
        )
  );

  let menuOpen = $state(false);
  let addFolderOpen = $state(false);
  let kebabButtonEl: HTMLButtonElement | undefined = $state();
  let firstMenuItemEl: HTMLButtonElement | undefined = $state();
  let firstFolderButtonEl: HTMLButtonElement | undefined = $state();

  async function handleMenuOpen(): Promise<void> {
    addFolderOpen = false;
    await tick();
    firstMenuItemEl?.focus();
  }

  function handleMenuClose(): void {
    addFolderOpen = false;
  }

  function handleMenuView(): void {
    menuOpen = false;
    onView?.(doc);
  }

  function handleMenuDelete(): void {
    menuOpen = false;
    onRequestDelete?.(doc);
  }

  function handleMenuRemove(): void {
    menuOpen = false;
    onRequestRemove?.(doc);
  }

  function handleMenuCopyLink(): void {
    menuOpen = false;
    onCopyLink?.(doc);
  }

  /** Opens the "Move to folder" folder-picker submenu in place of the top-level menu
   *  items), without closing the kebab itself. Accessibility fix (Polish T057, FIX 1): moves
   *  focus to the first folder-picker button after the swap — mirrors `openMenu()`'s pattern —
   *  since the just-clicked item no longer exists in the DOM once the submenu
   *  renders, which would otherwise drop focus to `<body>`. */
  function openAddFolderSubmenu(): void {
    addFolderOpen = true;
    void tick().then(() => firstFolderButtonEl?.focus());
  }

  /** Moves the document to `folderId` immediately and closes the whole kebab menu. */
  function handleAddToFolder(folderId: string): void {
    menuOpen = false;
    addFolderOpen = false;
    onAddToFolder?.(doc, folderId);
  }
</script>

{#snippet viewMenuIcon()}
  <ArrowSquareOut />
{/snippet}

{#snippet copyMenuIcon()}
  <Copy />
{/snippet}

{#snippet folderMenuIcon()}
  <Folder />
{/snippet}

{#snippet trashMenuIcon()}
  <Trash />
{/snippet}

<div
  class="document-row"
  role="listitem"
  data-testid={`document-row-${doc.id}`}
  class:checked
>
  <button
    type="button"
    class="row-activation"
    data-testid={`document-row-open-${doc.id}`}
    aria-label={doc.name}
    onclick={() => onSelect?.(doc)}
  ></button>
  <label class="selection-control">
    <input
      type="checkbox"
      data-testid={`document-check-${doc.id}`}
      {checked}
      aria-label={m.library_document_select({ name: doc.name })}
      onclick={(event) => event.stopPropagation()}
      onchange={(event) => {
        event.stopPropagation();
        onCheckedChange?.(doc, event.currentTarget.checked);
      }}
    />
    <span class="checkbox-visual" aria-hidden="true">
      <Check size="0.5625rem" />
    </span>
  </label>
  <span class="row-icon" aria-hidden="true">
    <File size="1rem" />
  </span>

  <button
    type="button"
    class="name-button"
    data-testid={`document-select-${doc.id}`}
    onclick={() => onSelect?.(doc)}
  >
    <span class="name" data-testid={`document-name-${doc.id}`}>{doc.name}</span>
  </button>

  <span class="created" data-testid={`document-created-${doc.id}`}
    >{createdLabel}</span
  >

  <div class="actions">
    <button
      type="button"
      class="view-button"
      data-testid={`document-view-${doc.id}`}
      aria-label={m.library_action_view()}
      onclick={() => onView?.(doc)}
    >
      <ArrowSquareOut size="0.875rem" aria-hidden="true" />
    </button>

    <div class="kebab-wrapper">
      <button
        type="button"
        class="kebab-button"
        data-testid={`document-kebab-${doc.id}`}
        aria-label={m.library_row_actions()}
        aria-haspopup="menu"
        aria-expanded={menuOpen}
        bind:this={kebabButtonEl}
      >
        <DotsThreeVertical size="0.9375rem" aria-hidden="true" />
      </button>

      <Popup
        anchor={kebabButtonEl}
        bind:open={menuOpen}
        gap={4}
        width="11.25rem"
        role="menu"
        ariaLabel={m.library_row_actions()}
        testId={`document-menu-${doc.id}`}
        onOpen={() => void handleMenuOpen()}
        onClose={handleMenuClose}
      >
        <div class="kebab-menu">
          {#if addFolderOpen}
            {#each addableFolders as folder, index (folder.id)}
              {#if index === 0}
                <MenuButton
                  icon={folderMenuIcon}
                  data-testid={`document-add-folder-${folder.id}`}
                  bind:element={firstFolderButtonEl}
                  onclick={() => handleAddToFolder(folder.id)}
                >
                  {folder.name}
                </MenuButton>
              {:else}
                <MenuButton
                  icon={folderMenuIcon}
                  data-testid={`document-add-folder-${folder.id}`}
                  onclick={() => handleAddToFolder(folder.id)}
                >
                  {folder.name}
                </MenuButton>
              {/if}
            {/each}
          {:else}
            <MenuButton
              icon={viewMenuIcon}
              data-testid={`document-menu-view-${doc.id}`}
              bind:element={firstMenuItemEl}
              onclick={handleMenuView}
            >
              {m.library_action_view()}
            </MenuButton>
            <MenuButton
              icon={copyMenuIcon}
              data-testid={`document-menu-copy-${doc.id}`}
              onclick={handleMenuCopyLink}
            >
              {m.library_copy_link()}
            </MenuButton>
            {#if addableFolders.length > 0}
              <MenuDivider />
              <MenuButton
                icon={folderMenuIcon}
                data-testid={`document-menu-add-${doc.id}`}
                onclick={openAddFolderSubmenu}
              >
                {m.library_add_to_folder()}
              </MenuButton>
            {/if}
            {#if canRemove}
              <MenuDivider />
              <MenuButton
                tone="danger"
                icon={trashMenuIcon}
                data-testid={`document-menu-remove-${doc.id}`}
                onclick={handleMenuRemove}
              >
                {m.library_remove_from_folder()}
              </MenuButton>
            {/if}
            {#if canDelete}
              <MenuDivider />
              <MenuButton
                tone="danger"
                icon={trashMenuIcon}
                data-testid={`document-menu-delete-${doc.id}`}
                onclick={handleMenuDelete}
              >
                {m.library_detail_delete()}
              </MenuButton>
            {/if}
          {/if}
        </div>
      </Popup>
    </div>
  </div>
</div>

<style>
  .document-row {
    position: relative;
    display: flex;
    align-items: center;
    gap: 0.625rem;
    margin: 0.125rem 0.5rem;
    padding: 0.5625rem calc(var(--library-list-inline-space, 1.125rem) - 0.5rem);
    border-radius: var(--radius-control);
    cursor: pointer;
  }

  .row-activation {
    position: absolute;
    inset: 0;
    z-index: 0;
    padding: 0;
    border: 0;
    border-radius: inherit;
    background: transparent;
    cursor: pointer;
  }

  .row-activation:focus-visible {
    outline: none;
    box-shadow: var(--focus-ring-accent);
  }

  .document-row > :not(.row-activation) {
    position: relative;
    z-index: 1;
    pointer-events: none;
  }

  .document-row > .selection-control,
  .document-row > .name-button,
  .document-row > .actions {
    pointer-events: auto;
  }

  .document-row:hover {
    background: var(--color-hover);
  }

  .document-row.checked {
    background: var(--color-accent-soft);
  }

  .selection-control {
    position: relative;
    display: inline-flex;
    flex-shrink: 0;
    align-items: center;
    justify-content: center;
    width: 1.25rem;
    height: 1rem;
    opacity: 0;
    transition: opacity 120ms ease;
  }

  .selection-control input {
    position: absolute;
    inset: 0;
    margin: 0;
    opacity: 0;
    cursor: pointer;
  }

  .checkbox-visual {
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
    transition:
      background 100ms ease,
      border-color 100ms ease,
      color 100ms ease;
  }

  .document-row:hover .selection-control,
  .document-row.checked .selection-control,
  .selection-control:focus-within {
    opacity: 1;
  }

  .selection-control input:checked + .checkbox-visual {
    opacity: 1;
    border-color: var(--color-accent);
    background: var(--color-accent);
    color: var(--color-accent-contrast);
  }

  .selection-control input:focus-visible + .checkbox-visual {
    box-shadow: var(--focus-ring-accent);
  }

  .row-icon {
    display: inline-flex;
    flex-shrink: 0;
    align-items: center;
    justify-content: center;
    width: 1rem;
    height: 1rem;
    color: var(--color-text-faint);
  }

  .row-icon :global(svg) {
    width: 1rem;
    height: 1rem;
  }

  .name-button {
    display: block;
    flex: 1;
    min-width: 0;
    min-height: 0;
    padding: 0;
    border: 0;
    background: transparent;
    font: inherit;
    text-align: start;
    cursor: pointer;
  }

  .name-button:focus-visible {
    outline: none;
    box-shadow: var(--focus-ring-accent);
  }

  .name {
    display: block;
    overflow: hidden;
    color: var(--color-text);
    font-size: 0.8125rem;
    white-space: nowrap;
    text-overflow: ellipsis;
  }

  .name-button:hover .name {
    color: var(--color-accent);
  }

  .created {
    flex-shrink: 0;
    width: 6rem; /* 96px */
    color: var(--color-text-faint);
    font-family: var(--font-mono);
    font-size: 0.71875rem;
  }

  .actions {
    display: flex;
    flex-shrink: 0;
    align-items: center;
    justify-content: flex-end;
    gap: 0.125rem;
    width: 4.25rem; /* 68px — view + kebab */
  }

  .view-button,
  .kebab-button {
    display: inline-flex;
    flex-shrink: 0;
    align-items: center;
    justify-content: center;
    width: 1.3125rem;
    height: 1.1875rem;
    min-height: 0;
    padding: 0;
    border: 0;
    border-radius: var(--radius-control);
    background: transparent;
    color: var(--color-text-muted);
    cursor: pointer;
  }

  .view-button :global(svg),
  .kebab-button :global(svg) {
    width: 0.8125rem;
    height: 0.8125rem;
  }

  .view-button:hover,
  .kebab-button:hover,
  .kebab-button[aria-expanded='true'] {
    background: var(--color-hover);
    color: var(--color-text);
  }

  .view-button:focus-visible,
  .kebab-button:focus-visible {
    outline: none;
    box-shadow: var(--focus-ring-accent);
  }

  .kebab-wrapper {
    position: relative;
    display: flex;
  }

  .kebab-menu {
    display: block;
    width: 100%;
  }

  @media (hover: none), (pointer: coarse) {
    .selection-control {
      opacity: 1;
    }
  }

  @media (max-width: 42rem) {
    .document-row {
      gap: 0.5rem;
      margin-inline: 0.25rem;
      padding-block: 0.5rem;
      padding-inline: 0.75rem;
    }

    .created {
      width: 5rem;
      overflow: hidden;
      text-align: end;
      white-space: nowrap;
      text-overflow: ellipsis;
    }

    .actions {
      width: 4.75rem;
    }

    .view-button,
    .kebab-button {
      width: 2.25rem;
      height: 2.25rem;
    }
  }
</style>
