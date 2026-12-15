<script lang="ts">
  import { goto } from '$app/navigation';
  import { resolve } from '$app/paths';
  import type { Pathname } from '$app/types';
  import { onMount } from 'svelte';
  import FormHeading from '$lib/components/auth/FormHeading.svelte';
  import InlineLink from '$lib/components/auth/InlineLink.svelte';
  import SignInForm from '$lib/components/auth/SignInForm.svelte';
  import SupportLine from '$lib/components/auth/SupportLine.svelte';
  import { m } from '$lib/paraglide/messages';
  import { runtimeConfiguration } from '$lib/runtime-config';

  let {
    data
  }: { data: { reason: 'expired' | null; returnTo: string | null } } = $props();

  onMount(() => runtimeConfiguration.load());

  function continueToTwill(): Promise<void> {
    // The loader has already validated returnTo.
    return goto(
      data.returnTo ? resolve(data.returnTo as Pathname) : resolve('/')
    );
  }
</script>

<FormHeading
  heading={m.auth_signin_heading()}
  subtitle={m.auth_signin_subtitle()}
/>

<SignInForm
  expired={data.reason === 'expired'}
  showRecovery={runtimeConfiguration.value?.backendEmailEnabled === true}
  onSignedIn={continueToTwill}
/>

{#if runtimeConfiguration.value?.protectedOperations.signUp === false}
  <p class="no-account">
    {m.auth_signin_no_account()}
    <InlineLink href="/register" label={m.auth_signin_create_one()} />
  </p>
{/if}

<SupportLine />

<style>
  .no-account {
    margin: 1.5rem 0 0;
    text-align: center;
    font-size: 0.8125rem;
    color: var(--color-text-faint);
  }
</style>
