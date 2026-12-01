<script lang="ts">
  import { goto } from '$app/navigation';
  import { resolve } from '$app/paths';
  import { resolveErrorMessage } from '$lib/auth';
  import { register } from '$lib/auth/api/endpoints';
  import { mapAuthError, mapAuthTransportError } from '$lib/auth/api/errors';
  import { setRegistrationFlow } from '$lib/auth/flow-state.svelte';
  import { validatePassword } from '$lib/auth/validation/password';
  import AuthField from '$lib/components/auth/AuthField.svelte';
  import BackLink from '$lib/components/auth/BackLink.svelte';
  import FormBanner from '$lib/components/auth/FormBanner.svelte';
  import FormHeading from '$lib/components/auth/FormHeading.svelte';
  import PasswordField from '$lib/components/auth/PasswordField.svelte';
  import PasswordRules from '$lib/components/auth/PasswordRules.svelte';
  import PrimaryButton from '$lib/components/auth/PrimaryButton.svelte';
  import StepProgress from '$lib/components/auth/StepProgress.svelte';
  import SupportLine from '$lib/components/auth/SupportLine.svelte';
  import { currentLanguage } from '$lib/platform/i18n/index.svelte';
  import { m } from '$lib/paraglide/messages';

  let email = $state('');
  let nick = $state('');
  let password = $state('');
  let repeat = $state('');
  let submitting = $state(false);
  let errorMessage = $state<string | null>(null);

  const passwordValidation = $derived(validatePassword(password));
  const repeatMismatch = $derived(repeat.length > 0 && repeat !== password);
  const canSubmit = $derived(
    email.length > 0 &&
      passwordValidation.valid &&
      repeat.length > 0 &&
      repeat === password &&
      !submitting
  );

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
        response = await register({
          email,
          password,
          nick: nick || undefined,
          locale: currentLanguage()
        });
      } catch (err) {
        errorMessage = resolveErrorMessage(
          mapAuthTransportError('register', err)
        );
        return;
      }

      if (!response.ok) {
        errorMessage = resolveErrorMessage(
          mapAuthError('register', response.status)
        );
        return;
      }

      setRegistrationFlow({ email, password, nick: nick || undefined });
      await goto(resolve('/register/check-email'));
    } finally {
      submitting = false;
    }
  }
</script>

<BackLink href="/sign-in" label={m.auth_register_back_to_signin()} />
<StepProgress currentStep={1} />
<FormHeading heading={m.auth_register_heading()} />

{#if errorMessage}
  <FormBanner variant="error" message={errorMessage} />
{/if}

<form onsubmit={handleSubmit}>
  <AuthField
    label={m.auth_register_email_label()}
    type="email"
    autocomplete="email"
    placeholder="you@organisation.com"
    invalid={Boolean(errorMessage)}
    bind:value={email}
    oninput={clearError}
  />
  <AuthField
    label={m.auth_register_nick_label()}
    optional
    hint={m.auth_register_nick_hint()}
    autocomplete="nickname"
    placeholder="How your name appears to others"
    bind:value={nick}
  />
  <PasswordField
    label={m.auth_register_password_label()}
    autocomplete="new-password"
    bind:value={password}
  />
  <PasswordRules {password} />
  <PasswordField
    label={m.auth_register_repeat_label()}
    autocomplete="new-password"
    error={repeatMismatch ? m.auth_register_repeat_mismatch() : undefined}
    bind:value={repeat}
  />

  <PrimaryButton
    label={m.auth_register_submit()}
    loadingLabel={m.auth_register_submit_loading()}
    loading={submitting}
    disabled={!canSubmit}
  />
</form>

<SupportLine />
