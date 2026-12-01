<script lang="ts">
  import { resetPassword } from '$lib/auth/api/endpoints';
  import {
    mapAuthError,
    mapAuthTransportError,
    resolveErrorMessage
  } from '$lib/auth/api/errors';
  import {
    recoveryFlow,
    setRecoveryResendState
  } from '$lib/auth/flow-state.svelte';
  import BackLink from '$lib/components/auth/BackLink.svelte';
  import CheckEmailPanel from '$lib/components/auth/CheckEmailPanel.svelte';
  import SupportLine from '$lib/components/auth/SupportLine.svelte';
  import { m } from '$lib/paraglide/messages';

  const flow = $derived(recoveryFlow.current);

  let resendErrorMessage = $state<string | undefined>(undefined);

  async function handleResend(): Promise<void> {
    const current = recoveryFlow.current;

    if (!current) {
      return;
    }

    setRecoveryResendState('sending');
    resendErrorMessage = undefined;

    let response: Response;

    try {
      // Scoped to exactly this call (T074/T075 precedent) — a rejected fetch never
      // reaches `.ok`; without this catch it is an unhandled promise rejection, and per
      // tasks.md T066 / Constitution II a failed resend must never be misreported as
      // 'sent'.
      response = await resetPassword({ email: current.email });
    } catch (err) {
      resendErrorMessage = resolveErrorMessage(
        mapAuthTransportError('reset-password', err)
      );
      setRecoveryResendState('failed');
      return;
    }

    if (!response.ok) {
      resendErrorMessage = resolveErrorMessage(
        mapAuthError('reset-password', response.status)
      );
      setRecoveryResendState('failed');
      return;
    }

    setRecoveryResendState('sent');
  }
</script>

<BackLink href="/forgot-password" label={m.auth_reset_back_to_forgot()} />

{#if flow}
  <CheckEmailPanel
    heading={m.auth_reset_heading()}
    body={m.auth_reset_body_addressed({ email: flow.email })}
    expiryNote={m.auth_reset_expiry_note()}
    resendLabel={m.auth_reset_resend_label()}
    resendState={flow.resendState}
    resentMessage={m.auth_reset_resent_message()}
    {resendErrorMessage}
    onResend={handleResend}
  />
{:else}
  <CheckEmailPanel
    heading={m.auth_reset_heading()}
    body={m.auth_reset_body_degraded()}
    degraded
    startAgainHref="/forgot-password"
    startAgainLabel={m.auth_reset_start_again()}
  />
{/if}

<SupportLine />
