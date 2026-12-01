<script lang="ts">
  /**
   * StagedList — the "Ready to upload (N)" section (feature 010-document-upload-ingestion,
   * T025/T054; US1 "Upload and stage documents for ingestion" + US3 "Set date and folder
   * before confirming"; design-notes.md §3 "Staged list"). Purely presentational: it renders
   * the caller's `staged` snapshot (owned by the upload store, `$lib/upload`) and forwards
   * row/section actions — it never mutates staging state itself.
   *
   * Row order (design-notes.md §3: "Rejected rows sit below the valid rows"): every valid row
   * (`rejection === null`) first, then every rejected row, regardless of the `staged` prop's
   * own array order. A rejected row additionally renders its localized reason, resolved
   * dynamically via `m[rejection.reasonKey](rejection.params)` — this component never branches
   * on the specific reason key, so it needs no change when a new rejection reason is added. The
   * reason paragraph carries `role="alert"` (research.md D-011: "rejected-file rows use
   * role='alert' semantics") so assistive tech announces the rejection as soon as the row
   * appears, without requiring focus to move there; valid rows carry no such role.
   *
   * Props:
   * - `staged`: every currently staged file (valid and rejected).
   * - `onremove(localId)`: remove one staged row (valid or rejected — both are removable the
   *   same way, data-model.md "Validation rules").
   * - `onconfirm(folderId)`: submit every valid row with the CURRENT folder-select selection
   *   (`null` when the default "no folder" option is selected — FR-007).
   * - `onsetdate(localId, date)`: edit exactly one valid row's date (SC-007 per-file
   *   isolation) — forwards straight to the `upload` store's `setDate`. Optional (defaults to
   *   a no-op) purely so the historical US1-only test block, which never passes it, keeps
   *   compiling unchanged; every real caller (this feature's route) always supplies it.
   * - `onmanagefolders()`: optional owner/admin-only navigation action rendered beside the
   *   picker. The route owns role gating and navigation; absence hides the action entirely.
   * - `folderOptions`: the eligible-folder picker projection (`$lib/upload`, already sorted
   *   alphabetically) rendered verbatim as `<option>`s after the fixed "no folder" default.
   *   Optional (defaults to `[]`) for the same historical-test reason as `onsetdate`.
   *
   * The folder `<select>` selection is batch-scoped local UI state (design-notes.md §3: "One
   * folder `<select>` applies to the whole batch") — it lives here, not in the store, and is
   * read only at Confirm time.
   *
   * FR-012-3a pending affordance: a row whose `datePending` is true (the store's asynchronous
   * `llm` prefill tier is still in flight for it) renders its date input with `aria-busy="true"`,
   * a `data-date-pending` hook, and a pulsing accent border. The input stays fully ENABLED and
   * editable throughout — inference is best-effort and must never gate the member (an edit
   * simply wins over the pending result), and its failure is silent, so this component renders
   * no error state for it at all. The affordance needs no message-catalog string: `aria-busy` is
   * the accessible signal and the border is decoration.
   */
  import { ArrowSquareOut, Files, Warning, X } from '$lib/components/icons';
  import { m } from '$lib/paraglide/messages';
  import type { FolderOption, StagedFile, StagedRejection } from '$lib/upload';

  let {
    staged,
    onremove,
    onconfirm,
    onsetdate,
    onmanagefolders,
    folderOptions = []
  }: {
    staged: StagedFile[];
    onremove: (localId: string) => void;
    onconfirm: (folderId: string | null) => void;
    onsetdate?: (localId: string, date: string) => void;
    onmanagefolders?: () => void;
    folderOptions?: FolderOption[];
  } = $props();

  // Batch-scoped folder selection (design-notes.md §3); "" is the fixed "no folder" default
  // option and maps to `null` at confirm time (FR-007).
  let selectedFolderId = $state('');

  const validFiles = $derived(staged.filter((file) => file.rejection == null));
  const rejectedFiles = $derived(
    staged.filter((file) => file.rejection != null)
  );
  const orderedFiles = $derived([...validFiles, ...rejectedFiles]);

  // Dynamic-by-key message lookup (mirrors the resolver in this component's own test): the
  // rejection reason key/params are decided by `$lib/upload/validate.ts`, never by this
  // presentational component.
  function resolveReason(rejection: StagedRejection): string {
    const messages = m as unknown as Record<
      string,
      (params?: Record<string, unknown>) => string
    >;
    return messages[rejection.reasonKey]!(rejection.params);
  }
</script>

<section class="staged-list" data-testid="staged-list">
  <h2 class="staged-heading">
    {m.upload_staged_heading({ count: validFiles.length })}
  </h2>
  {#if validFiles.length > 0}
    <div class="folder-picker">
      <label class="folder-label" for="staged-folder-select">
        {m.upload_staged_folder_label()}
      </label>
      <select
        id="staged-folder-select"
        class="folder-select"
        data-testid="folder-select"
        bind:value={selectedFolderId}
      >
        <option value="">{m.upload_staged_no_folder()}</option>
        {#each folderOptions as folder (folder.id)}
          <option value={folder.id}>{folder.name}</option>
        {/each}
      </select>
      {#if onmanagefolders}
        <button
          type="button"
          class="manage-folders"
          data-testid="manage-folders"
          onclick={onmanagefolders}
        >
          {m.upload_manage_folders()}
          <ArrowSquareOut size="0.8125rem" aria-hidden="true" />
        </button>
      {/if}
    </div>
  {/if}
  <ul class="staged-rows">
    {#each orderedFiles as file (file.localId)}
      {@const rejected = file.rejection != null}
      <li
        class="staged-row"
        class:rejected
        data-testid={`staged-row-${file.localId}`}
        data-rejected={rejected}
      >
        <div class="staged-row-main">
          <span class="staged-icon" aria-hidden="true">
            {#if rejected}
              <Warning size={16} />
            {:else}
              <Files size={16} />
            {/if}
          </span>
          <span class="staged-name">{file.name}</span>
          {#if !rejected}
            <span class="staged-date-label" aria-hidden="true">
              {m.upload_staged_date_label()}
            </span>
            <input
              type="date"
              class="staged-date"
              class:pending={file.datePending}
              data-testid={`staged-date-${file.localId}`}
              data-date-pending={file.datePending}
              value={file.date}
              aria-label={`${m.upload_staged_date_label()} ${file.name}`}
              aria-busy={file.datePending ? 'true' : undefined}
              onchange={(event) =>
                onsetdate?.(file.localId, event.currentTarget.value)}
            />
          {/if}
          <button
            type="button"
            class="staged-remove"
            data-testid="staged-remove"
            aria-label={m.upload_action_remove()}
            onclick={() => onremove(file.localId)}
          >
            <X size={14} />
          </button>
        </div>
        {#if file.rejection != null}
          <p class="staged-reason" data-testid="staged-reason" role="alert">
            {resolveReason(file.rejection)}
          </p>
        {/if}
      </li>
    {/each}
  </ul>
  {#if validFiles.length > 0}
    <button
      type="button"
      class="staged-confirm"
      data-testid="staged-confirm"
      onclick={() =>
        onconfirm(selectedFolderId === '' ? null : selectedFolderId)}
    >
      {m.upload_staged_confirm({ count: validFiles.length })}
    </button>
  {/if}
</section>

<style>
  .staged-list {
    display: flex;
    flex-direction: column;
    gap: 0.75rem;
  }

  .staged-heading {
    margin: 0;
    font-size: 0.875rem;
    font-weight: 600;
    color: var(--color-text);
  }

  .folder-picker {
    display: flex;
    align-items: center;
    gap: 0.5rem;
    flex-wrap: wrap;
  }

  .folder-label {
    font-size: 0.75rem;
    font-weight: 500;
    color: var(--color-text-muted);
  }

  .folder-select {
    padding: 0.3125rem 0.625rem;
    border: 1px solid var(--color-border);
    border-radius: 0.375rem;
    background: var(--color-surface);
    color: var(--color-text);
    font-size: 0.78125rem;
  }

  .folder-select:focus-visible {
    outline: none;
    box-shadow: var(--focus-ring-accent);
  }

  .manage-folders {
    display: inline-flex;
    align-items: center;
    gap: 0.3125rem;
    padding: 0;
    border: none;
    background: transparent;
    color: var(--color-accent);
    font: inherit;
    font-size: 0.78125rem;
    font-weight: 500;
    cursor: pointer;
  }

  .manage-folders:hover {
    text-decoration: underline;
  }

  .manage-folders:focus-visible {
    border-radius: 0.25rem;
    outline: none;
    box-shadow: var(--focus-ring-accent);
  }

  .staged-rows {
    display: flex;
    flex-direction: column;
    gap: 0.5rem;
    margin: 0;
    padding: 0;
    list-style: none;
  }

  .staged-row {
    display: flex;
    flex-direction: column;
    gap: 0.375rem;
    padding: 0.625rem 0.875rem;
    border: 1px solid var(--color-border);
    border-radius: 0.4375rem;
    background: var(--color-surface);
  }

  .staged-row.rejected {
    border-color: var(--color-danger-line);
    background: var(--color-danger-soft);
  }

  .staged-row-main {
    display: flex;
    align-items: center;
    gap: 0.625rem;
  }

  .staged-icon {
    display: inline-flex;
    flex: none;
    color: var(--color-text-faint);
  }

  .staged-row.rejected .staged-icon {
    color: var(--color-danger);
  }

  .staged-name {
    flex: 1;
    min-width: 0;
    overflow: hidden;
    color: var(--color-text);
    font-size: 0.8125rem;
    white-space: nowrap;
    text-overflow: ellipsis;
  }

  .staged-row.rejected .staged-name {
    font-weight: 500;
  }

  .staged-date-label {
    flex: none;
    color: var(--color-text-muted);
    font-family: var(--font-mono);
    font-size: 0.71875rem;
  }

  .staged-date {
    flex: none;
    padding: 0.1875rem 0.4375rem;
    border: 1px solid var(--color-border);
    border-radius: 0.3125rem;
    background: var(--color-surface);
    color: var(--color-text);
    font-family: var(--font-mono);
    font-size: 0.71875rem;
  }

  .staged-date:focus-visible {
    outline: none;
    box-shadow: var(--focus-ring-accent);
  }

  /* FR-012-3a pending affordance: while `infer_doc_date.php` is in flight for this row the date
     input reads as provisional — a softly pulsing accent border, no spinner, no extra text (the
     field stays fully editable throughout, and an edit simply wins). Purely decorative: the
     machine-readable signal is `aria-busy="true"` on the input itself, so nothing here needs a
     message-catalog string. Motion is dropped entirely under `prefers-reduced-motion`, leaving
     the static accent border as the affordance. */
  .staged-date.pending {
    border-color: var(--color-accent);
    animation: staged-date-pending 1.4s ease-in-out infinite;
  }

  @keyframes staged-date-pending {
    0%,
    100% {
      opacity: 1;
    }
    50% {
      opacity: 0.55;
    }
  }

  @media (prefers-reduced-motion: reduce) {
    .staged-date.pending {
      animation: none;
    }
  }

  .staged-reason {
    margin: 0;
    color: var(--color-danger);
    font-family: var(--font-mono);
    font-size: 0.71875rem;
  }

  .staged-remove {
    display: inline-flex;
    flex: none;
    align-items: center;
    justify-content: center;
    padding: 0.25rem;
    border: none;
    border-radius: 0.3125rem;
    background: transparent;
    color: var(--color-text-faint);
    cursor: pointer;
  }

  .staged-remove:hover {
    background: var(--color-danger-soft);
    color: var(--color-danger);
  }

  .staged-remove:focus-visible {
    outline: none;
    box-shadow: var(--focus-ring-accent);
  }

  .staged-confirm {
    align-self: flex-start;
    padding: 0.5rem 1.125rem;
    border: none;
    border-radius: 0.375rem;
    background: var(--color-accent);
    color: var(--color-accent-contrast);
    font-size: 0.8125rem;
    font-weight: 600;
    cursor: pointer;
  }

  .staged-confirm:hover {
    opacity: 0.9;
  }

  .staged-confirm:focus-visible {
    outline: none;
    box-shadow: var(--focus-ring-accent);
  }
</style>
