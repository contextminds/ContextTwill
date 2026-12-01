<script lang="ts">
  import { goto } from '$app/navigation';
  import { resolve } from '$app/paths';
  import { resolveErrorMessage } from '$lib/auth';
  import { resetPassword } from '$lib/auth/api/endpoints';
  import { mapAuthError, mapAuthTransportError } from '$lib/auth/api/errors';
  import { setRecoveryFlow } from '$lib/auth/flow-state.svelte';
  import AuthField from '$lib/components/auth/AuthField.svelte';
  import BackLink from '$lib/components/auth/BackLink.svelte';
  import FormBanner from '$lib/components/auth/FormBanner.svelte';
  import FormHeading from '$lib/components/auth/FormHeading.svelte';
  import PrimaryButton from '$lib/components/auth/PrimaryButton.svelte';
  import SupportLine from '$lib/components/auth/SupportLine.svelte';
  import { m } from '$lib/paraglide/messages';

  let email = $state('');
  let submitting = $state(false);
  let errorMessage = $state<string | null>(null);

  const canSubmit = $derived(email.length > 0 && !submitting);

  function clearError(): void {
    errorMessage = null;
  }

  async function handleSubmit(event: SubmitEvent): Promise<void> {
    event.preventDefault();

    if (!canSubmit) {
      return;
    }

    submitting = true;
    errorMessage = null;

    try {
      let response: Response;

      try {
        // A rejected fetch (offline/DNS/CORS, or the AUTH_REQUEST_TIMEOUT_MS bound
        // firing as a `TimeoutError`) never reaches `.ok`; without this catch it is an
        // unhandled promise rejection and the user sees nothing (research.md D6,
        // tasks.md T075). Scoped to exactly this call so a later `goto`/flow-state
        // failure is never misreported as a transport error.
        response = await resetPassword({ email });
      } catch (err) {
        errorMessage = resolveErrorMessage(
          mapAuthTransportError('reset-password', err)
        );
        return;
      }

      if (!response.ok) {
        errorMessage = resolveErrorMessage(
          mapAuthError('reset-password', response.status)
        );
        return;
      }

      setRecoveryFlow({ email });
      await goto(resolve('/forgot-password/check-email'));
    } finally {
      submitting = false;
    }
  }
</script>

<BackLink href="/sign-in" label={m.auth_forgot_back_to_signin()} />
<FormHeading
  heading={m.auth_forgot_heading()}
  subtitle={m.auth_forgot_subtitle()}
/>

{#if errorMessage}
  <FormBanner variant="error" message={errorMessage} />
{/if}

<form onsubmit={handleSubmit}>
  <AuthField
    label={m.auth_forgot_email_label()}
    type="email"
    autocomplete="email"
    placeholder="you@organisation.com"
    invalid={Boolean(errorMessage)}
    bind:value={email}
    oninput={clearError}
  />

  <PrimaryButton
    label={m.auth_forgot_submit()}
    loadingLabel={m.auth_forgot_submit_loading()}
    loading={submitting}
    disabled={!canSubmit}
  />
</form>

<SupportLine />
