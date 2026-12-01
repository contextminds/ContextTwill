<script lang="ts">
  import { flushSync } from 'svelte';
  import ActionButton from '$lib/components/common/ActionButton.svelte';
  import CumulativeToggleGroup from '$lib/components/common/CumulativeToggleGroup.svelte';
  import { m } from '$lib/paraglide/messages';
  import type {
    FolderTeamAssignment,
    LibraryFolder,
    LibraryTeam,
    PermissionLevel
  } from '$lib/library/types';

  let {
    folder,
    assignments,
    teams,
    onAssign,
    onClose,
    pending = false,
    error = null
  }: {
    folder: LibraryFolder;
    assignments: FolderTeamAssignment[];
    teams: LibraryTeam[];
    onAssign: (teamId: string, levels: PermissionLevel[]) => void;
    onClose: () => void;
    pending?: boolean;
    error?: string | null;
  } = $props();

  const permissionOptions = [
    {
      value: 'canRead',
      label: m.library_access_level_read(),
      testId: 'access-level-read'
    },
    {
      value: 'canAdd',
      label: m.library_access_level_add(),
      testId: 'access-level-add'
    },
    {
      value: 'canRemove',
      label: m.library_access_level_delete(),
      testId: 'access-level-delete'
    }
  ];

  let selectedTeamId = $state('');
  let selectedPermissions = $state<PermissionLevel[]>([]);
  let assignmentSignature = $state('');
  let effectiveTeamId = $derived(
    teams.some((team) => team.id === selectedTeamId)
      ? selectedTeamId
      : (teams[0]?.id ?? '')
  );

  function permissionsForTeam(teamId: string): PermissionLevel[] {
    const permissions = assignments.find(
      ({ team }) => team.id === teamId
    )?.permissions;
    if (!permissions) return [];

    return permissionOptions
      .map(({ value }) => value as PermissionLevel)
      .filter((level) => permissions[level]);
  }

  $effect(() => {
    const teamId = effectiveTeamId;
    const permissions = permissionsForTeam(teamId);
    const nextSignature = `${teamId}:${permissions.join(',')}`;
    if (nextSignature === assignmentSignature) return;

    assignmentSignature = nextSignature;
    selectedPermissions = permissions;
  });

  function selectTeam(teamId: string): void {
    const permissions = permissionsForTeam(teamId);
    selectedTeamId = teamId;
    assignmentSignature = `${teamId}:${permissions.join(',')}`;
    selectedPermissions = permissions;
    flushSync();
  }

  function updatePermissions(levels: string[]): void {
    selectedPermissions = levels as PermissionLevel[];
    flushSync();
  }

  function save(): void {
    if (!effectiveTeamId) return;
    onAssign(effectiveTeamId, selectedPermissions);
  }
</script>

<div class="folder-access-panel" data-testid="folder-access-panel">
  <h2 class="title">
    {m.library_permissions_panel_title({ folderName: folder.name })}
  </h2>

  <div class="controls">
    <label class="field team-field">
      <span class="field-label">{m.library_access_team_label()}</span>
      <select
        class="team-select"
        data-testid="access-team-select"
        value={effectiveTeamId}
        disabled={pending}
        onchange={(event) => selectTeam(event.currentTarget.value)}
      >
        {#each teams as team (team.id)}
          <option value={team.id}>{team.name}</option>
        {/each}
      </select>
    </label>

    <div class="field permission-field">
      <span class="field-label">{m.library_access_level_label()}</span>
      <CumulativeToggleGroup
        options={permissionOptions}
        value={selectedPermissions}
        onChange={updatePermissions}
        ariaLabel={m.library_access_level_label()}
        disabled={pending}
      />
    </div>

    <div class="actions">
      <ActionButton
        tone="friendly"
        appearance="solid"
        data-testid="access-assign"
        disabled={pending || !effectiveTeamId}
        onclick={save}
      >
        {m.library_detail_save()}
      </ActionButton>
      <ActionButton
        tone="neutral"
        data-testid="access-cancel"
        disabled={pending}
        onclick={onClose}
      >
        {m.library_action_cancel()}
      </ActionButton>
    </div>
  </div>

  <p class="helper" data-testid="access-level-helper">
    {m.library_access_level_helper()}
  </p>

  {#if error}
    <p class="error-line" data-testid="access-error" role="alert">{error}</p>
  {/if}
</div>

<style>
  .folder-access-panel {
    margin: 0 var(--library-list-inline-space, 1.125rem) 0.75rem;
    padding: 0.75rem 0.875rem;
    border: 1px solid var(--color-border);
    border-radius: 0.5rem;
    background: var(--color-surface-alt);
  }

  .title {
    margin: 0 0 0.625rem;
    color: var(--color-text);
    font-size: 0.75rem;
    font-weight: 600;
  }

  .controls {
    display: flex;
    flex-wrap: wrap;
    align-items: stretch;
    gap: 0.625rem;
  }

  .field {
    display: flex;
    flex-direction: column;
    gap: 0.25rem;
  }

  .team-field {
    flex: 1;
    min-width: 7.5rem;
  }

  .permission-field {
    flex: 1;
    min-width: 10rem;
  }

  .field-label {
    color: var(--color-text-faint);
    font-size: 0.6875rem;
  }

  .team-select {
    width: 100%;
    padding: 0.3125rem 0.5rem;
    border: 1px solid var(--color-border);
    border-radius: 0.3125rem;
    background: var(--color-surface);
    color: var(--color-text);
    font: inherit;
    font-size: 0.75rem;
    cursor: pointer;
  }

  .team-select:focus-visible {
    outline: none;
    box-shadow: var(--focus-ring-accent);
  }

  .team-select:disabled {
    opacity: 0.55;
    cursor: not-allowed;
  }

  .actions {
    display: flex;
    gap: 0.375rem;
    height: 1.8em;
    align-self: flex-end;
  }

  .helper {
    margin: 0.5rem 0 0;
    color: var(--color-text-faint);
    font-size: 0.75rem;
  }

  .error-line {
    margin: 0.5rem 0 0;
    padding: 0.5rem 0.625rem;
    border: 1px solid var(--color-danger-line);
    border-radius: var(--radius-control);
    background: var(--color-danger-soft);
    color: var(--color-danger);
    font-size: 0.8125rem;
  }

  @media (max-width: 42rem) {
    .controls {
      align-items: stretch;
      flex-direction: column;
    }

    .field,
    .actions {
      width: 100%;
    }
  }
</style>
