<script lang="ts">
  import { onDestroy } from 'svelte';

  import AuthField from '$lib/components/auth/AuthField.svelte';
  import FormBanner from '$lib/components/auth/FormBanner.svelte';
  import PrimaryButton from '$lib/components/auth/PrimaryButton.svelte';
  import { m } from '$lib/paraglide/messages';
  import { shell } from '$lib/shell';
  import { updateUser } from '$lib/user-settings';

  /**
   * Display-name section of the personal-settings page (T035;
   * contracts/settings-page.md § Page composition "Display name" row, §
   * Form behavior "Display name"; data-model.md § Display-name form;
   * SC-006, FR-012).
   *
   * Self-contained — reads `shell.user.nick` directly (no props, same
   * convention as `AccountSection`), seeding a local `$state` value that
   * the user edits via `AuthField`. Save is natively `disabled` unless the
   * trimmed value differs from `shell.user.nick` (dirty) AND is 1-30 chars
   * (empty/whitespace-only and >30-char values are rejected); the >30 case
   * additionally surfaces an inline length error through `AuthField`'s
   * `error` prop. `AuthField`'s own label is reused for the accessible name
   * (no dedicated field-label message key exists) but visually hidden via a
   * scoped `:global()` override of its `.label-row` — the design shows only
   * hint text directly above the bare input (screenshots/desktop-settings-
   * light.png), matching the cross-component styling precedent already used
   * by `.sections > :global(*)` in the route file.
   *
   * On submit the TRIMMED value is sent via `updateUser({ nick })`. Success
   * mutates `shell.user.nick` IN PLACE (so the sidebar `UserIdentity`
   * reflects the new name without a reload, per SC-006) and shows a
   * `role="status"` success badge that auto-hides after ~2.8s
   * (contracts/settings-page.md § Page composition "success badge
   * (auto-hide)"; design-notes.md). Failure keeps the edited text in the
   * field and shows the feature's shared dismissible `role="alert"`
   * failure notice (contracts/settings-page.md § Accessibility; T009a),
   * leaving `shell.user.nick` untouched; the caught error's detail is
   * logged for diagnostics only, never shown to the user (FR-012). The
   * auto-hide timer is cleared on resubmit and on component destroy so it
   * never fires late against an unmounted component.
   */

  const SUCCESS_BADGE_DURATION_MS = 2800;

  let value = $state(shell.user?.nick ?? '');
  let submitting = $state(false);
  let status = $state<'idle' | 'success' | 'error'>('idle');
  let successTimer: ReturnType<typeof setTimeout> | undefined;

  const trimmed = $derived(value.trim());
  const tooLong = $derived(trimmed.length > 30);
  const pristine = $derived(trimmed === (shell.user?.nick ?? ''));
  const canSubmit = $derived(
    !pristine && trimmed.length >= 1 && trimmed.length <= 30 && !submitting
  );

  function clearSuccessTimer(): void {
    if (successTimer !== undefined) {
      clearTimeout(successTimer);
      successTimer = undefined;
    }
  }

  async function handleSubmit(event: SubmitEvent): Promise<void> {
    event.preventDefault();

    if (!canSubmit) {
      return;
    }

    clearSuccessTimer();
    submitting = true;
    status = 'idle';

    try {
      await updateUser({ nick: trimmed });
      if (shell.user) {
        shell.user.nick = trimmed;
      }
      status = 'success';
      successTimer = setTimeout(() => {
        status = 'idle';
        successTimer = undefined;
      }, SUCCESS_BADGE_DURATION_MS);
    } catch (error) {
      console.error('Failed to update display name', error);
      status = 'error';
    } finally {
      submitting = false;
    }
  }

  onDestroy(clearSuccessTimer);
</script>

<div class="display-name-section">
  <h2>{m.settings_section_display_name()}</h2>
  <p class="hint">{m.settings_display_name_hint()}</p>

  {#if status === 'success'}
    <FormBanner variant="success" message={m.settings_saved_badge()} />
  {:else if status === 'error'}
    <FormBanner
      variant="error"
      dismissible
      message={m.settings_save_failed_notice()}
      onDismiss={() => (status = 'idle')}
    />
  {/if}

  <form onsubmit={handleSubmit}>
    <div class="name-field">
      <AuthField
        label={m.settings_section_display_name()}
        placeholder={m.settings_display_name_placeholder()}
        bind:value
        error={tooLong ? m.settings_name_length_error() : undefined}
      />
    </div>

    <PrimaryButton
      label={m.settings_save()}
      loadingLabel={m.settings_saving()}
      loading={submitting}
      disabled={!canSubmit}
      fullWidth={false}
    />
  </form>
</div>

<style>
  .display-name-section {
    display: flex;
    flex-direction: column;
  }

  h2 {
    margin: 0 0 0.375rem;
    color: var(--color-text);
    font-size: 0.8125rem;
    font-weight: 600;
  }

  .hint {
    margin: 0 0 1.25rem;
    color: var(--color-text-faint);
    font-size: 0.8125rem;
    line-height: 1.5;
  }

  form {
    display: flex;
    flex-direction: column;
  }

  /* The design shows the bare input directly under the hint text, with no
     second visible label repeating the section heading (screenshots/
     desktop-settings-light.png). `AuthField` always renders a label for
     accessibility, so it stays in the accessible tree but is visually
     hidden here (same technique as `.sr-only` in src/app.css). */
  .name-field :global(.label-row) {
    position: absolute;
    width: 1px;
    height: 1px;
    padding: 0;
    margin: -1px;
    overflow: hidden;
    clip: rect(0, 0, 0, 0);
    white-space: nowrap;
    border: 0;
  }
</style>
