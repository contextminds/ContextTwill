<script lang="ts">
  import { goto } from '$app/navigation';
  import { resolve } from '$app/paths';
  import { onMount } from 'svelte';

  import { redirectToSignIn } from '$lib/auth';
  import BackLink from '$lib/components/auth/BackLink.svelte';
  import FormBanner from '$lib/components/auth/FormBanner.svelte';
  import InlineLink from '$lib/components/auth/InlineLink.svelte';
  import PrimaryButton from '$lib/components/auth/PrimaryButton.svelte';
  import LoadingOverlay from '$lib/components/common/LoadingOverlay.svelte';
  import RuntimeConfigStatus from '$lib/components/runtime-config/RuntimeConfigStatus.svelte';
  import { m } from '$lib/paraglide/messages';
  import { runtimeConfiguration } from '$lib/runtime-config';
  import {
    WorkspaceCreation,
    type WorkspaceCreationState
  } from '$lib/workspace-creation';

  const creation = new WorkspaceCreation();
  let templateId = $state<string | null>(null);
  let name = $state('');
  let organization = $state('');
  let masterKey = $state('');
  let masterKeyMissing = $state(false);
  let navigationFailed = $state(false);
  let active = false;

  const config = $derived(runtimeConfiguration.value);
  const workspaceProtected = $derived(
    config?.protectedOperations.workspaceCreation === true
  );
  const masterKeyErrorId = $props.id();
  const canSubmit = $derived(
    config !== null &&
      !creation.locked &&
      templateId !== null &&
      name.trim().length > 0 &&
      organization.trim().length > 0
  );
  const signInRequired = $derived(
    creation.state.status === 'sign-in' ||
      (creation.state.status === 'settings-failed' &&
        creation.state.signInRequired)
  );
  const creatingWorkspace = $derived(
    creation.state.status === 'submitting' ||
      (creation.state.status === 'created' && !navigationFailed)
  );
  const errorMessage = $derived(messageFor(creation.state));

  onMount(() => {
    active = true;
    runtimeConfiguration.load();
    void creation.loadTemplates();
    return () => {
      active = false;
      masterKey = '';
    };
  });

  function messageFor(state: WorkspaceCreationState): string | null {
    switch (state.status) {
      case 'invalid-template':
        return m.workspace_create_invalid_template();
      case 'create-rejected':
        if (state.failure.httpStatus === 403)
          return m.workspace_create_denied();
        return state.failure.detail ?? m.workspace_create_rejected();
      case 'create-uncertain':
        return m.workspace_create_uncertain();
      case 'settings-failed': {
        const summary = state.removed
          ? m.workspace_create_rolled_back()
          : m.workspace_create_rollback_unconfirmed({ id: state.workspaceId });
        return state.failure?.detail
          ? `${summary} ${state.failure.detail}`
          : summary;
      }
      default:
        return null;
    }
  }

  async function openDashboard(workspaceId: string): Promise<void> {
    try {
      navigationFailed = false;
      await goto(resolve('/(app)/w/[workspaceId]', { workspaceId }));
    } catch {
      navigationFailed = true;
    }
  }

  async function handleSubmit(event: SubmitEvent): Promise<void> {
    event.preventDefault();
    if (!canSubmit) return;
    if (workspaceProtected && !masterKey.trim()) {
      masterKeyMissing = true;
      return;
    }
    await creation.submit(templateId, name, organization, {
      masterKey: workspaceProtected ? masterKey : undefined,
      onCreated: () => {
        masterKey = '';
      }
    });
    if (active && creation.state.status === 'created') {
      await openDashboard(creation.state.workspaceId);
    }
  }
</script>

<section class="creation" aria-labelledby="workspace-create-title">
  <BackLink href="/" label={m.workspace_create_back()} />
  <h1 id="workspace-create-title">{m.workspace_create_action()}</h1>
  <RuntimeConfigStatus />

  {#if creation.templates.status === 'loading'}
    <FormBanner
      variant="info"
      message={m.workspace_create_loading_templates()}
    />
  {:else if creation.templates.status === 'empty'}
    <FormBanner variant="info" message={m.workspace_create_no_templates()} />
  {:else if creation.templates.status === 'error'}
    <FormBanner message={m.workspace_create_templates_error()} />
  {:else}
    {#if errorMessage}
      <FormBanner message={errorMessage} />
    {/if}
    {#if signInRequired}
      <FormBanner
        variant="session-expired"
        message={m.auth_signin_session_expired_banner()}
      />
      <InlineLink
        label={m.auth_signin_submit()}
        onclick={() => redirectToSignIn({ reason: 'expired' })}
      />
    {:else if creation.state.status === 'created' && navigationFailed}
      {@const workspaceId = creation.state.workspaceId}
      <FormBanner message={m.workspace_create_navigation_error()} />
      <InlineLink
        label={m.workspace_create_open_dashboard()}
        onclick={() => void openDashboard(workspaceId)}
      />
    {:else}
      <LoadingOverlay
        active={creatingWorkspace}
        label={m.workspace_create_submitting()}
      >
        <form onsubmit={handleSubmit}>
          <fieldset disabled={creation.locked}>
            <label>
              <span>{m.workspace_create_template_label()}</span>
              <select bind:value={templateId} required>
                <option value={null} disabled
                  >{m.workspace_create_template_placeholder()}</option
                >
                {#each creation.templates.ids as id, index (index)}
                  <option value={id}>{id}</option>
                {/each}
              </select>
            </label>

            <label>
              <span>{m.workspace_create_name()}</span>
              <input type="text" bind:value={name} required />
            </label>

            <label>
              <span>{m.workspace_create_organization()}</span>
              <input
                type="text"
                bind:value={organization}
                autocomplete="organization"
                required
              />
            </label>

            {#if workspaceProtected}
              <label>
                <span>{m.protected_operation_master_key()}</span>
                <input
                  type="password"
                  autocomplete="off"
                  aria-required="true"
                  aria-invalid={masterKeyMissing}
                  aria-describedby={masterKeyMissing
                    ? masterKeyErrorId
                    : undefined}
                  bind:value={masterKey}
                  oninput={() => {
                    masterKeyMissing = false;
                  }}
                />
              </label>
              {#if masterKeyMissing}
                <p class="field-error" id={masterKeyErrorId} role="alert">
                  {m.protected_operation_master_key_required()}
                </p>
              {/if}
            {/if}
          </fieldset>
          <PrimaryButton
            label={m.workspace_create_action()}
            disabled={!canSubmit}
            fullWidth={false}
          />
        </form>
      </LoadingOverlay>
    {/if}
  {/if}
</section>

<style>
  .creation {
    width: min(100%, 29rem);
    margin: clamp(2rem, 11vh, 7rem) auto;
    padding: clamp(1.25rem, 4vw, 2rem);
    border: 1px solid var(--color-border);
    border-radius: var(--radius-surface);
    background: var(--color-surface);
  }

  h1 {
    margin: 0 0 1.25rem;
    font-size: 1.5rem;
    line-height: 1.25;
  }

  form,
  fieldset,
  label {
    display: grid;
  }

  .field-error {
    margin: -0.5rem 0 0;
    font-size: 0.75rem;
    color: var(--color-danger);
  }

  form {
    width: 100%;
  }

  form,
  fieldset {
    gap: 1rem;
  }

  fieldset {
    min-width: 0;
    margin: 0;
    padding: 0;
    border: 0;
  }

  label {
    gap: 0.375rem;
    font-size: 0.875rem;
    font-weight: 600;
  }

  input,
  select {
    width: 100%;
    min-height: 2.5rem;
    padding: 0.5rem 0.625rem;
    border: 1px solid var(--color-border);
    border-radius: var(--radius-control);
    background: var(--color-surface);
    color: var(--color-text);
    font: inherit;
    font-weight: 400;
  }

  input:focus-visible,
  select:focus-visible {
    outline: 2px solid var(--color-accent);
    outline-offset: 1px;
  }
</style>
