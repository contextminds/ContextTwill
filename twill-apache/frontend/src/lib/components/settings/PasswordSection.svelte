<script lang="ts">
  import { onDestroy } from 'svelte';

  import { validatePassword } from '$lib/auth/validation/password';
  import FormBanner from '$lib/components/auth/FormBanner.svelte';
  import PasswordField from '$lib/components/auth/PasswordField.svelte';
  import PasswordRules from '$lib/components/auth/PasswordRules.svelte';
  import PrimaryButton from '$lib/components/auth/PrimaryButton.svelte';
  import { m } from '$lib/paraglide/messages';
  import { updateUser } from '$lib/user-settings';

  /**
   * Password section of the personal-settings page (T030;
   * contracts/settings-page.md § Page composition "Password" row, § Form
   * behavior; design/design-notes.md § Interaction states "Password" +
   * § Conflicts #1; FR-006/007/008).
   *
   * Self-contained — no props, reads no shell state — composing 002's
   * `PasswordField` (New + Repeat, each with its own show/hide toggle),
   * `PasswordRules` (live checklist driven by the New value, same
   * `validatePassword` gate as registration) and `PrimaryButton`. There is
   * deliberately **no current-password field and no passwordless
   * variant** — the backend contract has neither a current-password
   * parameter nor a has-password signal (spec Clarifications 2026-07-10),
   * so this is the one password form every account gets.
   *
   * Submit is natively `disabled` until all four strength rules are met
   * AND the repeat value exactly matches the new value AND no submit is
   * already in flight. On success it calls `updateUser({ password })`,
   * clears both fields and shows a `role="status"` success badge that
   * auto-hides after ~2.8s (contracts/settings-page.md § Page composition
   * "success badge (auto-hide)"; design-notes.md); the endpoint returns no
   * token, so the session is left untouched (no sign-out/navigation). On
   * failure it shows the feature's shared dismissible `role="alert"`
   * failure notice (contracts/settings-page.md § Accessibility; T009a),
   * keeps both field values, and logs the caught error's detail for
   * diagnostics only (never shown to the user). The auto-hide timer is
   * cleared on resubmit and on component destroy so it never fires late
   * against an unmounted component.
   */

  const SUCCESS_BADGE_DURATION_MS = 2800;

  let newPassword = $state('');
  let repeatPassword = $state('');
  let submitting = $state(false);
  let status = $state<'idle' | 'success' | 'error'>('idle');
  let successTimer: ReturnType<typeof setTimeout> | undefined;

  const validation = $derived(validatePassword(newPassword));
  const mismatch = $derived(
    repeatPassword.length > 0 &&
      newPassword.length > 0 &&
      repeatPassword !== newPassword
  );
  const canSubmit = $derived(
    validation.valid &&
      repeatPassword.length > 0 &&
      repeatPassword === newPassword &&
      !submitting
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
      await updateUser({ password: newPassword });
      newPassword = '';
      repeatPassword = '';
      status = 'success';
      successTimer = setTimeout(() => {
        status = 'idle';
        successTimer = undefined;
      }, SUCCESS_BADGE_DURATION_MS);
    } catch (error) {
      console.error('Failed to change password', error);
      status = 'error';
    } finally {
      submitting = false;
    }
  }

  onDestroy(clearSuccessTimer);
</script>

<div class="password-section">
  <h2>{m.settings_section_password()}</h2>

  {#if status === 'success'}
    <FormBanner
      variant="success"
      message={m.settings_password_updated_badge()}
    />
  {:else if status === 'error'}
    <FormBanner
      variant="error"
      dismissible
      message={m.settings_save_failed_notice()}
      onDismiss={() => (status = 'idle')}
    />
  {/if}

  <form onsubmit={handleSubmit}>
    <PasswordField
      label={m.settings_new_password_label()}
      autocomplete="new-password"
      bind:value={newPassword}
    />
    <PasswordRules password={newPassword} />
    <PasswordField
      label={m.settings_repeat_password_label()}
      autocomplete="new-password"
      error={mismatch ? m.settings_password_mismatch() : undefined}
      bind:value={repeatPassword}
    />

    <PrimaryButton
      label={m.settings_change_password()}
      loadingLabel={m.settings_changing_password()}
      loading={submitting}
      disabled={!canSubmit}
      fullWidth={false}
    />
  </form>
</div>

<style>
  .password-section {
    display: flex;
    flex-direction: column;
  }

  h2 {
    margin: 0 0 1.25rem;
    color: var(--color-text);
    font-size: 0.8125rem;
    font-weight: 600;
  }

  form {
    display: flex;
    flex-direction: column;
  }
</style>
