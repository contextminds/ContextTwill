<script lang="ts">
  import { onMount } from 'svelte';
  import { goto } from '$app/navigation';
  import { resolve } from '$app/paths';
  import { page } from '$app/state';
  import { establishSession, resolveErrorMessage } from '$lib/auth';
  import { activateAccount } from '$lib/auth/api/endpoints';
  import { mapAuthError, mapAuthTransportError } from '$lib/auth/api/errors';
  import FormHeading from '$lib/components/auth/FormHeading.svelte';
  import FormBanner from '$lib/components/auth/FormBanner.svelte';
  import InlineLink from '$lib/components/auth/InlineLink.svelte';
  import SupportLine from '$lib/components/auth/SupportLine.svelte';
  import { EnvelopeSimple } from '$lib/components/icons';
  import { m } from '$lib/paraglide/messages';

  type ActivationState = 'consuming' | 'rejected' | 'unusable' | 'unreachable';

  let activationState = $state<ActivationState>('consuming');
  let errorMessage = $state('');

  const code = page.url.searchParams.get('code');

  /**
   * Consumes the activation code; also re-invoked by the "Try again" action below.
   * `rejected` (400/404) means the backend evaluated the code and turned it down.
   * `unreachable` — a caught rejection from a transport failure (offline, or the
   * AUTH_REQUEST_TIMEOUT_MS bound firing as a `TimeoutError`) — means the code was never
   * evaluated at all, so it renders as a distinct state rather than reusing `rejected`'s
   * "this link didn't work" copy: a timeout says nothing about the link's validity, and
   * claiming otherwise would itself be a Constitution II violation. Without this catch,
   * a rejected fetch left `activationState` stuck on `'consuming'` forever — an
   * indefinite spinner (tasks.md T075).
   */
  async function attemptActivation(activationCode: string): Promise<void> {
    activationState = 'consuming';

    let response: Response;

    try {
      response = await activateAccount(activationCode);
    } catch (err) {
      errorMessage = resolveErrorMessage(
        mapAuthTransportError('activate-account', err)
      );
      activationState = 'unreachable';
      return;
    }

    if (!response.ok) {
      errorMessage = resolveErrorMessage(
        mapAuthError('activate-account', response.status)
      );
      activationState = 'rejected';
      return;
    }

    let body: { token: string };

    try {
      // Guards the success-body read against a mid-stream drop: the connection can drop
      // mid-body, or the `AbortSignal.timeout` bound can fire between headers and body —
      // `.ok` only promises a response was received, not that its body is intact. A parse
      // failure here says nothing about the activation link's validity, so it must land on
      // `unreachable` — never `rejected` — and must never leave `activationState` stuck on
      // `'consuming'` (Constitution II, tasks.md T078).
      body = (await response.json()) as { token: string };
    } catch (err) {
      errorMessage = resolveErrorMessage(
        mapAuthTransportError('activate-account', err)
      );
      activationState = 'unreachable';
      return;
    }

    establishSession(body.token);
    await goto(resolve('/'), { replaceState: true });
  }

  /** Re-runs activation with the same code — the "way forward" after `unreachable`. */
  function retry(): void {
    if (code) {
      void attemptActivation(code);
    }
  }

  onMount(() => {
    if (!code) {
      activationState = 'unusable';
      return;
    }

    void attemptActivation(code);
  });
</script>

{#if activationState === 'consuming'}
  <div class="icon-tile" aria-hidden="true">
    <EnvelopeSimple size={24} />
  </div>
  <p class="consuming-text">{m.auth_activate_consuming()}</p>
{:else if activationState === 'unusable'}
  <FormHeading heading={m.auth_activate_unusable_heading()} />
  <FormBanner variant="error" message={m.auth_activate_unusable_body()} />
  <p class="guidance">
    <InlineLink href="/register" label={m.auth_activate_request_new_link()} />
  </p>
{:else if activationState === 'unreachable'}
  <FormHeading heading={m.auth_activate_unreachable_heading()} />
  <FormBanner variant="error" message={errorMessage} />
  <p class="guidance">
    <InlineLink onclick={retry} label={m.auth_activate_retry()} />
  </p>
{:else}
  <FormHeading heading={m.auth_activate_rejected_heading()} />
  <FormBanner variant="error" message={errorMessage} />
  <p class="guidance">
    <InlineLink href="/register" label={m.auth_activate_request_new_link()} />
  </p>
{/if}

<p class="back">
  <InlineLink href="/sign-in" label={m.auth_activate_back_to_signin()} />
</p>

<SupportLine />

<style>
  .icon-tile {
    display: inline-grid;
    place-items: center;
    width: 3.25rem;
    height: 3.25rem;
    margin-block-end: 1.25rem;
    border-radius: var(--radius-tile);
    background: var(--color-accent-soft);
    border: 1px solid var(--color-accent-line);
    color: var(--color-accent);
  }

  .consuming-text {
    font-size: 0.84375rem;
    color: var(--color-text-faint);
  }

  .guidance,
  .back {
    margin: 0.75rem 0 0;
    font-size: 0.8125rem;
  }
</style>
