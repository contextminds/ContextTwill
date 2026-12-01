<script lang="ts">
  /**
   * FolderManageBar — the folder-title management row (feature 009-document-library-folders,
   * T051; US4 "Manage folders and team access"). Mounted by `DocumentList`'s folder-title row
   * (wiring is T053) above the open folder's document list. Purely prop-driven: renders IFF a
   * real folder is open AND the caller has already determined the viewer may manage folders
   * (`canManage` — `canManageWorkspace(role)`, owner/admin only). For the special All/Unassigned
   * views (`folder === null`) or a non-admin viewer, the bar is structurally absent — no hidden
   * DOM, no disabled buttons.
   *
   * Normative sources: contracts/library-page.md "Panes" -> "Document list" (folder-title row)
   * + "Per-pane behavior" -> "Document list" -> "Folder management" + "Capability-driven
   * gating"; design-notes.md "Document list" (Rename/Access/Delete, `PencilSimple`/`Users`/
   * `Trash`) + "Confirmations" (folder-delete: danger, "documents move to Unassigned");
   * research.md D-004 (owner/admin gating), D-011 (rename/nest = `updateFolder`), D-013 (inline
   * confirm strips). The exact prop/testid contract below is pinned VERBATIM by
   * `FolderManageBar.svelte.test.ts` (T046) — do not diverge.
   *
   * Props:
   * - `folder`: the open folder, or `null` for a special view (no bar rendered either way).
   * - `canManage`: computed by the caller (`canManageWorkspace(role)`) — this component performs
   *   no gating logic of its own, only renders per this boolean (combined with `folder !== null`).
   * - `onRename`/`onOpenAccess`/`onDelete`: the respective action callbacks. `onRename`
   *   receives the trimmed new name; `onOpenAccess` opens the sibling `FolderAccessPanel`
   *   (mounted by the caller, not here); `onDelete` fires once the danger confirm strip is
   *   confirmed.
   * - `pending` (optional, default `false` — review fix, US4 truthful-failure follow-up,
   *   Constitution II): while `true`, disables `folder-rename-save` and the delete confirm's
   *   `confirm-strip-confirm`, guarding against a double-click firing a second concurrent
   *   mutation while the first (`LibraryContext.folderMutationPending`) is still in flight.
   *   Does not gate the three top-level action buttons themselves (Rename/Access/Delete just
   *   open a local mode or call a callback with no request of their own).
   * - `error` (optional, default `null` — review fix, same follow-up): a truthful failure
   *   message from the caller's most recent folder mutation (`LibraryContext.folderError`),
   *   rendered verbatim as `folder-manage-error` when non-empty. NOTE: `DocumentLibrary`
   *   currently surfaces `folderError` via `DocumentList`'s `folder-error-banner` instead (one
   *   visible surface is enough per D-010/Principle II — see that component's doc comment for
   *   the split rationale); this prop exists so `FolderManageBar` itself can render the error
   *   directly for any caller that prefers a bar-local surface instead.
   *
   * RENAME (inline, single mode — mirrors `DocumentDetail`'s edit-mode idiom): clicking Rename
   * hides the title and three action buttons and shows an input pre-filled with `folder.name`
   * plus icon-only confirm/cancel controls. Confirm validates client-side (non-empty after trim,
   * <=50 chars — data-model.md "Validation rules") and blocks on failure
   * (`folder-rename-error`) without calling
   * `onRename`; on success it calls `onRename(trimmedName)` once and returns to the display
   * view — this component does not locally re-render the new name, trusting the caller's
   * refetch for the new truth (same idiom as `DocumentDetail.saveEdit`).
   *
   * Every mode-switching handler calls `flushSync()` after its `$state` write (mirroring
   * `DocumentDetail.svelte`/`FolderTreeRow.svelte`), since the browser tests query the DOM
   * synchronously right after a raw `.click()`.
   */
  import { flushSync } from 'svelte';
  import ActionButton from '$lib/components/common/ActionButton.svelte';
  import { Check, PencilSimple, Trash, Users, X } from '$lib/components/icons';
  import { m } from '$lib/paraglide/messages';
  import type { LibraryFolder } from '$lib/library/types';
  import ConfirmStrip from '$lib/components/common/ConfirmStrip.svelte';

  // Folder names are capped at 50 by the backend's `Name` schema (twill-test/contracts/openapi.yaml,
  // reconciled 2026-07-13); mirror it client-side so the error surfaces before the 400.
  const MAX_NAME = 50;

  let {
    folder,
    canManage,
    onRename,
    onOpenAccess,
    accessOpen = false,
    onDelete,
    renaming = $bindable(false),
    onRenamingChange,
    pending = false,
    error = null
  }: {
    folder: LibraryFolder | null;
    canManage: boolean;
    onRename: (newName: string) => void;
    onOpenAccess: () => void;
    accessOpen?: boolean;
    onDelete: () => void;
    renaming?: boolean;
    onRenamingChange?: (renaming: boolean) => void;
    pending?: boolean;
    error?: string | null;
  } = $props();

  let renameInput = $state('');
  let renameError = $state<string | null>(null);
  let deleteConfirmOpen = $state(false);
  let renameInputEl: HTMLInputElement | undefined = $state();

  function enterRename(): void {
    renameInput = folder?.name ?? '';
    renameError = null;
    renaming = true;
    onRenamingChange?.(true);
    flushSync();
    renameInputEl?.focus();
  }

  function cancelRename(): void {
    renaming = false;
    onRenamingChange?.(false);
    renameError = null;
    flushSync();
  }

  function saveRename(): void {
    const trimmed = renameInput.trim();
    if (trimmed === '' || trimmed.length > MAX_NAME) {
      renameError = m.library_folder_rename_validation_error();
      flushSync();
      return;
    }
    const nameChanged = trimmed !== folder?.name;
    renameError = null;

    if (nameChanged) {
      onRename(trimmed);
    }

    renaming = false;
    onRenamingChange?.(false);
    flushSync();
  }

  function openDeleteConfirm(): void {
    deleteConfirmOpen = true;
    flushSync();
  }

  function closeDeleteConfirm(): void {
    deleteConfirmOpen = false;
    flushSync();
  }

  function confirmDelete(): void {
    deleteConfirmOpen = false;
    flushSync();
    onDelete();
  }
</script>

{#if folder !== null && canManage}
  <div class="folder-manage-bar" data-testid="folder-manage-bar">
    {#if renaming}
      <div class="rename-form">
        <input
          type="text"
          class="rename-input"
          data-testid="folder-rename-input"
          aria-label={m.library_folder_rename()}
          bind:this={renameInputEl}
          bind:value={renameInput}
          onkeydown={(event) => {
            if (event.key === 'Enter') saveRename();
            if (event.key === 'Escape') cancelRename();
          }}
        />
        {#if renameError}
          <p
            class="rename-error"
            data-testid="folder-rename-error"
            role="alert"
          >
            {renameError}
          </p>
        {/if}
        <div class="rename-actions">
          <button
            type="button"
            class="rename-icon-button rename-save-button"
            data-testid="folder-rename-save"
            aria-label={m.library_detail_save()}
            title={m.library_detail_save()}
            disabled={pending}
            onclick={saveRename}
          >
            <Check size="0.875rem" aria-hidden="true" />
          </button>
          <button
            type="button"
            class="rename-icon-button"
            data-testid="folder-rename-cancel"
            aria-label={m.library_action_cancel()}
            title={m.library_action_cancel()}
            onclick={cancelRename}
          >
            <X size="0.875rem" aria-hidden="true" />
          </button>
        </div>
      </div>
    {:else}
      <div class="actions">
        <ActionButton
          tone="friendly"
          data-testid="folder-rename-button"
          onclick={enterRename}
        >
          <PencilSimple class="action-icon" aria-hidden="true" />
          <span class="action-label">{m.library_folder_rename()}</span>
        </ActionButton>
        <ActionButton
          tone="friendly"
          data-testid="folder-access-button"
          class={accessOpen ? 'active' : ''}
          onclick={onOpenAccess}
        >
          <Users class="action-icon" aria-hidden="true" />
          <span class="action-label">{m.library_folder_permissions()}</span>
        </ActionButton>
        <ActionButton
          tone="danger"
          data-testid="folder-delete-button"
          class={deleteConfirmOpen ? 'active' : ''}
          onclick={openDeleteConfirm}
        >
          <Trash class="action-icon" aria-hidden="true" />
          <span class="action-label">{m.library_folder_delete()}</span>
        </ActionButton>
      </div>
    {/if}

    {#if deleteConfirmOpen}
      <div class="danger" data-testid="folder-delete-confirm">
        <ConfirmStrip
          tone="danger"
          title={m.library_folder_delete_confirm_title({
            folderName: folder.name
          })}
          message={m.library_folder_delete_confirm_message()}
          confirmLabel={m.library_folder_delete_confirm_action()}
          onConfirm={confirmDelete}
          onCancel={closeDeleteConfirm}
          confirmDisabled={pending}
        />
      </div>
    {/if}

    {#if error}
      <p class="manage-error" data-testid="folder-manage-error" role="alert">
        {error}
      </p>
    {/if}
  </div>
{/if}

<style>
  .folder-manage-bar {
    display: contents;
  }

  .actions {
    display: flex;
    gap: 0.375rem;
    min-height: 1.9em;
  }

  .folder-manage-bar :global(.action-button.active) {
    border-color: var(--color-accent);
    background: var(--color-accent-soft);
    color: var(--color-accent);
  }

  .folder-manage-bar :global(.action-button.active.danger) {
    border-color: var(--color-danger);
    background: var(--color-danger-soft);
    color: var(--color-danger);
  }

  .folder-manage-bar :global(.action-icon) {
    flex-shrink: 0;
    width: 0.8125rem;
    height: 0.8125rem;
  }

  /* <=1100px (68.75rem): folder-management button labels collapse to icon-only per
     design/tokens.md "Breakpoints" (a prototype-specific breakpoint, no existing token). */
  @media (max-width: 68.75rem) {
    .action-label {
      position: absolute;
      overflow: hidden;
      clip-path: inset(50%);
      width: 1px;
      height: 1px;
      white-space: nowrap;
    }
  }

  .rename-form {
    display: flex;
    flex: 1;
    align-items: center;
    min-width: 0;
    gap: 0.5rem;
  }

  .danger,
  .manage-error {
    flex-basis: 100%;
  }

  .danger {
    order: 1;
  }

  .rename-input {
    flex: 1;
    min-width: 0;
    padding: 0.1875rem 0.5625rem;
    border: 1px solid var(--color-accent);
    border-radius: 0.375rem;
    background: var(--color-surface);
    color: var(--color-text);
    font: inherit;
    font-size: 0.9375rem;
    font-weight: 600;
  }

  .rename-input:focus-visible {
    outline: none;
  }

  .rename-error {
    flex-basis: 100%;
    margin: 0;
    padding: 0.375rem 0.625rem;
    border: 1px solid var(--color-danger-line);
    border-radius: var(--radius-control);
    background: var(--color-danger-soft);
    color: var(--color-danger);
    font-size: 0.75rem;
  }

  .manage-error {
    flex-basis: 100%;
    margin: 0;
    padding: 0.375rem 0.625rem;
    border: 1px solid var(--color-danger-line);
    border-radius: var(--radius-control);
    background: var(--color-danger-soft);
    color: var(--color-danger);
    font-size: 0.75rem;
  }

  .rename-actions {
    display: contents;
  }

  .rename-icon-button {
    display: inline-flex;
    flex-shrink: 0;
    align-items: center;
    justify-content: center;
    padding: 0.25rem 0.375rem;
    border: 0;
    border-radius: 0.3125rem;
    background: transparent;
    color: var(--color-text-faint);
    font: inherit;
    cursor: pointer;
    transition:
      color 0.1s ease,
      background-color 0.1s ease;
  }

  .rename-save-button {
    color: var(--color-accent);
  }

  .rename-icon-button:not(:disabled):hover {
    background: var(--color-hover);
    color: var(--color-text);
  }

  .rename-icon-button:disabled {
    opacity: 0.55;
    cursor: not-allowed;
  }

  .rename-icon-button:focus-visible {
    outline: none;
    box-shadow: var(--focus-ring-accent);
  }
</style>
