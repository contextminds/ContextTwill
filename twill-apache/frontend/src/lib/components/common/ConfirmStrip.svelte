<script lang="ts">
  /**
   * ConfirmStrip — an INLINE (non-modal, no focus-trap) confirmation panel used
   * by destructive and cautionary actions in the document library and Workspace Settings.
   *
   * Two tones, both token-driven (no hardcoded hex, both themes):
   * - `danger` — document delete (US3) / folder delete (US4): `--color-danger-soft`
   *   background, `--color-danger` accents/confirm button, `--color-danger-line` border.
   * - `amber` — remove-from-folder (US4): `--color-warning-soft` background,
   *   `--color-warning` accents/confirm button, `--color-warning-line` border.
   *
   * The `title`, `message`, and `confirmLabel` are supplied verbatim by the consumer (already
   * localized) since the copy differs per call site (see design-notes.md "Confirmations").
   * The Cancel label is fixed to the shared `library_action_cancel` key so every
   * ConfirmStrip in the app reads identically.
   *
   * a11y (D-013): this is an inline strip, not a dialog — there is no focus trap and no
   * `role="dialog"`/`aria-modal`. Per D-013 it still behaves like a lightweight
   * confirmation: focus moves to the marked child field or Confirm button on mount, and Escape invokes
   * `onCancel` for as long as the strip is mounted (a `document`-level listener added on
   * mount / removed on unmount — see below), mirroring the escape idiom used by
   * `MobileNavDrawer.svelte` without that component's full dialog/focus-trap machinery.
   *
   * Props:
   * - `tone`: `'danger' | 'amber'` — selects the token set above.
   * - `message`: the strip's body copy, pre-localized by the consumer.
   * - `confirmLabel`: the confirm button's label, pre-localized by the consumer.
   * - `onConfirm` / `onCancel`: called on the respective button click (or Escape for cancel).
   * - `children`: optional confirmation fields. Mark the initial focus target with
   *   `data-confirm-initial-focus`.
   * - `confirmDisabled` (optional, default `false` — review fix, US4 truthful-failure follow-up,
   *   Constitution II): disables the confirm button while the consumer's own mutation is in
   *   flight (e.g. `FolderManageBar`'s `pending` prop), so a stray second click while a request
   *   from the FIRST click is still in flight can't fire a second concurrent request. Every
   *   pre-existing caller omits this prop (defaults `false`), so their behavior is unchanged.
   *
   * Testids (pinned contract, reused verbatim by every consumer — see
   * `DocumentDetail.svelte.test.ts` T034): root `confirm-strip`, confirm button
   * `confirm-strip-confirm`, cancel button `confirm-strip-cancel`.
   */
  import type { Snippet } from 'svelte';
  import ActionButton from './ActionButton.svelte';
  import { Warning } from '$lib/components/icons';
  import { m } from '$lib/paraglide/messages';

  let {
    tone,
    title,
    message,
    confirmLabel,
    onConfirm,
    onCancel,
    confirmDisabled = false,
    children
  }: {
    tone: 'danger' | 'amber';
    title?: string;
    message: string;
    confirmLabel: string;
    onConfirm: () => void;
    onCancel: () => void;
    confirmDisabled?: boolean;
    children?: Snippet;
  } = $props();

  let confirmStripEl: HTMLDivElement | undefined = $state();

  // Focus the marked field or confirm button as soon as the strip mounts (it is only ever
  // mounted while open — the consumer wraps it in an `{#if}`), and listen for Escape
  // on `document` for the strip's lifetime (removed on unmount). A document-level
  // listener — rather than a keydown handler on the (non-interactive) root `<div>` —
  // avoids implying dialog/focus-trap semantics this deliberately-inline strip does
  // not have, while still cancelling regardless of which button currently has focus.
  $effect(() => {
    const initialFocus =
      confirmStripEl?.querySelector<HTMLElement>(
        '[data-confirm-initial-focus]'
      ) ??
      confirmStripEl?.querySelector<HTMLButtonElement>(
        '[data-testid="confirm-strip-confirm"]'
      );
    initialFocus?.focus();

    function handleKeydown(event: KeyboardEvent): void {
      if (event.key === 'Escape') {
        event.preventDefault();
        onCancel();
      }
    }

    document.addEventListener('keydown', handleKeydown);
    return () => document.removeEventListener('keydown', handleKeydown);
  });
</script>

<div
  class="confirm-strip"
  class:danger={tone === 'danger'}
  class:amber={tone === 'amber'}
  class:titled={title !== undefined}
  data-testid="confirm-strip"
  bind:this={confirmStripEl}
>
  {#if title !== undefined}
    <div class="title-row">
      <Warning size="0.8125rem" class="strip-icon" aria-hidden="true" />
      <span class="title">{title}</span>
    </div>
  {:else}
    <Warning size="1.125rem" class="strip-icon" aria-hidden="true" />
  {/if}
  <p class="message">{message}</p>
  {#if children}
    <div class="confirmation-content">{@render children()}</div>
  {/if}
  <div class="actions">
    <ActionButton
      tone={tone === 'danger' ? 'danger' : 'neutral'}
      appearance="solid"
      class="confirm-button"
      data-testid="confirm-strip-confirm"
      disabled={confirmDisabled}
      onclick={onConfirm}
    >
      {confirmLabel}
    </ActionButton>
    <ActionButton
      tone="neutral"
      class="cancel-button"
      data-testid="confirm-strip-cancel"
      onclick={onCancel}
    >
      {m.library_action_cancel()}
    </ActionButton>
  </div>
</div>

<style>
  .confirm-strip {
    display: flex;
    flex-direction: column;
    gap: 0.625rem;
    padding: 0.75rem;
    border: 1px solid;
    border-radius: var(--radius-surface);
  }

  .confirm-strip.danger {
    border-color: var(--color-danger-line);
    background: var(--color-danger-soft);
    color: var(--color-danger);
  }

  .confirm-strip.titled {
    display: block;
    padding: 0.75rem 0.875rem;
    border-radius: 0.5rem;
  }

  .title-row {
    display: flex;
    align-items: center;
    gap: 0.375rem;
    margin-block-end: 0.375rem;
  }

  .title {
    font-size: 0.8125rem;
    font-weight: 600;
    line-height: 1.5;
  }

  .confirm-strip.amber {
    border-color: var(--color-warning-line);
    background: var(--color-warning-soft);
    color: var(--color-warning);
  }

  .confirm-strip :global(.strip-icon) {
    flex-shrink: 0;
  }

  .message {
    margin: 0;
    color: var(--color-text);
    font-size: 0.8125rem;
    line-height: 1.4;
  }

  .titled .message {
    margin-block-end: 0.625rem;
    color: var(--color-text-muted);
    font-size: 0.75rem;
    line-height: 1.5;
  }

  .titled .confirmation-content {
    margin-block-end: 0.625rem;
  }

  .actions {
    display: flex;
    justify-content: flex-end;
    gap: 0.5rem;
  }

  .titled .actions {
    justify-content: flex-start;
    gap: 0.375rem;
  }

  .confirm-strip :global(.cancel-button),
  .confirm-strip :global(.confirm-button) {
    padding: 0.375rem 0.75rem;
    border: 1px solid var(--color-border);
    border-radius: var(--radius-control);
    font-size: 0.8125rem;
    font-weight: 600;
    cursor: pointer;
  }

  .confirm-strip :global(.cancel-button) {
    background: var(--color-surface);
    color: var(--color-text-muted);
  }

  .confirm-strip :global(.cancel-button:hover) {
    background: var(--color-hover);
  }

  .confirm-strip :global(.cancel-button:focus-visible) {
    outline: none;
    box-shadow: var(--focus-ring-accent);
  }

  .confirm-strip :global(.confirm-button) {
    border-color: transparent;
    color: var(--color-accent-contrast);
  }

  .danger :global(.confirm-button) {
    background: var(--color-danger);
  }

  .amber :global(.confirm-button) {
    background: var(--color-warning);
  }

  .confirm-strip :global(.confirm-button:not(:disabled):hover) {
    filter: brightness(1.08);
  }

  .confirm-strip :global(.confirm-button:disabled) {
    opacity: 0.6;
    cursor: not-allowed;
  }

  .danger :global(.confirm-button:focus-visible) {
    outline: none;
    box-shadow: var(--focus-ring-danger);
  }

  .amber :global(.confirm-button:focus-visible) {
    outline: none;
    box-shadow: var(--focus-ring-danger);
  }

  .titled :global(.confirm-button) {
    padding: 0.3125rem 1rem;
    border: 0;
    border-radius: 0.3125rem;
    font-size: 0.75rem;
    line-height: 1.5;
  }

  .titled :global(.cancel-button) {
    padding: 0.3125rem 0.625rem;
    border-radius: 0.3125rem;
    background: transparent;
    font-size: 0.75rem;
    font-weight: 400;
    line-height: 1.5;
  }
</style>
