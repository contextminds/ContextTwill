<script lang="ts">
  import { goto } from '$app/navigation';
  import { resolve } from '$app/paths';
  import { onMount } from 'svelte';
  import {
    clearSession,
    establishSession,
    getCurrentUser,
    loginWithInvitationCode,
    readStoredToken,
    resolveErrorMessage,
    validateInvitationCode,
    type AccessToken,
    type AuthErrorProjection,
    type User
  } from '$lib/auth';
  import { mapAuthTransportError } from '$lib/auth/api/errors';
  import { isPasswordPairValid } from '$lib/auth/validation/password';
  import PasswordPair from '$lib/components/common/PasswordPair.svelte';
  import { m } from '$lib/paraglide/messages';
  import { SERVED_FROM_HEADER } from '$lib/platform/sw/api-cache';
  import AuthField from './AuthField.svelte';
  import FormBanner from './FormBanner.svelte';
  import FormHeading from './FormHeading.svelte';
  import InlineLink from './InlineLink.svelte';
  import PrimaryButton from './PrimaryButton.svelte';
  import SupportLine from './SupportLine.svelte';

  type Stage =
    | 'checking'
    | 'incomplete'
    | 'invalid'
    | 'unavailable'
    | 'used'
    | 'other-account'
    | 'ready';

  let { email, code }: { email: string; code: string } = $props();
  let stage = $state<Stage>('checking');
  let password = $state('');
  let confirmation = $state('');
  let submitting = $state(false);
  let requestError = $state<AuthErrorProjection | null>(null);
  let passwordRejected = $state(false);
  let mounted = false;

  const canSubmit = $derived(
    stage === 'ready' &&
      !submitting &&
      isPasswordPairValid(password, confirmation)
  );

  async function checkInvitation(): Promise<void> {
    if (!email || !code) {
      stage = 'incomplete';
      return;
    }

    stage = 'checking';
    requestError = null;
    try {
      const token = readStoredToken(window.localStorage);
      if (token) {
        const response = await getCurrentUser(token, { fresh: true });
        if (!mounted) return;
        if (readStoredToken(window.localStorage) !== token) {
          stage = 'unavailable';
          return;
        }
        if (response.status === 401) {
          clearSession();
        } else {
          if (
            !response.ok ||
            response.headers.get(SERVED_FROM_HEADER) === 'cache'
          ) {
            stage = 'unavailable';
            return;
          }
          const user = (await response.json()) as Partial<User>;
          if (!mounted) return;
          const accountEmail = user?.email;
          if (typeof accountEmail !== 'string' || !accountEmail) {
            stage = 'unavailable';
            return;
          }
          stage =
            accountEmail.toLowerCase() === email.toLowerCase()
              ? 'used'
              : 'other-account';
          return;
        }
      }

      const response = await validateInvitationCode({ email, code });
      if (!mounted) return;
      if (response.status === 400 || response.status === 404) {
        stage = 'invalid';
      } else {
        stage =
          response.ok && response.headers.get(SERVED_FROM_HEADER) !== 'cache'
            ? 'ready'
            : 'unavailable';
      }
    } catch (error) {
      if (!mounted) return;
      requestError = mapAuthTransportError('login-with-invitation-code', error);
      stage = 'unavailable';
    }
  }

  async function submit(event: SubmitEvent): Promise<void> {
    event.preventDefault();
    if (!canSubmit) return;

    submitting = true;
    requestError = null;
    passwordRejected = false;
    try {
      if (readStoredToken(window.localStorage)) {
        await checkInvitation();
        return;
      }

      const response = await loginWithInvitationCode({
        email,
        code,
        newPassword: password
      });
      if (!mounted) return;
      if (response.status === 404) {
        stage = 'invalid';
        return;
      }
      if (response.status === 400) {
        passwordRejected = true;
        return;
      }
      if (!response.ok) {
        requestError = mapAuthTransportError(
          'login-with-invitation-code',
          null
        );
        return;
      }

      const body = (await response.json()) as Partial<AccessToken>;
      if (!mounted) return;
      if (typeof body?.token !== 'string' || !body.token.trim()) {
        requestError = mapAuthTransportError(
          'login-with-invitation-code',
          null
        );
        return;
      }
      if (readStoredToken(window.localStorage)) {
        await checkInvitation();
        return;
      }
      establishSession(body.token);
    } catch (error) {
      if (mounted)
        requestError = mapAuthTransportError(
          'login-with-invitation-code',
          error
        );
      return;
    } finally {
      submitting = false;
    }

    await goto(resolve('/'), { replaceState: true });
  }

  onMount(() => {
    mounted = true;
    void checkInvitation();
    return () => {
      mounted = false;
    };
  });
</script>

<FormHeading heading={m.auth_invitation_heading()} />

{#if stage === 'checking'}
  <p role="status">{m.auth_invitation_checking()}</p>
{:else if stage === 'incomplete'}
  <FormBanner message={m.auth_invitation_incomplete()} />
{:else if stage === 'invalid'}
  <FormBanner message={m.auth_invitation_invalid()} />
{:else if stage === 'unavailable'}
  <FormBanner
    message={requestError
      ? resolveErrorMessage(requestError)
      : m.auth_error_network()}
  />
  <InlineLink onclick={checkInvitation} label={m.auth_activate_retry()} />
{:else if stage === 'used'}
  <FormBanner variant="info" message={m.auth_invitation_used()} />
{:else if stage === 'other-account'}
  <FormBanner variant="info" message={m.auth_invitation_other_account()} />
{:else}
  {#if passwordRejected}
    <FormBanner message={m.auth_invitation_password_rejected()} />
  {:else if requestError}
    <FormBanner message={resolveErrorMessage(requestError)} />
  {/if}
  <form onsubmit={submit}>
    <AuthField
      label={m.auth_register_email_label()}
      type="email"
      value={email}
      readonly
    />
    <PasswordPair
      passwordLabel={m.auth_reset_new_password_label()}
      confirmationLabel={m.auth_reset_repeat_label()}
      mismatchMessage={m.auth_reset_repeat_mismatch()}
      bind:password
      bind:confirmation
    />
    <PrimaryButton
      label={m.auth_invitation_submit()}
      loadingLabel={m.auth_invitation_submitting()}
      loading={submitting}
      disabled={!canSubmit}
    />
  </form>
{/if}

<p class="back">
  {#if stage === 'used' || stage === 'other-account'}
    <InlineLink href="/" label={m.auth_invitation_continue()} />
  {:else}
    <InlineLink href="/sign-in" label={m.auth_activate_back_to_signin()} />
  {/if}
</p>
<SupportLine />

<style>
  .back {
    margin: 0.75rem 0 0;
    font-size: 0.8125rem;
  }
</style>
