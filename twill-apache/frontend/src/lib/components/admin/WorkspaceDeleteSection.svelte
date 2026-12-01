<script lang="ts">
  import { tick } from 'svelte';
  import { WORKSPACE_DELETE_CONFIRMATION, workspaceDeletion } from '$lib/admin';
  import ActionButton from '$lib/components/common/ActionButton.svelte';
  import ConfirmStrip from '$lib/components/common/ConfirmStrip.svelte';
  import { Trash } from '$lib/components/icons';
  import { m } from '$lib/paraglide/messages';
  import InlineFeedback from './InlineFeedback.svelte';

  let {
    workspaceId,
    workspaceName,
    settingsPending
  }: {
    workspaceId: string;
    workspaceName: string;
    settingsPending: boolean;
  } = $props();

  const headingId = $props.id();
  let confirmOpen = $state(false);
  let confirmation = $state('');
  let trigger: HTMLButtonElement | undefined = $state();
  const outcome = $derived(workspaceDeletion.outcome(workspaceId));
  const pending = $derived(workspaceDeletion.pendingId === workspaceId);
  const disabled = $derived(settingsPending || pending);
  const canConfirm = $derived(
    !disabled && confirmation === WORKSPACE_DELETE_CONFIRMATION
  );
  const messages = {
    deleted: m.wsadmin_delete_navigation_failed,
    rejected: m.wsadmin_delete_rejected,
    present: m.wsadmin_delete_still_present,
    inaccessible: m.wsadmin_delete_inaccessible,
    unknown: m.wsadmin_delete_uncertain
  };

  function openConfirmation(): void {
    confirmation = '';
    confirmOpen = true;
  }

  async function closeConfirmation(): Promise<void> {
    confirmOpen = false;
    await tick();
    trigger?.focus();
  }

  function confirmDeletion(): void {
    if (!canConfirm) return;
    confirmOpen = false;
    void workspaceDeletion.run(workspaceId, confirmation);
  }
</script>

<section class="delete-section" aria-labelledby={headingId}>
  <h2 id={headingId}>{m.wsadmin_delete_workspace()}</h2>
  {#if confirmOpen}
    <div role="dialog" aria-labelledby={headingId}>
      <ConfirmStrip
        tone="danger"
        title={m.wsadmin_delete_confirm_title({ name: workspaceName })}
        message={m.wsadmin_delete_warning({ name: workspaceName })}
        confirmLabel={m.wsadmin_delete_workspace()}
        confirmDisabled={!canConfirm}
        onConfirm={confirmDeletion}
        onCancel={closeConfirmation}
      >
        <label class="confirmation-input">
          <span
            >{m.wsadmin_delete_input({
              token: WORKSPACE_DELETE_CONFIRMATION
            })}</span
          >
          <input
            type="text"
            bind:value={confirmation}
            autocomplete="off"
            spellcheck={false}
            data-confirm-initial-focus
            onkeydown={(event) => {
              if (event.key === 'Enter' && !event.isComposing) {
                event.preventDefault();
                confirmDeletion();
              }
            }}
          />
        </label>
      </ConfirmStrip>
    </div>
  {:else}
    <ActionButton
      tone="danger"
      appearance="outline"
      class="delete-trigger"
      bind:element={trigger}
      disabled={disabled || (outcome !== undefined && outcome !== 'rejected')}
      aria-haspopup="dialog"
      onclick={openConfirmation}
    >
      <Trash size="0.8125rem" aria-hidden="true" />
      {m.wsadmin_delete_workspace()}
    </ActionButton>
  {/if}
  {#if outcome && !pending}
    <div class="deletion-feedback">
      <InlineFeedback kind="error" message={messages[outcome]()} />
      {#if outcome !== 'rejected'}
        <ActionButton
          {disabled}
          onclick={() => workspaceDeletion.check(workspaceId)}
        >
          {outcome === 'deleted' ? m.wsadmin_retry() : m.wsadmin_delete_check()}
        </ActionButton>
      {/if}
    </div>
  {/if}
</section>

<style>
  h2 {
    margin: 0 0 0.75rem;
    color: var(--color-text);
    font-size: 0.8125rem;
    font-weight: 600;
  }

  .delete-section :global(.delete-trigger:not(:disabled):hover) {
    filter: brightness(1.08);
  }

  .confirmation-input {
    display: grid;
    gap: 0.3125rem;
    width: fit-content;
    max-width: 100%;
    color: var(--color-text);
    font-size: 0.8125rem;
  }

  .confirmation-input input {
    min-width: 0;
    padding: 0.5625rem 0.75rem;
    border: 1px solid var(--color-border);
    border-radius: var(--radius-control);
    background: var(--color-surface);
    color: var(--color-text);
    font: inherit;
  }

  .confirmation-input input:focus-visible {
    outline: none;
    border-color: var(--color-danger);
    box-shadow: var(--focus-ring-danger);
  }

  .deletion-feedback {
    display: flex;
    flex-wrap: wrap;
    align-items: center;
    gap: 0.5rem;
    margin-block-start: 0.5rem;
  }
</style>
