<script lang="ts">
  import { goto } from '$app/navigation';
  import { resolve } from '$app/paths';
  import { page } from '$app/state';
  import { establishSession, resolveErrorMessage } from '$lib/auth';
  import { changePassword } from '$lib/auth/api/endpoints';
  import { mapAuthError, mapAuthTransportError } from '$lib/auth/api/errors';
  import { validatePassword } from '$lib/auth/validation/password';
  import FormBanner from '$lib/components/auth/FormBanner.svelte';
  import FormHeading from '$lib/components/auth/FormHeading.svelte';
  import InlineLink from '$lib/components/auth/InlineLink.svelte';
  import PasswordField from '$lib/components/auth/PasswordField.svelte';
  import PasswordRules from '$lib/components/auth/PasswordRules.svelte';
  import PrimaryButton from '$lib/components/auth/PrimaryButton.svelte';
  import SupportLine from '$lib/components/auth/SupportLine.svelte';
  import { m } from '$lib/paraglide/messages';

  let rejected = $state(false);
  let password = $state('');
  let repeat = $state('');
  let submitting = $state(false);
  let errorMessage = $state<string | null>(null);

  const code = $derived(page.url.searchParams.get('code'));
  const passwordValidation = $derived(validatePassword(password));
  const repeatMismatch = $derived(repeat.length > 0 && repeat !== password);
  const canSubmit = $derived(
    Boolean(code) &&
      passwordValidation.valid &&
      repeat.length > 0 &&
      repeat === password &&
      !submitting
  );

  async function handleSubmit(event: SubmitEvent): Promise<void> {
    event.preventDefault();

    if (!canSubmit || !code) {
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
        // tasks.md T075). Scoped to exactly this call so a later `goto`/
        // `establishSession` failure is never misreported as a transport error.
        response = await changePassword({ code, password });
      } catch (err) {
        // Deliberately does *not* set `rejected` — a caught transport failure means the
        // code was never evaluated, unlike a genuine 400/404, so it must not route
        // through `rejected`'s "this link didn't work" copy (Constitution II: a timeout
        // says nothing about the link's validity). The password and code are still
        // good and the failure is retriable, so the form stays mounted — with an
        // honest heading + banner in its place below — instead of a dead end; the
        // user can simply submit again.
        errorMessage = resolveErrorMessage(
          mapAuthTransportError('change-password', err)
        );
        return;
      }

      if (!response.ok) {
        errorMessage = resolveErrorMessage(
          mapAuthError('change-password', response.status)
        );
        rejected = true;
        return;
      }

      let body: { token: string };

      try {
        // Guards the success-body read against a mid-stream drop: the connection can drop
        // mid-body, or the `AbortSignal.timeout` bound can fire between headers and body —
        // `.ok` only promises a response was received, not that its body is intact.
        // Deliberately does *not* set `rejected` — the code/password were never evaluated,
        // unlike a genuine 400/404 — so the form stays mounted and usable (Constitution II,
        // tasks.md T078).
        body = (await response.json()) as { token: string };
      } catch (err) {
        errorMessage = resolveErrorMessage(
          mapAuthTransportError('change-password', err)
        );
        return;
      }

      establishSession(body.token);
      await goto(resolve('/'), { replaceState: true });
    } finally {
      submitting = false;
    }
  }
</script>

{#if !code}
  <FormHeading heading={m.auth_reset_unusable_heading()} />
  <FormBanner variant="error" message={m.auth_reset_unusable_body()} />
  <p class="guidance">
    <InlineLink
      href="/forgot-password"
      label={m.auth_reset_request_new_link()}
    />
  </p>
{:else if rejected}
  <FormHeading heading={m.auth_reset_rejected_heading()} />
  <FormBanner variant="error" message={errorMessage ?? ''} />
  <p class="guidance">
    <InlineLink
      href="/forgot-password"
      label={m.auth_reset_request_new_link()}
    />
  </p>
{:else}
  {#if errorMessage}
    <!-- Transport failure (offline or AUTH_REQUEST_TIMEOUT_MS timeout): distinct from
         the `rejected` branch above — the code/password were never evaluated, so this
         heading describes the failed attempt, not the link, and the form below stays
         mounted (password/repeat preserved) so the user can just submit again. -->
    <FormHeading heading={m.auth_reset_unreachable_heading()} />
    <FormBanner variant="error" message={errorMessage} />
  {:else}
    <FormHeading
      heading={m.auth_reset_password_heading()}
      subtitle={m.auth_reset_password_subtitle()}
    />
  {/if}

  <form onsubmit={handleSubmit}>
    <PasswordField
      label={m.auth_reset_new_password_label()}
      autocomplete="new-password"
      bind:value={password}
    />
    <PasswordRules {password} />
    <PasswordField
      label={m.auth_reset_repeat_label()}
      autocomplete="new-password"
      error={repeatMismatch ? m.auth_reset_repeat_mismatch() : undefined}
      bind:value={repeat}
    />

    <PrimaryButton
      label={m.auth_reset_submit()}
      loadingLabel={m.auth_reset_submit_loading()}
      loading={submitting}
      disabled={!canSubmit}
    />
  </form>
{/if}

<SupportLine />

<style>
  .guidance {
    margin: 0.75rem 0 0;
    font-size: 0.8125rem;
  }
</style>
