<script lang="ts">
  /**
   * HistoryTable — the workspace-wide "Upload history" table (feature
   * 010-document-upload-ingestion, T062; US4 "Review upload history";
   * design-notes.md §5 "Upload history (right column)"). Purely presentational: it
   * renders whatever `history` window and `error` flag the caller (the upload page,
   * T063, joined against the `upload` store) supplies, and never fetches or paginates
   * itself — clicking "Show more" only invokes `onshowmore`; growing the listing window
   * (research.md D-005: 50, then the 1000 backend maximum) is entirely the store's
   * concern.
   *
   * Props:
   * - `history`: the current listing window. `entries` is already newest-first,
   *   verbatim from the backend (FR-014) — this component never re-sorts it.
   * - `error`: true only after the store's most recent history fetch (initial or
   *   retry) failed.
   * - `onshowmore`/`onretry`: forwarded straight to the store's `showMore()`/
   *   `retryHistory()`.
   *
   * State precedence (mutually exclusive; design-notes.md §5 "C5" — no prototype
   * visual exists for these three states, so they are styled from this codebase's
   * existing empty/error idiom, e.g. `DocumentList`/`EmptyState`): a load `error`
   * wins over an empty listing, which wins over the table. Inside the table, each
   * row's third cell renders a duration chip for a finished entry
   * (`historyRowDuration`, FR-015) or the shared `StatusChip`
   * (`trackedTaskDisplayState`) otherwise — never both.
   */
  import { m } from '$lib/paraglide/messages';
  import { getLocale } from '$lib/paraglide/runtime';
  import {
    historyRowDuration,
    trackedTaskDisplayState,
    type HistoryWindow,
    type TrackedTask
  } from '$lib/upload';

  import StatusChip from './StatusChip.svelte';

  let {
    history,
    error,
    onshowmore,
    onretry
  }: {
    history: HistoryWindow;
    error: boolean;
    onshowmore: () => void;
    onretry: () => void;
  } = $props();

  const isEmpty = $derived(!error && history.entries.length === 0);

  function documentName(task: TrackedTask): string {
    return task.documentName ?? task.filename ?? task.taskId;
  }

  function uploadDateLabel(task: TrackedTask): string {
    return new Intl.DateTimeFormat(getLocale(), {
      dateStyle: 'medium',
      timeStyle: 'short'
    }).format(task.dateUploaded);
  }
</script>

{#if error}
  <div class="history-state" data-testid="history-error">
    <p class="state-message">{m.upload_history_error()}</p>
    <button
      type="button"
      class="ghost-button"
      data-testid="history-retry"
      onclick={onretry}
    >
      {m.upload_action_retry()}
    </button>
  </div>
{:else if isEmpty}
  <div class="history-state" data-testid="history-empty">
    <p class="state-message">{m.upload_history_empty()}</p>
  </div>
{:else}
  <div class="table-scroll">
    <table class="history-table" data-testid="history-table">
      <thead>
        <tr>
          <th scope="col">{m.upload_history_col_document()}</th>
          <th scope="col">{m.upload_history_col_upload_date()}</th>
          <th scope="col">{m.upload_history_col_processing_time()}</th>
        </tr>
      </thead>
      <tbody>
        {#each history.entries as task (task.taskId)}
          {@const duration = historyRowDuration(task)}
          <tr data-testid={`history-row-${task.taskId}`}>
            <td>{documentName(task)}</td>
            <td>{uploadDateLabel(task)}</td>
            <td>
              {#if duration !== null}
                <span class="duration-chip" data-testid="history-duration">
                  {duration.minutes < 1
                    ? m.upload_history_duration_under_min()
                    : m.upload_history_duration_minutes({
                        n: String(duration.minutes)
                      })}
                </span>
              {:else}
                <StatusChip state={trackedTaskDisplayState(task)} />
              {/if}
            </td>
          </tr>
        {/each}
      </tbody>
    </table>
  </div>
  {#if !history.exhausted}
    <button
      type="button"
      class="ghost-button show-more"
      data-testid="history-show-more"
      onclick={onshowmore}
    >
      {m.upload_history_show_more()}
    </button>
  {/if}
{/if}

<style>
  .table-scroll {
    overflow-x: auto;
  }

  .history-table {
    width: 100%;
    border-collapse: collapse;
  }

  .history-table thead tr {
    border-block-end: 1px solid var(--color-border);
  }

  .history-table th {
    padding: 0.625rem 0.75rem; /* 10px 12px */
    color: var(--color-text-faint);
    font-family: var(--font-mono);
    font-size: 0.65625rem; /* 10.5px */
    font-weight: 600;
    text-align: left;
    text-transform: uppercase;
    letter-spacing: 0.08em;
  }

  .history-table tbody tr {
    border-block-end: 1px solid var(--color-border-soft);
  }

  .history-table td {
    padding: 0.6875rem 0.75rem; /* 11px 12px */
    color: var(--color-text);
    font-size: 0.8125rem; /* 13px */
    vertical-align: middle;
  }

  .history-table td:nth-child(2) {
    color: var(--color-text-faint);
    font-family: var(--font-mono);
    font-size: 0.71875rem; /* 11.5px */
    white-space: nowrap;
  }

  .duration-chip {
    display: inline-flex;
    align-items: center;
    padding: 0.125rem 0.5625rem;
    border: 1px solid var(--color-accent-line);
    border-radius: 0.3125rem;
    background: var(--color-accent-soft);
    color: var(--color-accent);
    font-family: var(--font-mono);
    font-size: 0.6875rem;
    font-weight: 600;
    white-space: nowrap;
  }

  .ghost-button {
    display: inline-flex;
    align-items: center;
    padding: 0.25rem 0.625rem;
    border: 1px solid var(--color-border);
    border-radius: 0.375rem;
    background: none;
    color: var(--color-text-faint);
    font: inherit;
    font-size: 0.71875rem; /* 11.5px */
    font-weight: 500;
    cursor: pointer;
    transition:
      border-color 0.15s,
      color 0.15s;
  }

  .ghost-button:hover {
    border-color: var(--color-accent);
    color: var(--color-accent);
  }

  .ghost-button:focus-visible {
    outline: none;
    box-shadow: var(--focus-ring-accent);
  }

  .show-more {
    margin-top: 0.625rem;
  }

  .history-state {
    display: flex;
    flex-direction: column;
    align-items: center;
    gap: 0.75rem;
    padding: 1.5rem 1rem;
    text-align: center;
  }

  .state-message {
    margin: 0;
    max-width: 22rem;
    color: var(--color-text-muted);
    font-size: 0.8125rem;
    line-height: 1.5;
  }
</style>
