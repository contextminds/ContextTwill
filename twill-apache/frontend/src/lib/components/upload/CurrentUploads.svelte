<script lang="ts">
  /**
   * CurrentUploads — the "Current uploads" section of the upload screen
   * (feature 010-document-upload-ingestion, T026 + T041; US1 "Upload and
   * stage documents for ingestion" + US2 "Track ingestion progress";
   * design-notes.md §4). Renders one card per `ActiveUpload` confirmed this
   * session, each showing the document name, its confirmed `Created:` date,
   * a `StatusChip` for the joined display state, and — once `failed` — an
   * optional failure-reason box plus a Retry control; purely presentational
   * — the caller (the upload page, joining against the `upload` store) computes
   * each entry's `state`/`reason` and passes them in already joined, and owns
   * retry dispatch.
   *
   * Props:
   * - `uploads`: this session's `ActiveUpload`s, each already carrying its
   *   display `state` (`ProcessingState`) and an optional `reason` — rendered
   *   verbatim, in the order given (this component never sorts or filters).
   * - `onretry(localId)`: invoked by the Retry control on a `failed` card.
   * - `oncancel(localId)` (optional): invoked by the Cancel control, which renders only when
   *   this prop is provided AND the entry's `phase` is `'pending'` (waiting its turn in the
   *   serial queue) or `'uploading'` (in flight). Reuses the `.retry` secondary-button style.
   *
   * The whole card list sits in a single `aria-live="polite"` wrapper
   * (research.md D-011) so a chip's state change is announced to assistive
   * tech without stealing focus, matching `StatusChip`'s own `role="status"`.
   *
   * Failure-reason box (design-notes.md §4 "Failed extras", contracts/
   * upload-flow.md §4): shown only when `state === 'failed'` AND `reason` is
   * a non-empty string ("where one is available" — FR-010); a `failed` card
   * with no reason still shows its `StatusChip` and Retry control, just no
   * box.
   */
  import { Files } from '$lib/components/icons';
  import { m } from '$lib/paraglide/messages';
  import type { ActiveUpload, ProcessingState } from '$lib/upload';

  import StatusChip from './StatusChip.svelte';

  let {
    uploads,
    onretry,
    oncancel
  }: {
    uploads: (ActiveUpload & {
      state: ProcessingState;
      reason?: string | null;
    })[];
    onretry: (localId: string) => void;
    oncancel?: (localId: string) => void;
  } = $props();
</script>

<section
  class="current-uploads"
  data-testid="current-uploads"
  aria-live="polite"
>
  <h2 class="heading">{m.upload_current_heading()}</h2>
  {#if uploads.length > 0}
    <ul class="cards">
      {#each uploads as entry (entry.localId)}
        <li class="card" data-testid={`upload-card-${entry.localId}`}>
          <div class="row-main">
            <span class="file-icon" aria-hidden="true">
              <Files size={16} />
            </span>
            <span class="name" title={entry.documentName}
              >{entry.documentName}</span
            >
            <StatusChip state={entry.state} />
          </div>
          <p class="row-date">
            {m.upload_current_created({ date: entry.date })}
          </p>
          {#if oncancel && (entry.phase === 'pending' || entry.phase === 'uploading')}
            <button
              type="button"
              class="retry"
              data-testid="upload-cancel"
              onclick={() => oncancel(entry.localId)}
            >
              {m.upload_action_cancel()}
            </button>
          {/if}
          {#if entry.state === 'failed'}
            {#if entry.reason}
              <p class="reason" data-testid="upload-reason">{entry.reason}</p>
            {/if}
            <button
              type="button"
              class="retry"
              data-testid="upload-retry"
              aria-label={m.upload_action_retry()}
              onclick={() => onretry(entry.localId)}
            >
              {m.upload_action_retry()}
            </button>
          {/if}
        </li>
      {/each}
    </ul>
  {/if}
</section>

<style>
  .current-uploads {
    display: flex;
    flex-direction: column;
    gap: 0.75rem; /* 12px */
  }

  .heading {
    margin: 0;
    font-size: 0.875rem; /* 14px */
    font-weight: 600;
    color: var(--color-text);
  }

  .cards {
    display: flex;
    flex-direction: column;
    gap: 0.5rem; /* 8px */
    margin: 0;
    padding: 0;
    list-style: none;
  }

  .card {
    padding: 0.75rem 0.875rem; /* 12px 14px */
    border: 1px solid var(--color-border);
    border-radius: 0.4375rem; /* 7px */
    background: var(--color-surface);
  }

  .row-main {
    display: flex;
    align-items: center;
    gap: 0.5rem;
    min-width: 0;
  }

  .file-icon {
    display: inline-flex;
    flex: none;
    color: var(--color-text-faint);
  }

  .name {
    flex: 1;
    min-width: 0;
    overflow: hidden;
    white-space: nowrap;
    text-overflow: ellipsis;
    font-size: 0.8125rem; /* 13px */
    font-weight: 500;
    color: var(--color-text);
  }

  .row-date {
    margin: 0.25rem 0 0;
    font-family: var(--font-mono);
    font-size: 0.71875rem; /* 11.5px */
    color: var(--color-text-faint);
  }

  .reason {
    margin: 0.5rem 0 0; /* 8px */
    padding: 0.5rem 0.625rem; /* 8px 10px */
    border: 1px solid var(--color-danger-line);
    border-radius: 0.3125rem; /* 5px */
    background: var(--color-danger-soft);
    color: var(--color-danger);
    font-family: var(--font-mono);
    font-size: 0.71875rem; /* 11.5px */
    overflow-wrap: break-word;
  }

  .retry {
    display: inline-flex;
    align-items: center;
    margin-top: 0.5rem;
    padding: 0.25rem 0.625rem;
    border: 1px solid var(--color-border);
    border-radius: 0.375rem; /* 6px */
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

  .retry:hover {
    border-color: var(--color-accent);
    color: var(--color-accent);
  }

  .retry:focus-visible {
    outline: none;
    box-shadow: var(--focus-ring-accent);
  }
</style>
