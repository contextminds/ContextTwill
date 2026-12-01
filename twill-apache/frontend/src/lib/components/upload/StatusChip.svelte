<script lang="ts">
  /**
   * StatusChip — the shared small display-state chip for a document's processing state
   * (feature 010-document-upload-ingestion, T023; design-notes.md §4 "StatusChip"). This is
   * the ONE place the five-state → label/icon/color mapping lives; it is reused, unmodified,
   * by `CurrentUploads.svelte` (US1/US2 session uploads) and by the upload-history table's
   * unfinished rows (US4, `HistoryTable.svelte`) — neither should re-implement this mapping.
   *
   * Prop: `{ state: ProcessingState }` — one of the five member-visible processing states
   * (`$lib/upload`'s `ProcessingState`; the frontend never invents a sixth — data-model.md §2).
   * Purely presentational: no polling, no timers, no derivation of ITS OWN state — the caller
   * (the upload store, joined via `presentation.ts`) decides which state to pass.
   *
   * `role="status"` lets an ancestor `aria-live="polite"` region (research.md D-011,
   * `CurrentUploads.svelte`) announce a chip's change without the chip itself stealing focus.
   * `data-state` is a plain data attribute (not a CSS class) so consumers/tests can key off the
   * state without depending on icon markup or color tokens.
   */
  import {
    CheckCircle,
    CircleNotch,
    Clock,
    XCircle
  } from '$lib/components/icons';
  import { m } from '$lib/paraglide/messages';
  import type { ProcessingState } from '$lib/upload';

  let { state }: { state: ProcessingState } = $props();

  type Tone = 'neutral' | 'accent' | 'danger';

  const TONE_BY_STATE: Record<ProcessingState, Tone> = {
    uploading: 'neutral',
    waiting: 'neutral',
    processing: 'neutral',
    processed: 'accent',
    failed: 'danger'
  };

  const LABEL_BY_STATE: Record<ProcessingState, () => string> = {
    uploading: m.upload_state_uploading,
    waiting: m.upload_state_waiting,
    processing: m.upload_state_processing,
    processed: m.upload_state_processed,
    failed: m.upload_state_failed
  };

  const tone = $derived(TONE_BY_STATE[state]);
  const label = $derived(LABEL_BY_STATE[state]());
  // uploading/processing share the rotating-spinner icon (design-notes.md §4); waiting gets a
  // clock, processed a check-circle, failed an x-circle.
  const spinning = $derived(state === 'uploading' || state === 'processing');
</script>

<span
  role="status"
  data-testid="status-chip"
  data-state={state}
  class="status-chip"
  class:tone-accent={tone === 'accent'}
  class:tone-danger={tone === 'danger'}
>
  <span class="icon" class:spin={spinning}>
    {#if state === 'waiting'}
      <Clock size={11} aria-hidden="true" />
    {:else if state === 'processed'}
      <CheckCircle size={11} aria-hidden="true" />
    {:else if state === 'failed'}
      <XCircle size={11} aria-hidden="true" />
    {:else}
      <CircleNotch size={11} aria-hidden="true" />
    {/if}
  </span>
  <span>{label}</span>
</span>

<style>
  .status-chip {
    display: inline-flex;
    align-items: center;
    gap: 0.25rem;
    padding: 0.125rem 0.5625rem;
    border: 1px solid var(--color-border);
    border-radius: 0.3125rem;
    background: var(--color-hover);
    color: var(--color-text-muted);
    font-family: var(--font-mono);
    font-size: 0.6875rem;
    font-weight: 600;
    line-height: 1.4;
    white-space: nowrap;
  }

  .status-chip.tone-accent {
    border-color: var(--color-accent-line);
    background: var(--color-accent-soft);
    color: var(--color-accent);
  }

  .status-chip.tone-danger {
    border-color: var(--color-danger-line);
    background: var(--color-danger-soft);
    color: var(--color-danger);
  }

  .icon {
    display: inline-flex;
    flex: none;
  }

  .icon.spin {
    animation: status-chip-spin 1s linear infinite;
  }

  @keyframes status-chip-spin {
    from {
      transform: rotate(0deg);
    }
    to {
      transform: rotate(360deg);
    }
  }

  @media (prefers-reduced-motion: reduce) {
    .icon.spin {
      animation: none;
    }
  }
</style>
