<script lang="ts">
  /**
   * DraftAttachment — one local file attached to the composer before it has been sent
   * (011-ai-assistant, US3, T054). Authoritative contract: `DraftAttachment.svelte.test.ts`
   * (T048) — this component matches its pinned prop/DOM contract EXACTLY.
   *
   * Renders exactly one `DraftAttachment` (`$lib/assistant`, data-model.md §3) as a small
   * chip: the display name always renders; a `rejected` draft (FR-020 —
   * `$lib/assistant/attachments.ts`'s `validateAttachment` runs client-side, before upload)
   * additionally renders its mapped reason as an accessible alert and switches the chip to the
   * danger register (tokens.md "--color-danger" / "--color-danger-soft" -> "rejected
   * attachment"). The remove control is ALWAYS present and operable, rejected or not (mirrors
   * `src/lib/components/upload/StagedList.svelte`'s "valid or rejected — both are removable the
   * same way", feature 010) — the member can discard a rejected draft just as freely as a valid
   * one.
   *
   * REASON -> MESSAGE KEY MAPPING (the one place this decision lives, per this component's own
   * test file header — `data-model.md`'s `rejected.reason` union carries no i18n mapping of its
   * own): `'size'` -> `m.assistant_attachment_too_large()`, `'format'` ->
   * `m.assistant_attachment_unsupported()`.
   *
   * PRESENTATIONAL ONLY (decisions-log.md "T017" seam #2): props + one callback, no store
   * import. `onRemove()` is called with NO arguments — this component owns exactly one
   * attachment (unlike `StagedList`'s list-level `onremove(localId)`), so there is nothing to
   * identify; the caller (`Composer.svelte`, T055) closes over which draft this instance is.
   *
   * DOM CONTRACT: root `[data-testid="draft-attachment"]` with `data-rejected="true"|"false"`
   * (an explicit string, never a bare boolean attribute — mirrors `Dropzone.svelte`'s
   * `data-dragging` precedent) as the danger-styling hook; name
   * `[data-testid="draft-attachment-name"]` (verbatim `attachment.name`); reason
   * `[data-testid="draft-attachment-reason"]` with `role="alert"`, present IFF
   * `attachment.rejected` (mirrors `StagedList.svelte`'s identical "a rejection just appeared,
   * announce it without moving focus" reasoning); remove
   * `[data-testid="draft-attachment-remove"]`, a `<button type="button">` with
   * `aria-label={m.assistant_attachment_remove()}`.
   *
   * STYLE (design-notes.md/tokens.md — no captured screenshot exists for this exact pre-send
   * chip; the prototype's `handleAttach` fabricates files with no real UI, design-notes.md
   * "Prototype scaffolding NOT to port"): a small chip on `--color-surface` with a 1px
   * `--color-border`, `--radius-surface`, compact padding, an ellipsized name. The rejected
   * variant mirrors `StagedList.svelte`'s own rejected-row register (feature 010, judgment call
   * per this task's dispatch): `--color-danger-soft` fill, `--color-danger-line` border,
   * `--color-danger` reason text; the remove control's hover also tints danger on that same
   * mirrored precedent (removing a draft reads as a destructive action regardless of variant).
   * The leading icon (`File`/`Warning`, `aria-hidden`) is decorative polish mirroring
   * `StagedList.svelte`'s identical icon-per-row idiom; it is not part of the pinned DOM
   * contract and carries no test dependency.
   */
  import { File, Warning, X } from '$lib/components/icons';
  import { m } from '$lib/paraglide/messages';
  import type { DraftAttachment } from '$lib/assistant';

  type Props = {
    attachment: DraftAttachment;
    onRemove: () => void;
  };

  let { attachment, onRemove }: Props = $props();

  /** Reason -> message key mapping (component header "REASON -> MESSAGE KEY MAPPING") — the
   *  ONLY place this union is resolved to display text; nothing downstream re-maps it. */
  const REASON_MESSAGE: Record<
    NonNullable<DraftAttachment['rejected']>['reason'],
    () => string
  > = {
    size: m.assistant_attachment_too_large,
    format: m.assistant_attachment_unsupported
  };

  /** Drives `data-rejected` (component header "DOM CONTRACT") — computed once here so the
   *  attribute and the rejected-variant styling can never disagree. */
  const rejected = $derived(attachment.rejected != null);
</script>

<div
  class="draft-attachment"
  data-testid="draft-attachment"
  data-rejected={rejected ? 'true' : 'false'}
>
  <div class="draft-attachment-main">
    <span class="draft-attachment-icon" aria-hidden="true">
      {#if rejected}
        <Warning size={12} />
      {:else}
        <File size={12} />
      {/if}
    </span>
    <span class="draft-attachment-name" data-testid="draft-attachment-name">
      {attachment.name}
    </span>
    <button
      type="button"
      class="draft-attachment-remove"
      data-testid="draft-attachment-remove"
      aria-label={m.assistant_attachment_remove()}
      onclick={() => onRemove()}
    >
      <X size={11} aria-hidden="true" />
    </button>
  </div>
  {#if attachment.rejected}
    {@const reasonText = REASON_MESSAGE[attachment.rejected.reason]()}
    <p
      class="draft-attachment-reason"
      data-testid="draft-attachment-reason"
      role="alert"
    >
      {reasonText}
    </p>
  {/if}
</div>

<style>
  .draft-attachment {
    display: inline-flex;
    flex-direction: column;
    gap: 0.25rem;
    max-width: 13.75rem; /* 220px — keeps the ellipsized name compact; no capture to pin this */
    padding: 0.375rem 0.5rem; /* compact padding, design-notes.md "a small chip" */
    border: 1px solid var(--color-border);
    border-radius: var(--radius-surface);
    background: var(--color-surface);
  }

  .draft-attachment[data-rejected='true'] {
    border-color: var(--color-danger-line);
    background: var(--color-danger-soft);
  }

  .draft-attachment-main {
    display: flex;
    align-items: center;
    gap: 0.375rem;
  }

  .draft-attachment-icon {
    display: inline-flex;
    flex: none;
    color: var(--color-text-faint);
  }

  .draft-attachment[data-rejected='true'] .draft-attachment-icon {
    color: var(--color-danger);
  }

  .draft-attachment-name {
    flex: 1;
    min-width: 0;
    overflow: hidden;
    color: var(--color-text);
    font-size: 0.75rem;
    white-space: nowrap;
    text-overflow: ellipsis;
  }

  .draft-attachment-reason {
    margin: 0;
    color: var(--color-danger);
    font-family: var(--font-mono);
    font-size: 0.6875rem;
  }

  .draft-attachment-remove {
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

  .draft-attachment-remove:hover {
    background: var(--color-danger-soft);
    color: var(--color-danger);
  }

  .draft-attachment-remove:focus-visible {
    outline: none;
    box-shadow: var(--focus-ring-accent);
  }
</style>
