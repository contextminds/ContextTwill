<script lang="ts">
  /**
   * ConfirmStrip — inline (non-modal, no focus-trap), DANGER-ONLY confirmation row for the two
   * workspace-administration destructive actions (feature 008-workspace-team-admin, T025;
   * research.md D-007; contracts/admin-page.md "Localization & a11y"): deleting a non-primary
   * team (FR-010) and removing a member from the immutable `Everyone` team (FR-019). The
   * triggering row is replaced by an instance of this component — the consumer wraps it in an
   * `{#if}`, mounting IS "opening" (T027/T028's own outer testid wraps each call site, e.g.
   * `team-delete-confirm-<teamId>`).
   *
   * Props: `{ message: string; onConfirm: () => void; onCancel: () => void }`. Both button
   * labels are FIXED inside the component (not props) — Confirm = `m.wsadmin_confirm_delete()`
   * ("Delete"), Cancel = `m.wsadmin_cancel()` ("Cancel") — the message catalog offers only one
   * confirm-button label for this feature's two confirmations (decisions-log.md D-014); the
   * caller pre-localizes `message` (e.g. `m.wsadmin_team_delete_confirm({ name })`), rendered
   * VERBATIM as plain text — bold emphasis on the interpolated name/email is a caller markup
   * concern per D-014, not reproduced here since `message` is a plain string.
   *
   * a11y (research.md D-007; contracts "Localization & a11y"): an inline strip, not a dialog —
   * no focus trap, no `role="dialog"`/`aria-modal`. Focus moves to the Confirm button as soon as
   * the strip mounts; a `document`-level `keydown` listener (added on mount, removed on unmount)
   * invokes `onCancel` on Escape for as long as the strip is mounted. A document-level listener
   * — rather than one scoped to the (non-interactive) root — cancels regardless of which button
   * currently has focus, without implying dialog semantics this strip deliberately lacks.
   *
   * Testids (pinned, reused verbatim by every consumer): root `confirm-strip`, confirm button
   * `confirm-strip-confirm`, cancel button `confirm-strip-cancel`.
   *
   * Danger styling: the root always carries a `danger` class wired to the
   * `--color-danger-soft` (background) / `--color-danger` (text, confirm-button background) /
   * `--color-danger-line` (border) tokens (src/app.css); the confirm button's on-solid text uses
   * `--color-accent-contrast`, the app's one "on-solid" text token (shared by accent AND danger
   * solid buttons — there is no separate on-danger token).
   *
   * Deliberately simpler than the mechanically-identical `src/lib/components/library/
   * ConfirmStrip.svelte` (feature 009, read as reference — not imported): no `tone` prop (always
   * danger-tinted — both of this feature's confirmations are danger per D-007) and no
   * `confirmLabel` prop (fixed internally, see above). This is an intentional duplication to
   * keep 008 self-contained (decisions-log.md).
   */
  import { m } from '$lib/paraglide/messages';

  let {
    message,
    onConfirm,
    onCancel
  }: {
    message: string;
    onConfirm: () => void;
    onCancel: () => void;
  } = $props();

  let confirmButtonEl: HTMLButtonElement | undefined = $state();

  // Focus the Confirm button as soon as the strip mounts, and listen for Escape on `document`
  // for the strip's lifetime (listener removed on unmount) — see header comment.
  $effect(() => {
    confirmButtonEl?.focus();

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

<div class="confirm-strip danger" data-testid="confirm-strip">
  <p class="message">{message}</p>
  <div class="actions">
    <button
      type="button"
      class="confirm-button"
      data-testid="confirm-strip-confirm"
      bind:this={confirmButtonEl}
      onclick={onConfirm}
    >
      {m.wsadmin_confirm_delete()}
    </button>
    <button
      type="button"
      class="cancel-button"
      data-testid="confirm-strip-cancel"
      onclick={onCancel}
    >
      {m.wsadmin_cancel()}
    </button>
  </div>
</div>

<style>
  .confirm-strip {
    display: flex;
    flex-wrap: wrap;
    align-items: center;
    justify-content: space-between;
    gap: 0.75rem;
    padding: 0.625rem 1rem;
    border: 1px solid transparent;
  }

  .confirm-strip.danger {
    border-color: var(--color-danger-line);
    background: var(--color-danger-soft);
  }

  .message {
    flex: 1 1 auto;
    min-width: 12rem;
    margin: 0;
    color: var(--color-danger);
    font-size: 0.8125rem;
    line-height: 1.4;
  }

  .actions {
    display: flex;
    flex-shrink: 0;
    gap: 0.5rem;
  }

  .confirm-button,
  .cancel-button {
    padding: 0.375rem 0.875rem;
    border: 1px solid transparent;
    border-radius: var(--radius-control);
    font-size: 0.78125rem;
    font-weight: 600;
    cursor: pointer;
  }

  .confirm-button {
    background: var(--color-danger);
    color: var(--color-accent-contrast);
  }

  .confirm-button:hover {
    filter: brightness(1.08);
  }

  .confirm-button:focus-visible {
    outline: none;
    box-shadow: var(--focus-ring-danger);
  }

  .cancel-button {
    border-color: var(--color-border);
    background: var(--color-surface);
    color: var(--color-text-muted);
  }

  .cancel-button:hover {
    background: var(--color-hover);
  }

  .cancel-button:focus-visible {
    outline: none;
    box-shadow: var(--focus-ring-accent);
  }
</style>
