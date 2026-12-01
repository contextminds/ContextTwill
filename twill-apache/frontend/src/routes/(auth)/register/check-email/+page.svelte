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
  import BackLink from '$lib/components/auth/BackLink.svelte';
  import CheckEmailPanel from '$lib/components/auth/CheckEmailPanel.svelte';
  import StepProgress from '$lib/components/auth/StepProgress.svelte';
  import SupportLine from '$lib/components/auth/SupportLine.svelte';
  import { currentLanguage } from '$lib/platform/i18n/index.svelte';
  import { m } from '$lib/paraglide/messages';

  const flow = $derived(registrationFlow.current);

  let resendErrorMessage = $state<string | undefined>(undefined);

  async function handleResend(): Promise<void> {
    const current = registrationFlow.current;

    if (!current) {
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
        locale: currentLanguage()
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

    setRegistrationResendState('sent');
  }
</script>

<BackLink href="/register" label={m.auth_verify_back_to_register()} />
<StepProgress currentStep={2} />

{#if flow}
  <CheckEmailPanel
    heading={m.auth_verify_heading()}
    body={m.auth_verify_body_addressed({ email: flow.email })}
    expiryNote={m.auth_verify_expiry_note()}
    resendLabel={m.auth_verify_resend_label()}
    resendState={flow.resendState}
    resentMessage={m.auth_verify_resent_message()}
    {resendErrorMessage}
    onResend={handleResend}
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
