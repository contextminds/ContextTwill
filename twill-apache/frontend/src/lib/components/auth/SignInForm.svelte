<script lang="ts">
  import { onDestroy } from 'svelte';

  import { establishSession, resolveErrorMessage } from '$lib/auth';
  import { login } from '$lib/auth/api/endpoints';
  import { mapAuthError, mapAuthTransportError } from '$lib/auth/api/errors';
  import { m } from '$lib/paraglide/messages';

  import AuthField from './AuthField.svelte';
  import FormBanner from './FormBanner.svelte';
  import InlineLink from './InlineLink.svelte';
  import PasswordField from './PasswordField.svelte';
  import PrimaryButton from './PrimaryButton.svelte';

  let {
    onSignedIn,
    expired = false,
    showRecovery = true,
    disabled = false,
    submitting = $bindable(false)
  }: {
    onSignedIn: (token: string) => void | Promise<void>;
    expired?: boolean;
    showRecovery?: boolean;
    disabled?: boolean;
    submitting?: boolean;
  } = $props();

  let email = $state('');
  let password = $state('');
  let errorMessage = $state<string | null>(null);
  let active = true;
  const canSubmit = $derived(
    email.length > 0 && password.length > 0 && !submitting && !disabled
  );

  onDestroy(() => {
    active = false;
  });

  function clearError(): void {
    errorMessage = null;
  }

  async function handleSubmit(event: SubmitEvent): Promise<void> {
    event.preventDefault();
    if (!canSubmit) return;

    submitting = true;
    errorMessage = null;

    try {
      let token: string;
      try {
        const response = await login(email, password);
        if (!response.ok) {
          errorMessage = resolveErrorMessage(
            mapAuthError('login', response.status)
          );
          return;
        }

        const body = (await response.json()) as { token?: unknown } | null;
        if (typeof body?.token !== 'string' || !body.token.trim()) {
          errorMessage = resolveErrorMessage(mapAuthError('login', null));
          return;
        }
        token = body.token;
      } catch (error) {
        errorMessage = resolveErrorMessage(
          mapAuthTransportError('login', error)
        );
        return;
      }

      if (active) {
        establishSession(token);
        await onSignedIn(token);
      }
    } finally {
      submitting = false;
    }
  }
</script>

{#if errorMessage}
  <FormBanner variant="error" message={errorMessage} />
{:else if expired}
  <FormBanner
    variant="session-expired"
    message={m.auth_signin_session_expired_banner()}
  />
{/if}

<form onsubmit={handleSubmit}>
  <AuthField
    label={m.auth_signin_email_label()}
    type="email"
    autocomplete="email"
    placeholder={m.auth_signin_email_placeholder()}
    invalid={Boolean(errorMessage)}
    {disabled}
    bind:value={email}
    oninput={clearError}
  />
  <PasswordField
    label={m.auth_signin_password_label()}
    autocomplete="current-password"
    invalid={Boolean(errorMessage)}
    {disabled}
    bind:value={password}
    oninput={clearError}
  />

  {#if showRecovery}
    <div class="forgot-row">
      <InlineLink href="/forgot-password" label={m.auth_signin_forgot_link()} />
    </div>
  {/if}

  <PrimaryButton
    label={m.auth_signin_submit()}
    loadingLabel={m.auth_signin_submit_loading()}
    loading={submitting}
    disabled={!canSubmit}
  />
</form>

<style>
  .forgot-row {
    display: flex;
    justify-content: flex-end;
    margin-block: -0.375rem 1.125rem;
    font-size: 0.78125rem;
  }
</style>
