<script lang="ts">
  import { register } from '$lib/auth/api/endpoints';
  import {
    mapAuthError,
    mapAuthTransportError,
    resolveErrorMessage
  } from '$lib/auth/api/errors';
  import {
    registrationFlow,
    setRegistrationResendState
  } from '$lib/auth/flow-state.svelte';
  import AuthField from '$lib/components/auth/AuthField.svelte';
  import BackLink from '$lib/components/auth/BackLink.svelte';
  import CheckEmailPanel from '$lib/components/auth/CheckEmailPanel.svelte';
  import GhostButton from '$lib/components/auth/GhostButton.svelte';
  import StepProgress from '$lib/components/auth/StepProgress.svelte';
  import SupportLine from '$lib/components/auth/SupportLine.svelte';
  import { currentLanguage } from '$lib/platform/i18n/index.svelte';
  import { m } from '$lib/paraglide/messages';
  import { runtimeConfiguration } from '$lib/runtime-config';

  const flow = $derived(registrationFlow.current);
  const config = $derived(runtimeConfiguration.value);

  let masterKey = $state('');
  let masterKeyMissing = $state(false);
  let resendErrorMessage = $state<string | undefined>(undefined);

  async function handleResend(): Promise<void> {
    const current = registrationFlow.current;
    const policy = config;

    if (
      !current ||
      current.resendState === 'sending' ||
      !policy?.backendEmailEnabled
    ) {
      return;
    }
    if (policy.protectedOperations.signUp && !masterKey.trim()) {
      masterKeyMissing = true;
      return;
    }

    setRegistrationResendState('sending');
    resendErrorMessage = undefined;

    let response: Response;

    try {
      // Scoped to exactly this call (T074/T075 precedent) — a rejected fetch never
      // reaches `.ok`; without this catch it is an unhandled promise rejection, and per
      // tasks.md T066 / Constitution II a failed resend must never be misreported as
      // 'sent'.
      response = await register({
        email: current.email,
        password: current.password,
        nick: current.nick,
        locale: currentLanguage(),
        ...(policy.protectedOperations.signUp ? { masterKey } : {})
      });
    } catch (err) {
      resendErrorMessage = resolveErrorMessage(
        mapAuthTransportError('register', err)
      );
      setRegistrationResendState('failed');
      return;
    }

    if (!response.ok) {
      resendErrorMessage = resolveErrorMessage(
        mapAuthError('register', response.status)
      );
      setRegistrationResendState('failed');
      return;
    }

    masterKey = '';
    setRegistrationResendState('sent');
  }
</script>

{#snippet protectedResend()}
  <form
    onsubmit={(event) => {
      event.preventDefault();
      void handleResend();
    }}
  >
    <AuthField
      label={m.protected_operation_master_key()}
      type="password"
      autocomplete="off"
      aria-required="true"
      disabled={flow?.resendState === 'sending'}
      error={masterKeyMissing
        ? m.protected_operation_master_key_required()
        : undefined}
      bind:value={masterKey}
      oninput={() => {
        masterKeyMissing = false;
      }}
    />
    <GhostButton
      label={m.auth_verify_resend_label()}
      type="submit"
      disabled={flow?.resendState === 'sending'}
    />
  </form>
{/snippet}

<BackLink href="/register" label={m.auth_verify_back_to_register()} />
<StepProgress currentStep={2} />

{#if flow && config?.backendEmailEnabled}
  <CheckEmailPanel
    heading={m.auth_verify_heading()}
    body={m.auth_verify_body_addressed({ email: flow.email })}
    expiryNote={m.auth_verify_expiry_note()}
    resendLabel={m.auth_verify_resend_label()}
    resendState={flow.resendState}
    resentMessage={m.auth_verify_resent_message()}
    {resendErrorMessage}
    onResend={handleResend}
    resendControl={config.protectedOperations.signUp
      ? protectedResend
      : undefined}
  />
{:else}
  <CheckEmailPanel
    heading={m.auth_verify_heading()}
    body={m.auth_verify_body_degraded()}
    degraded
    startAgainHref="/register"
    startAgainLabel={m.auth_verify_start_again()}
  />
{/if}

<SupportLine />
