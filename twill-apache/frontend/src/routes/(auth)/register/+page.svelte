<script lang="ts">
  import { goto } from '$app/navigation';
  import { resolve } from '$app/paths';
  import { onMount } from 'svelte';
  import { resolveErrorMessage } from '$lib/auth';
  import { register } from '$lib/auth/api/endpoints';
  import { mapAuthError, mapAuthTransportError } from '$lib/auth/api/errors';
  import { setRegistrationFlow } from '$lib/auth/flow-state.svelte';
  import { isPasswordPairValid } from '$lib/auth/validation/password';
  import AuthField from '$lib/components/auth/AuthField.svelte';
  import BackLink from '$lib/components/auth/BackLink.svelte';
  import FormBanner from '$lib/components/auth/FormBanner.svelte';
  import FormHeading from '$lib/components/auth/FormHeading.svelte';
  import PrimaryButton from '$lib/components/auth/PrimaryButton.svelte';
  import StepProgress from '$lib/components/auth/StepProgress.svelte';
  import SupportLine from '$lib/components/auth/SupportLine.svelte';
  import PasswordPair from '$lib/components/common/PasswordPair.svelte';
  import RuntimeConfigStatus from '$lib/components/runtime-config/RuntimeConfigStatus.svelte';
  import { currentLanguage } from '$lib/platform/i18n/index.svelte';
  import { m } from '$lib/paraglide/messages';
  import { runtimeConfiguration } from '$lib/runtime-config';

  let email = $state('');
  let nick = $state('');
  let password = $state('');
  let repeat = $state('');
  let masterKey = $state('');
  let masterKeyMissing = $state(false);
  let submitting = $state(false);
  let errorMessage = $state<string | null>(null);

  const config = $derived(runtimeConfiguration.value);
  const protectedSignUp = $derived(config?.protectedOperations.signUp === true);
  const canSubmit = $derived(
    config !== null &&
      email.length > 0 &&
      isPasswordPairValid(password, repeat) &&
      !submitting
  );

  onMount(() => runtimeConfiguration.load());

  function clearError(): void {
    errorMessage = null;
  }

  async function handleSubmit(event: SubmitEvent): Promise<void> {
    event.preventDefault();

    const policy = config;
    if (!canSubmit || !policy) {
      return;
    }
    if (policy.protectedOperations.signUp && !masterKey.trim()) {
      masterKeyMissing = true;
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
          locale: currentLanguage(),
          ...(policy.protectedOperations.signUp ? { masterKey } : {})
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

      masterKey = '';
      if (policy.backendEmailEnabled) {
        setRegistrationFlow({ email, password, nick: nick || undefined });
        await goto(resolve('/register/check-email'));
      } else {
        await goto(resolve('/sign-in'));
      }
    } finally {
      submitting = false;
    }
  }
</script>

<BackLink href="/sign-in" label={m.auth_register_back_to_signin()} />
{#if config?.backendEmailEnabled}
  <StepProgress currentStep={1} />
{/if}
<FormHeading heading={m.auth_register_heading()} />
<RuntimeConfigStatus />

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
  <PasswordPair
    passwordLabel={m.auth_register_password_label()}
    confirmationLabel={m.auth_register_repeat_label()}
    mismatchMessage={m.auth_register_repeat_mismatch()}
    bind:password
    bind:confirmation={repeat}
  />
  {#if protectedSignUp}
    <AuthField
      label={m.protected_operation_master_key()}
      type="password"
      autocomplete="off"
      disabled={submitting}
      error={masterKeyMissing
        ? m.protected_operation_master_key_required()
        : undefined}
      aria-required="true"
      bind:value={masterKey}
      oninput={() => {
        masterKeyMissing = false;
        clearError();
      }}
    />
  {/if}

  <PrimaryButton
    label={m.auth_register_submit()}
    loadingLabel={m.auth_register_submit_loading()}
    loading={submitting}
    disabled={!canSubmit}
  />
</form>

<SupportLine />
