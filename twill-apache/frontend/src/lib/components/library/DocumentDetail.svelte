<script lang="ts">
  /**
   * Figma-aligned Documents detail content. Responsive overlay behavior, focus return, Escape,
   * motion, and region semantics belong to the shared SlideOverPanel mounted by DocumentLibrary.
   * Domain-specific metadata and actions remain local to this component.
   */
  import { flushSync } from 'svelte';
  import { m } from '$lib/paraglide/messages';
  import { getLocale } from '$lib/paraglide/runtime';
  import type { LibraryDocument } from '$lib/library';
  import {
    ArrowSquareOut,
    Calendar,
    Check,
    FileText,
    PencilSimple,
    Trash,
    User,
    X
  } from '$lib/components/icons';
  import ActionButton from '$lib/components/common/ActionButton.svelte';
  import ConfirmStrip from '$lib/components/common/ConfirmStrip.svelte';

  const MAX_NAME_LENGTH = 160;
  const MAX_DESCRIPTION_LENGTH = 10000;

  let {
    document: doc,
    currentUserId,
    currentNick,
    canView,
    canEdit,
    canDelete,
    viewPending = false,
    onView,
    onEdit,
    onDelete,
    onClose,
    editError = null,
    canRemoveFromFolder = false,
    onRemoveFromFolder,
    initialConfirm = null,
    canBrowseGraph = false,
    onBrowseGraph
  }: {
    document: LibraryDocument;
    currentUserId: string;
    currentNick: string;
    canView: boolean;
    canEdit: boolean;
    canDelete: boolean;
    viewPending?: boolean;
    onView: () => void;
    onEdit: (patch: {
      name: string;
      description: string;
      tags: string[];
    }) => boolean | void | Promise<boolean | void>;
    onDelete: () => void;
    onClose?: () => void;
    editError?: string | null;
    canRemoveFromFolder?: boolean;
    onRemoveFromFolder?: () => void;
    initialConfirm?: 'remove' | 'delete' | null;
    /**
     * `canBrowseGraph`/`onBrowseGraph` (openspec change `document-graph-visualizer`, spec
     * document-library-folders FR-024; OPTIONAL, default `false`/absent so existing callers
     * are unaffected): renders a `detail-browse-graph` action beside "Open document" that
     * opens this document's extracted-data view. The caller (`DocumentLibrary.svelte`)
     * computes the flag from the workspace configuration's `features.documentGraphView`;
     * this component gates nothing of its own, and a backend refusal to deliver the data is
     * shown on the DESTINATION page, never here.
     */
    canBrowseGraph?: boolean;
    onBrowseGraph?: () => void;
  } = $props();

  const ownerDisplay = $derived(
    (doc.ownerId === currentUserId ? currentNick : doc.ownerId) || '—'
  );
  const createdLabel = $derived(formatDate(doc.created));
  const lastEditedLabel = $derived(formatDate(doc.lastEdit));

  let editingName = $state(false);
  let editingDescription = $state(false);
  let nameInput = $state('');
  let descriptionInput = $state('');
  let nameValidationError = $state<string | null>(null);
  let descriptionValidationError = $state<string | null>(null);
  let namePending = $state(false);
  let descriptionPending = $state(false);
  const editPending = $derived(namePending || descriptionPending);
  let nameInputEl = $state<HTMLInputElement>();
  let descriptionInputEl = $state<HTMLTextAreaElement>();
  let deleteConfirmOpen = $state(false);
  let removeFromFolderConfirmOpen = $state(false);
  let activeDocumentId = $state<string | null>(null);

  $effect(() => {
    if (activeDocumentId === null) {
      activeDocumentId = doc.id;
      return;
    }
    if (doc.id === activeDocumentId) return;
    activeDocumentId = doc.id;
    editingName = false;
    editingDescription = false;
    namePending = false;
    descriptionPending = false;
    nameValidationError = null;
    descriptionValidationError = null;
    deleteConfirmOpen = false;
    removeFromFolderConfirmOpen = false;
  });

  $effect(() => {
    if (initialConfirm === null) return;
    deleteConfirmOpen = initialConfirm === 'delete';
    removeFromFolderConfirmOpen = initialConfirm === 'remove';
  });

  function formatDate(value: number | null): string {
    return value === null
      ? '—'
      : new Intl.DateTimeFormat(getLocale(), { dateStyle: 'medium' }).format(
          new Date(value)
        );
  }

  function startNameEdit(): void {
    nameInput = doc.name;
    nameValidationError = null;
    editingName = true;
    flushSync();
    nameInputEl?.focus();
    nameInputEl?.select();
  }

  function cancelNameEdit(): void {
    if (namePending) return;
    editingName = false;
    nameValidationError = null;
    flushSync();
  }

  async function saveName(): Promise<void> {
    const name = nameInput.trim();
    if (name === '' || name.length > MAX_NAME_LENGTH) {
      nameValidationError = m.library_detail_name_validation_error();
      return;
    }

    nameValidationError = null;
    namePending = true;
    try {
      const saved = await onEdit({
        name,
        description: doc.description,
        tags: [...doc.tags]
      });
      if (saved !== false) editingName = false;
    } finally {
      namePending = false;
    }
  }

  function startDescriptionEdit(): void {
    descriptionInput = doc.description;
    descriptionValidationError = null;
    editingDescription = true;
    flushSync();
    descriptionInputEl?.focus();
    descriptionInputEl?.select();
  }

  function cancelDescriptionEdit(): void {
    if (descriptionPending) return;
    editingDescription = false;
    descriptionValidationError = null;
    flushSync();
  }

  async function saveDescription(): Promise<void> {
    if (descriptionInput.length > MAX_DESCRIPTION_LENGTH) {
      descriptionValidationError =
        m.library_detail_description_validation_error();
      return;
    }

    descriptionValidationError = null;
    descriptionPending = true;
    try {
      const saved = await onEdit({
        name: doc.name,
        description: descriptionInput,
        tags: [...doc.tags]
      });
      if (saved !== false) editingDescription = false;
    } finally {
      descriptionPending = false;
    }
  }

  function openDeleteConfirm(): void {
    removeFromFolderConfirmOpen = false;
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

  function openRemoveFromFolderConfirm(): void {
    deleteConfirmOpen = false;
    removeFromFolderConfirmOpen = true;
    flushSync();
  }

  function closeRemoveFromFolderConfirm(): void {
    removeFromFolderConfirmOpen = false;
    flushSync();
  }

  function confirmRemoveFromFolder(): void {
    removeFromFolderConfirmOpen = false;
    flushSync();
    onRemoveFromFolder?.();
  }
</script>

<div class="document-detail" data-testid="document-detail">
  <header class="detail-header">
    <div class="detail-kicker">
      <FileText aria-hidden="true" />
      <span>{m.library_detail_header()}</span>
    </div>
    {#if onClose}
      <button
        type="button"
        class="icon-button close-button"
        data-testid="detail-close"
        aria-label={m.library_detail_close()}
        onclick={onClose}
      >
        <X aria-hidden="true" />
      </button>
    {/if}
  </header>

  <div class="detail-body">
    <section class="name-section">
      {#if editingName}
        <div class="name-editor" aria-busy={namePending}>
          <input
            bind:this={nameInputEl}
            bind:value={nameInput}
            class="text-input name-input"
            data-testid="detail-name-input"
            aria-label={m.library_column_name()}
            aria-invalid={nameValidationError ? 'true' : undefined}
            disabled={editPending}
            onkeydown={(event) => {
              if (event.key === 'Enter') void saveName();
              if (event.key === 'Escape') cancelNameEdit();
            }}
          />
          <button
            type="button"
            class="icon-button confirm-edit"
            data-testid="detail-name-save"
            aria-label={m.library_detail_save()}
            disabled={editPending}
            onclick={() => void saveName()}
          >
            <Check aria-hidden="true" />
          </button>
          <button
            type="button"
            class="icon-button"
            data-testid="detail-name-cancel"
            aria-label={m.library_action_cancel()}
            disabled={editPending}
            onclick={cancelNameEdit}
          >
            <X aria-hidden="true" />
          </button>
        </div>
        {#if nameValidationError}
          <p class="validation-error" role="alert">{nameValidationError}</p>
        {/if}
      {:else}
        <div class="name-row">
          <h2 class="name" data-testid="detail-name">{doc.name}</h2>
          {#if canEdit}
            <button
              type="button"
              class="icon-button pencil-button"
              data-testid="detail-name-edit"
              aria-label={m.library_detail_edit_name()}
              onclick={startNameEdit}
            >
              <PencilSimple aria-hidden="true" />
            </button>
          {/if}
        </div>
      {/if}
    </section>

    <section class="section description-section">
      <div class="section-header">
        <span class="section-label">{m.library_detail_description()}</span>
        {#if canEdit && !editingDescription}
          <button
            type="button"
            class="icon-button pencil-button"
            data-testid="detail-description-edit"
            aria-label={m.library_detail_edit_description()}
            onclick={startDescriptionEdit}
          >
            <PencilSimple aria-hidden="true" />
          </button>
        {/if}
      </div>

      {#if editingDescription}
        <div class="description-editor" aria-busy={descriptionPending}>
          <textarea
            bind:this={descriptionInputEl}
            bind:value={descriptionInput}
            class="text-input description-input"
            data-testid="detail-description-input"
            aria-label={m.library_detail_description()}
            aria-invalid={descriptionValidationError ? 'true' : undefined}
            disabled={editPending}
          ></textarea>
          {#if descriptionValidationError}
            <p class="validation-error" role="alert">
              {descriptionValidationError}
            </p>
          {/if}
          <div class="description-edit-actions">
            <ActionButton
              tone="friendly"
              appearance="solid"
              class="description-save-button"
              data-testid="detail-description-save"
              disabled={editPending}
              onclick={() => void saveDescription()}
            >
              {descriptionPending
                ? m.library_detail_saving()
                : m.library_detail_save()}
            </ActionButton>
            <ActionButton
              tone="neutral"
              class="description-cancel-button"
              data-testid="detail-description-cancel"
              disabled={editPending}
              onclick={cancelDescriptionEdit}
            >
              {m.library_action_cancel()}
            </ActionButton>
          </div>
        </div>
      {:else}
        <p
          class="description"
          class:empty={doc.description === ''}
          data-testid="detail-description"
        >
          {doc.description === ''
            ? m.library_detail_no_description()
            : doc.description}
        </p>
      {/if}
    </section>

    <section class="section">
      <span class="section-label">{m.library_detail_details_section()}</span>
      <dl class="details-list">
        <div class="detail-row" data-testid="detail-created">
          <Calendar class="detail-icon" aria-hidden="true" />
          <dt>{m.library_detail_created()}</dt>
          <dd>{createdLabel}</dd>
        </div>
        <div class="detail-row" data-testid="detail-last-edited">
          <Calendar class="detail-icon" aria-hidden="true" />
          <dt>{m.library_detail_last_edited()}</dt>
          <dd>{lastEditedLabel}</dd>
        </div>
        <div class="detail-row" data-testid="detail-owner">
          <User class="detail-icon" aria-hidden="true" />
          <dt>{m.library_detail_owner()}</dt>
          <dd>{ownerDisplay}</dd>
        </div>
      </dl>
    </section>

    {#if viewPending || canView}
      <ActionButton
        tone="friendly"
        appearance="solid"
        class="detail-open-button"
        data-testid="detail-open"
        disabled={viewPending}
        aria-busy={viewPending}
        onclick={onView}
      >
        <ArrowSquareOut aria-hidden="true" />
        {m.library_detail_open()}
      </ActionButton>
    {:else}
      <p class="no-source-file">{m.library_detail_no_source_file()}</p>
    {/if}

    {#if canBrowseGraph}
      <ActionButton
        tone="neutral"
        appearance="outline"
        class="detail-open-button"
        data-testid="detail-browse-graph"
        onclick={onBrowseGraph}
      >
        {m.library_detail_browse_graph()}
      </ActionButton>
    {/if}

    {#if editError}
      <p class="error-line" data-testid="detail-error" role="alert">
        {editError}
      </p>
    {/if}

    {#if canRemoveFromFolder || canDelete}
      <div class="bottom-actions">
        {#if canRemoveFromFolder}
          <div
            class="remove-section"
            class:no-padding={removeFromFolderConfirmOpen}
          >
            {#if removeFromFolderConfirmOpen}
              <div data-testid="detail-remove-from-folder-confirm">
                <ConfirmStrip
                  tone="amber"
                  title={m.library_remove_from_folder_confirm_title()}
                  message={m.library_remove_from_folder_confirm_message()}
                  confirmLabel={m.library_remove_from_folder_confirm_action()}
                  onConfirm={confirmRemoveFromFolder}
                  onCancel={closeRemoveFromFolderConfirm}
                />
              </div>
            {:else}
              <button
                type="button"
                class="remove-button"
                data-testid="detail-remove-from-folder"
                onclick={openRemoveFromFolderConfirm}
              >
                <Trash aria-hidden="true" />
                {m.library_remove_from_folder()}
              </button>
              <p class="remove-help">{m.library_remove_from_folder_help()}</p>
            {/if}
          </div>
        {/if}

        {#if canDelete}
          <div class="delete-section">
            {#if deleteConfirmOpen}
              <div data-testid="detail-delete-confirm">
                <ConfirmStrip
                  tone="danger"
                  title={m.library_detail_delete_confirm_title()}
                  message={m.library_detail_delete_confirm_message()}
                  confirmLabel={m.library_detail_delete_confirm_action()}
                  onConfirm={confirmDelete}
                  onCancel={closeDeleteConfirm}
                />
              </div>
            {:else}
              <button
                type="button"
                class="delete-button"
                data-testid="detail-delete"
                onclick={openDeleteConfirm}
              >
                <Trash aria-hidden="true" />
                {m.library_detail_delete()}
              </button>
            {/if}
          </div>
        {/if}
      </div>
    {/if}
  </div>
</div>

<style>
  .document-detail {
    display: flex;
    min-height: 0;
    flex: 1;
    flex-direction: column;
    background: var(--color-surface);
    color: var(--color-text);
  }

  .detail-header {
    display: flex;
    min-height: 3.25rem;
    flex-shrink: 0;
    align-items: center;
    justify-content: space-between;
    gap: 0.75rem;
    padding: 0 0.75rem 0 1rem;
    border-block-end: 1px solid var(--color-border);
  }

  .detail-kicker {
    display: inline-flex;
    align-items: center;
    gap: 0.5rem;
    color: var(--color-text-muted);
    font-family: var(--font-mono);
    font-size: 0.6875rem;
    letter-spacing: 0.04em;
  }

  .detail-kicker :global(svg),
  .icon-button :global(svg),
  .document-detail :global(.detail-open-button svg),
  .remove-button :global(svg),
  .delete-button :global(svg) {
    width: 0.875rem;
    height: 0.875rem;
  }

  .detail-body {
    display: flex;
    min-height: 0;
    flex: 1;
    flex-direction: column;
    gap: 1rem;
    padding: 1rem;
    overflow-y: auto;
  }

  .name-section,
  .section,
  .description-editor {
    display: flex;
    flex-direction: column;
    gap: 0.5rem;
  }

  .name-row,
  .section-header,
  .name-editor,
  .description-edit-actions {
    display: flex;
    align-items: center;
    gap: 0.5rem;
  }

  .section-header {
    justify-content: space-between;
  }

  .name {
    min-width: 0;
    flex: 1;
    margin: 0;
    overflow-wrap: anywhere;
    font-size: 1.0625rem;
    font-weight: 600;
    line-height: 1.35;
  }

  .section-label {
    color: var(--color-text-faint);
    font-family: var(--font-mono);
    font-size: 0.6875rem;
    font-weight: 600;
    letter-spacing: 0.07em;
    text-transform: uppercase;
  }

  .icon-button {
    display: inline-flex;
    width: 1.75rem;
    height: 1.75rem;
    min-height: 0;
    flex-shrink: 0;
    align-items: center;
    justify-content: center;
    padding: 0;
    border: 0;
    border-radius: var(--radius-control);
    background: transparent;
    color: var(--color-text-muted);
    cursor: pointer;
  }

  .icon-button:hover:not(:disabled) {
    background: var(--color-hover);
    color: var(--color-text);
  }

  .icon-button:focus-visible {
    outline: none;
    box-shadow: var(--focus-ring-accent);
  }

  .icon-button:disabled {
    opacity: 0.5;
    cursor: wait;
  }

  .text-input:focus-visible {
    outline: none;
    border-color: var(--color-accent);
    box-shadow: var(--focus-ring-accent);
  }

  .pencil-button {
    margin-inline-start: auto;
    color: var(--color-text-faint);
  }

  .confirm-edit {
    background: var(--color-accent-soft);
    color: var(--color-accent);
  }

  .text-input {
    padding: 0.5rem 0.625rem;
    border: 1px solid var(--color-border);
    border-radius: var(--radius-control);
    background: var(--color-surface);
    color: var(--color-text);
    font: inherit;
    font-size: 0.8125rem;
  }

  .name-input {
    min-width: 0;
    flex: 1;
    font-weight: 600;
  }

  .text-input[aria-invalid='true'] {
    border-color: var(--color-danger);
  }

  .description {
    margin: 0;
    color: var(--color-text-muted);
    font-size: 0.8125rem;
    line-height: 1.6;
  }

  .description.empty {
    color: var(--color-text-faint);
    font-style: italic;
  }

  .description-input {
    min-height: 6.25rem;
    resize: vertical;
    line-height: 1.5;
  }

  .document-detail :global(.description-save-button),
  .document-detail :global(.description-cancel-button) {
    min-height: 2rem;
  }

  .details-list {
    display: flex;
    flex-direction: column;
    gap: 0.625rem;
    margin: 0;
  }

  .detail-row {
    display: flex;
    align-items: center;
    gap: 0.5rem;
    font-size: 0.8125rem;
  }

  .details-list :global(.detail-icon) {
    width: 0.875rem;
    height: 0.875rem;
    flex-shrink: 0;
    color: var(--color-text-faint);
  }

  .detail-row dt {
    flex-shrink: 0;
    color: var(--color-text-muted);
    font-weight: 600;
  }

  .detail-row dd {
    min-width: 0;
    margin: 0;
    overflow: hidden;
    color: var(--color-text-muted);
    text-overflow: ellipsis;
    white-space: nowrap;
  }

  .document-detail :global(.detail-open-button) {
    width: 100%;
    min-height: 2.75rem;
    gap: 0.5rem;
    padding: 0.625rem 1rem;
    border-radius: var(--radius-control);
  }

  .document-detail :global(.detail-open-button:disabled) {
    background: var(--color-border);
    color: var(--color-text-faint);
  }

  .no-source-file {
    margin: 0;
    color: var(--color-text-faint);
    font-size: 0.75rem;
    text-align: center;
  }

  .validation-error,
  .error-line {
    margin: 0;
    padding: 0.5rem 0.625rem;
    border: 1px solid var(--color-danger-line);
    border-radius: var(--radius-control);
    background: var(--color-danger-soft);
    color: var(--color-danger);
    font-size: 0.8125rem;
  }

  .bottom-actions {
    display: flex;
    flex-direction: column;
    gap: 1rem;
  }

  .remove-section {
    padding: 1rem;
    border: 1px solid var(--color-border);
    border-radius: 0.5rem;
    background: var(--color-surface-alt);
  }

  .remove-section.no-padding {
    padding: 0;
  }

  .remove-button,
  .delete-button {
    display: inline-flex;
    align-items: center;
    gap: 0.5rem;
    padding: 0.25rem 0;
    border: 0;
    background: transparent;
    font: inherit;
    font-size: 0.8125rem;
    font-weight: 600;
    cursor: pointer;
  }

  .remove-button {
    color: var(--color-warning);
  }

  .remove-help {
    margin: 0.5rem 0 0;
    color: var(--color-text-muted);
    font-size: 0.75rem;
    line-height: 1.55;
  }

  .delete-section {
    padding-block-start: 0.75rem;
    border-block-start: 1px solid var(--color-border-soft);
  }

  .delete-button {
    color: var(--color-danger);
  }

  .remove-button:hover,
  .delete-button:hover {
    text-decoration: underline;
  }

  .remove-button:focus-visible,
  .delete-button:focus-visible {
    outline: none;
    box-shadow: var(--focus-ring-danger);
  }

  @media (max-width: 56.25rem) {
    .detail-body {
      padding: 1rem;
    }

    .icon-button {
      width: 2.25rem;
      height: 2.25rem;
    }
  }
</style>
