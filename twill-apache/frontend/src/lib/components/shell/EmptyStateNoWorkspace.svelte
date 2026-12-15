<script lang="ts">
  import { goto } from '$app/navigation';
  import { resolve } from '$app/paths';
  import { onMount } from 'svelte';

  import PrimaryButton from '$lib/components/auth/PrimaryButton.svelte';
  import { m } from '$lib/paraglide/messages';
  import { runtimeConfiguration } from '$lib/runtime-config';
  import { signOut } from '$lib/shell';

  onMount(() => runtimeConfiguration.load());

  // Fire-and-forget: signOut() clears the session and navigates away
  // (Promise<never> on success — nothing to await here; a rejection only
  // happens if the local teardown itself throws, which is out of this
  // component's scope to surface).
  function handleSignOut() {
    void signOut();
  }
</script>

<!--
  No-workspace empty state (FR-003, SC-006; design-notes.md G2).
  The standalone page offers sign-out and shows workspace creation when it is unprotected.
-->
<div class="empty-state">
  <img class="logo logo-light" src="/brand/twill-logo-light.png" alt="Twill" />
  <img
    class="logo logo-dark"
    src="/brand/twill-logo-dark.png"
    alt=""
    aria-hidden="true"
  />

  <h1 class="title">{m.shell_empty_state_title()}</h1>
  <p class="message">{m.shell_empty_state_message()}</p>

  <div class="actions">
    {#if runtimeConfiguration.value?.protectedOperations.workspaceCreation === false}
      <PrimaryButton
        type="button"
        style="margin-block-start: 0;"
        label={m.workspace_create_action()}
        fullWidth={false}
        onclick={() => void goto(resolve('/(app)/workspaces/new'))}
      />
    {/if}
    <button type="button" class="sign-out" onclick={handleSignOut}>
      {m.shell_sign_out()}
    </button>
  </div>
</div>

<style>
  .empty-state {
    display: flex;
    min-height: 100vh;
    flex-direction: column;
    align-items: center;
    justify-content: center;
    gap: 0.75rem;
    padding: 2rem 1.5rem;
    text-align: center;
    background: var(--color-bg);
  }

  .logo {
    height: 1.4375rem;
    width: auto;
    margin-block-end: 1.5rem;
  }

  /* Theme-swapped brand asset (same convention as the auth screens). */
  .logo-dark {
    display: none;
  }

  :global([data-theme='dark']) .empty-state .logo-light {
    display: none;
  }

  :global([data-theme='dark']) .empty-state .logo-dark {
    display: block;
  }

  .title {
    margin: 0;
    max-width: 26rem;
    font-size: 0.9375rem;
    font-weight: 600;
    line-height: 1.3;
    color: var(--color-text);
  }

  .message {
    margin: 0 0 0.5rem;
    max-width: 26rem;
    font-size: 0.875rem;
    line-height: 1.6;
    color: var(--color-text-muted);
  }

  .actions {
    display: flex;
    flex-wrap: wrap;
    justify-content: center;
    gap: 0.625rem;
  }

  .sign-out {
    border: 1px solid var(--color-border);
    border-radius: var(--radius-control);
    background: var(--color-surface);
    color: var(--color-text);
    font-size: 0.8125rem;
    font-weight: 600;
    padding: 0.5rem 1rem;
    cursor: pointer;
    transition: background-color 0.1s ease;
  }

  .sign-out:hover {
    background: var(--color-hover);
  }
</style>
