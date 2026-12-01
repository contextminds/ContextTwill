<script lang="ts">
  import { onMount, tick, untrack } from 'svelte';

  import FormBanner from '$lib/components/auth/FormBanner.svelte';
  import FormHeading from '$lib/components/auth/FormHeading.svelte';
  import GhostButton from '$lib/components/auth/GhostButton.svelte';
  import PrimaryButton from '$lib/components/auth/PrimaryButton.svelte';
  import SignInForm from '$lib/components/auth/SignInForm.svelte';
  import { OAuthConsentState } from '$lib/oauth';
  import { m } from '$lib/paraglide/messages';
  import { getLocale } from '$lib/paraglide/runtime';

  let { requestId }: { requestId: string | null } = $props();

  // The route remounts this component when the request ID changes.
  const consent = untrack(() => new OAuthConsentState(requestId));
  let signingIn = $state(false);
  let lifetimeSelect: HTMLSelectElement | undefined = $state();
  const lifetimeId = $props.id();

  const errors = {
    load: m.oauth_load_failed,
    invalid: m.oauth_request_invalid,
    expired: m.oauth_request_expired,
    session: m.oauth_session_check_failed,
    duration: m.oauth_duration_invalid,
    decision: m.oauth_decision_unconfirmed
  };
  const lifetimeLabels: Partial<Record<number, () => string>> = {
    60: m.oauth_lifetime_hour,
    1440: m.oauth_lifetime_day,
    10080: m.oauth_lifetime_week,
    20160: m.oauth_lifetime_two_weeks,
    43200: m.oauth_lifetime_month
  };

  onMount(() => {
    void consent.load();
    return () => consent.dispose();
  });

  function lifetimeLabel(minutes: number): string {
    const label = lifetimeLabels[minutes];
    if (label) return label();

    return new Intl.NumberFormat(getLocale(), {
      style: 'unit',
      unit: 'minute',
      unitDisplay: 'long'
    }).format(minutes);
  }

  async function signedIn(token: string): Promise<void> {
    consent.signedIn(token);
    await tick();
    lifetimeSelect?.focus();
  }

  function approve(event: SubmitEvent): void {
    event.preventDefault();
    void consent.decide({
      decision: 'approve',
      lifetime_minutes: consent.lifetime
    });
  }

  function decline(): void {
    if (!signingIn) void consent.decide({ decision: 'deny' });
  }
</script>

<div class="consent-page">
  <FormHeading heading={m.oauth_heading()} />

  {#if consent.request}
    <div class="application">
      <p class="prompt">
        {m.oauth_access_prompt({ application: consent.request.clientName })}
      </p>
      <p>{m.oauth_access_details()}</p>
    </div>
  {/if}

  {#if consent.error}
    <FormBanner variant="error" message={errors[consent.error]()} />
  {/if}

  {#if consent.phase === 'loading'}
    <p role="status">{m.oauth_loading_request()}</p>
  {:else if consent.phase === 'checking-session'}
    <p role="status">{m.oauth_checking_session()}</p>
  {:else if consent.phase === 'redirecting'}
    <p role="status">{m.oauth_returning_to_client()}</p>
  {:else if consent.phase === 'load-failed'}
    <PrimaryButton
      type="button"
      label={m.oauth_retry()}
      onclick={() => void consent.load()}
    />
  {:else if consent.phase === 'session-unavailable'}
    <PrimaryButton
      type="button"
      label={m.oauth_retry()}
      disabled={consent.pendingDecision !== null}
      onclick={() => void consent.checkSession()}
    />
  {:else if consent.phase === 'sign-in'}
    <p>{m.oauth_signin_instructions()}</p>
    <SignInForm
      onSignedIn={signedIn}
      expired={consent.sessionExpired}
      showRecovery={false}
      disabled={consent.pendingDecision !== null}
      bind:submitting={signingIn}
    />
  {:else if consent.phase === 'consent' && consent.request}
    <form onsubmit={approve}>
      <div class="lifetime">
        <label for={lifetimeId}>{m.oauth_lifetime_label()}</label>
        <select
          id={lifetimeId}
          bind:this={lifetimeSelect}
          bind:value={consent.lifetime}
          disabled={consent.pendingDecision !== null}
          aria-invalid={consent.error === 'duration' ? 'true' : undefined}
        >
          {#each consent.request.lifetimeOptions as minutes (minutes)}
            <option value={minutes}>{lifetimeLabel(minutes)}</option>
          {/each}
        </select>
      </div>

      <PrimaryButton
        label={m.oauth_authorize()}
        loadingLabel={m.oauth_authorizing()}
        loading={consent.pendingDecision === 'approve'}
        disabled={consent.pendingDecision !== null}
      />
    </form>
  {/if}

  {#if consent.phase === 'sign-in' || consent.phase === 'consent' || consent.phase === 'session-unavailable'}
    <GhostButton
      label={consent.pendingDecision === 'deny'
        ? m.oauth_declining()
        : m.oauth_decline()}
      disabled={signingIn || consent.pendingDecision !== null}
      onclick={decline}
    />
  {/if}
</div>

<style>
  .consent-page p {
    color: var(--color-text-muted);
    font-size: 0.875rem;
    line-height: 1.55;
  }

  .application {
    margin-block-end: 1.25rem;
    overflow-wrap: anywhere;
  }

  .application .prompt {
    color: var(--color-text);
    font-weight: 600;
  }

  .lifetime {
    display: grid;
    gap: 0.375rem;
    margin-block-end: 1rem;
  }

  .lifetime label {
    color: var(--color-text-muted);
    font-size: 0.78125rem;
    font-weight: 500;
  }

  .lifetime select {
    width: 100%;
    padding: 0.625rem 0.8125rem;
    border: 1px solid var(--color-border);
    border-radius: var(--radius-control);
    background: var(--color-surface);
    color: var(--color-text);
  }

  .lifetime select:focus-visible {
    border-color: var(--color-accent);
    outline: none;
    box-shadow: var(--focus-ring-accent);
  }
</style>
