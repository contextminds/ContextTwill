<script lang="ts">
  import { resolve } from '$app/paths';
  import { tick } from 'svelte';
  import { SvelteURL } from 'svelte/reactivity';
  import AuthField from '$lib/components/auth/AuthField.svelte';
  import FormBanner from '$lib/components/auth/FormBanner.svelte';
  import ActionButton from '$lib/components/common/ActionButton.svelte';
  import Popup from '$lib/components/common/Popup.svelte';
  import { Clock } from '$lib/components/icons';
  import { m } from '$lib/paraglide/messages';
  import { runtimeConfiguration } from '$lib/runtime-config';

  let { email, code }: { email: string; code: string } = $props();
  let anchor = $state<HTMLButtonElement>();
  let content = $state<HTMLDivElement>();
  let open = $state(false);
  let copying = $state(false);
  let copyStatus = $state<'idle' | 'copied' | 'failed'>('idle');

  const invitationUrl = $derived.by(() => {
    if (!open) return '';
    const query = new URLSearchParams({ email, code });
    return new SvelteURL(
      `${resolve('/sign-in-with-invitation-code')}?${query}`,
      window.location.origin
    ).href;
  });

  async function handleOpen(): Promise<void> {
    copyStatus = 'idle';
    runtimeConfiguration.load();
    await tick();
    requestAnimationFrame(() => {
      if (open) content?.querySelector('input')?.focus();
    });
  }

  async function copyInvitation(): Promise<void> {
    if (copying) return;
    copying = true;
    try {
      await navigator.clipboard.writeText(invitationUrl);
      copyStatus = 'copied';
    } catch {
      copyStatus = 'failed';
    } finally {
      copying = false;
    }
  }
</script>

<ActionButton
  bind:element={anchor}
  aria-label={m.wsadmin_invitation_pending()}
  aria-expanded={open}
  aria-haspopup="dialog"
  title={m.wsadmin_invitation_pending()}
  data-testid="member-invitation-trigger"
>
  <Clock size={14} aria-hidden="true" />
</ActionButton>

<Popup
  {anchor}
  bind:open
  width="23rem"
  role="dialog"
  ariaLabel={m.wsadmin_invitation_pending()}
  testId="member-invitation-popup"
  onOpen={() => void handleOpen()}
>
  <div class="invitation" bind:this={content}>
    <p>{m.wsadmin_invitation_explanation()}</p>
    {#if runtimeConfiguration.value?.backendEmailEnabled === false}
      <FormBanner
        variant="warning"
        message={m.wsadmin_invitation_manual_warning()}
      />
    {/if}
    <div class="link-row">
      <div class="link-field">
        <AuthField
          label={m.wsadmin_invitation_link_label()}
          value={invitationUrl}
          readonly
        />
      </div>
      <ActionButton onclick={copyInvitation} disabled={copying}>
        {m.wsadmin_invitation_copy()}
      </ActionButton>
    </div>
    <div class="copy-feedback" role="status">
      {#if copyStatus === 'copied'}
        {m.wsadmin_invitation_copied()}
      {:else if copyStatus === 'failed'}
        {m.wsadmin_invitation_copy_failed()}
      {/if}
    </div>
  </div>
</Popup>

<style>
  .invitation {
    padding: 0.875rem;
    color: var(--color-text);
    font-size: 0.8125rem;
  }

  .invitation p {
    margin: 0 0 0.75rem;
  }

  .link-row {
    display: flex;
    align-items: flex-end;
    gap: 0.5rem;
  }

  .link-field {
    flex: 1;
    min-width: 0;
  }

  .link-field :global(.field) {
    margin-block-end: 0;
  }

  .link-row :global(.action-button) {
    min-height: 2.375rem;
  }

  .copy-feedback:not(:empty) {
    margin-block-start: 0.5rem;
  }
</style>
