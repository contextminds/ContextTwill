<script lang="ts">
  /**
   * TeamsSection — the "Teams" section of the workspace administration page (feature
   * 008-workspace-team-admin, T027; US1 "Manage teams and their members"). Mounted by
   * `AdminPage.svelte` (T029) once `context.state.status === 'ready'`; this component owns its
   * own section chrome (title + description + "Create team" trigger, design-notes.md §Teams
   * "Header row") — AdminPage stacks section components with dividers between them, it does not
   * re-render each section's heading itself.
   *
   * Normative sources: design/design-notes.md §Teams (row anatomy: caret + name + member count,
   * create strip, delete-confirm strip) + the T015 addendum (rename/delete icon buttons are
   * ALWAYS rendered on non-primary rows, never hover-gated; the `Everyone` row carries a small
   * accent `Users` icon) + "Data notes" (member count renders only once that team's members have
   * been fetched — `GET /teams` itself carries no count); contracts/admin-page.md "Section ×
   * role matrix" (Teams create/rename/delete: owner|admin only; the section itself renders for
   * owner|admin|editor) and "Per-section behavior" > Teams; research.md D-004 (`Everyone` =
   * `isPrimary`, detected by the flag, never the name; rename/delete suppressed for it, FR-017)
   * and D-007 (delete confirmation = the inline `ConfirmStrip` pattern); decisions-log.md D-014
   * (message-vocabulary reuse: `wsadmin_save` is the shared Save/submit label for both the
   * team-create strip's submit and inline rename; the create-strip TRIGGER uses
   * `wsadmin_create_team`). The exact prop/DOM/testid contract below is pinned VERBATIM by
   * `teams-section.svelte.test.ts` (T018) — do not diverge.
   *
   * Props:
   * - `context`: the page store (`AdminContext`, `$lib/admin`), passed WHOLE — several members
   *   are id-keyed accessors (`membersFor`, `isTeamRowPending`, `teamRowErrorFor`) that don't
   *   flatten across an array of teams. Typed against the local `TeamsSectionContext`
   *   STRUCTURAL interface below (T018's own "TYPING NOTE"), not the concrete `AdminContext`
   *   class — a class type would additionally brand-check `AdminContext`'s `#private` fields,
   *   which no plain test fixture could ever satisfy. `state` is narrowed to the `ready` variant
   *   only: `AdminPage` never mounts this component before `context.state.status === 'ready'`
   *   (contracts/admin-page.md "Page states"), so this component never itself branches on
   *   `status`. NOTE for the next reader (T029): `AdminContext.state`'s real field type is the
   *   WIDER `AdminState` union (loading | error | ready) — TypeScript does NOT retroactively
   *   narrow a class instance's own field type through an `{#if context.state.status ===
   *   'ready'}` guard at the call site (verified empirically: narrowing a discriminant applies
   *   to repeated reads of that same expression, not to the containing object's declared type
   *   when the whole object is then handed to another function/component). A future AdminPage
   *   passing the real `AdminContext` instance here may need a small resolving step (a
   *   `$derived` rebuild of just the needed fields, or loosening this interface's `state.teams`
   *   to optional) — flagged here rather than solved speculatively, since the shape T029 actually
   *   needs depends on how it consumes the store.
   * - `role`: `shell.current.role`, the raw backend value (never pre-narrowed) — this component
   *   calls `canManageWorkspace(role)` itself (mirrors `SettingsArea.svelte`) to gate create/
   *   rename/delete. The section itself always renders regardless of role; gating which
   *   SECTIONS appear at all is `AdminPage`'s job.
   * - `memberArea` (optional): a `Snippet<[team: AdminTeam]>` rendered for the currently expanded
   *   team. COMPOSITION DECISION (T018 dispatch, restated from that file's own header): this
   *   component owns the expanded row's insertion point but does NOT import `TeamMembers.svelte`
   *   (T028) directly — T027 and T028 share the SAME dependency set (T024, T025), neither
   *   depends on the other, so a direct import would make this file's module resolution require
   *   T028 to already exist. `AdminPage` (T029) imports both and supplies
   *   `<TeamMembers {context} {team} {role} />` as this prop for the expanded team.
   *
   * LOCAL STATE (never lifted to the store): create-strip open/value/client-guard-error,
   * per-row rename mode/value, per-row delete-confirm open — exactly one row may be in rename
   * mode and one in delete-confirm at a time (both are single nullable-id fields), independent
   * of each other and of `context.expandedTeamId` (a team may be expanded AND mid-rename at
   * once). Every local mode-switching handler calls `flushSync()` after its `$state` write
   * (mirrors `FolderTreeRow.svelte`/`FolderManageBar.svelte`/`DocumentDetail.svelte`): the pinned
   * test file queries the DOM synchronously right after a raw `.click()`, so the flush must
   * happen inside the handler itself, not wait for Svelte's default microtask-batched effect
   * flush.
   *
   * CREATE / RENAME success handling: both `saveCreateTeam`/`saveRename` `await` the store call
   * and only close their local edit mode once the corresponding store error bucket
   * (`createTeamError` / `teamRowErrorFor(teamId)`) comes back `null` — a failed save leaves the
   * strip/input open so its `teams-create-error`/`team-rename-error-<teamId>` (both nested
   * INSIDE the open strip/form per the pinned testid contract) stays reachable, rather than
   * DocumentDetail's close-immediately idiom (which works there only because that component's
   * `editError` is a separate prop rendered OUTSIDE edit mode). Client-side guard (empty/>50
   * chars — `MAX_NAME_LENGTH`, `$lib/admin`; data-model.md "Validation rules") is CREATE-only,
   * surfaced as `teams-create-error`/`wsadmin_error_name_too_long` before ever calling the store
   * — the pinned behavior text describes no equivalent guard for rename, which always forwards
   * straight to `context.renameTeam`.
   *
   * DELETE: deliberately simpler — `ConfirmStrip` (T025) has no error slot (by design, see its
   * own header comment), so confirming closes the strip immediately and fires
   * `context.deleteTeam(teamId)` without awaiting its outcome (mirrors `DocumentDetail`'s
   * `confirmDelete`). A failed delete leaves `teamRowErrorFor(teamId)` set with nothing local
   * currently surfacing it (no pinned testid exists for a delete-time row error) — flagged as a
   * follow-up rather than inventing UI beyond the pinned contract.
   */
  import { flushSync } from 'svelte';
  import type { Snippet } from 'svelte';

  import { MAX_NAME_LENGTH } from '$lib/admin';
  import type { AdminTeam, AdminTeamMembersState } from '$lib/admin';
  import { canManageWorkspace } from '$lib/shell';
  import { m } from '$lib/paraglide/messages';
  import {
    CaretDown,
    CaretRight,
    PencilSimple,
    Plus,
    Trash,
    Users
  } from '$lib/components/icons';
  import ConfirmStrip from './ConfirmStrip.svelte';
  import InlineFeedback from './InlineFeedback.svelte';

  /**
   * Structural subset of `AdminContext` this component reads (T018's own "TYPING NOTE" — see
   * this file's header comment for the full rationale and its one known future caveat).
   */
  interface TeamsSectionContext {
    readonly state: { status: 'ready'; teams: AdminTeam[] };
    readonly expandedTeamId: string | null;
    expandTeam: (teamId: string) => Promise<void>;
    collapseTeam: () => void;
    membersFor: (teamId: string) => AdminTeamMembersState;
    readonly createTeamPending: boolean;
    readonly createTeamError: string | null;
    createTeam: (name: string) => Promise<void>;
    isTeamRowPending: (teamId: string) => boolean;
    teamRowErrorFor: (teamId: string) => string | null;
    renameTeam: (teamId: string, name: string) => Promise<void>;
    deleteTeam: (teamId: string) => Promise<void>;
  }

  let {
    context,
    role,
    memberArea
  }: {
    context: TeamsSectionContext;
    role: string;
    memberArea?: Snippet<[team: AdminTeam]>;
  } = $props();

  const canManage = $derived(canManageWorkspace(role));
  const teams = $derived(context.state.teams);

  // --- create-team strip --------------------------------------------------------------------
  // Length guard uses the shared `MAX_NAME_LENGTH` (`$lib/admin/names.ts`, 50 chars — live-
  // enforced and documented via openapi's `Name` schema, decisions-log.md D-018 item 4) so this
  // bound can never drift from `WorkspaceSection`'s workspace-name field, which uses the same constant.
  let creatingTeam = $state(false);
  let createName = $state('');
  let createLocalError = $state<string | null>(null);
  const createError = $derived(createLocalError ?? context.createTeamError);

  function openCreateStrip(): void {
    createName = '';
    createLocalError = null;
    creatingTeam = true;
    flushSync();
  }

  function closeCreateStrip(): void {
    creatingTeam = false;
    createName = '';
    createLocalError = null;
    flushSync();
  }

  async function saveCreateTeam(): Promise<void> {
    const trimmed = createName.trim();
    if (trimmed === '' || trimmed.length > MAX_NAME_LENGTH) {
      createLocalError = m.wsadmin_error_name_too_long();
      flushSync();
      return;
    }

    createLocalError = null;
    await context.createTeam(trimmed);
    if (context.createTeamError === null) {
      creatingTeam = false;
      createName = '';
    }
    flushSync();
  }

  // --- expand/collapse (store-owned, one-at-a-time) ------------------------------------------
  function isExpanded(teamId: string): boolean {
    return context.expandedTeamId === teamId;
  }

  function toggleTeam(teamId: string): void {
    if (isExpanded(teamId)) {
      context.collapseTeam();
    } else {
      void context.expandTeam(teamId);
    }
  }

  // --- inline rename (regular teams only) -----------------------------------------------------
  let renamingTeamId = $state<string | null>(null);
  let renameValue = $state('');

  function enterRename(team: AdminTeam): void {
    renamingTeamId = team.id;
    renameValue = team.name;
    flushSync();
  }

  function cancelRename(): void {
    renamingTeamId = null;
    renameValue = '';
    flushSync();
  }

  async function saveRename(teamId: string): Promise<void> {
    const trimmed = renameValue.trim();
    await context.renameTeam(teamId, trimmed);
    if (context.teamRowErrorFor(teamId) === null) {
      renamingTeamId = null;
      renameValue = '';
    }
    flushSync();
  }

  // --- delete confirm ---------------------------------------------------------------------
  let deleteConfirmTeamId = $state<string | null>(null);

  function openDeleteConfirm(team: AdminTeam): void {
    deleteConfirmTeamId = team.id;
    flushSync();
  }

  function closeDeleteConfirm(): void {
    deleteConfirmTeamId = null;
    flushSync();
  }

  function confirmDelete(teamId: string): void {
    deleteConfirmTeamId = null;
    flushSync();
    void context.deleteTeam(teamId);
  }
</script>

<div class="teams-section" data-testid="teams-section">
  <div class="section-header">
    <div class="heading">
      <h2>{m.wsadmin_section_teams_title()}</h2>
      <p class="description">{m.wsadmin_section_teams_description()}</p>
    </div>
    {#if canManage && !creatingTeam}
      <button
        type="button"
        class="create-trigger"
        data-testid="teams-create-trigger"
        onclick={openCreateStrip}
      >
        <Plus size="0.75rem" aria-hidden="true" />
        {m.wsadmin_create_team()}
      </button>
    {/if}
  </div>

  {#if canManage && creatingTeam}
    <div class="create-strip">
      <div class="create-fields">
        <input
          type="text"
          class="create-input"
          data-testid="teams-create-input"
          aria-label={m.wsadmin_team_name_label()}
          bind:value={createName}
        />
        <div class="create-actions">
          <button
            type="button"
            class="secondary-button"
            data-testid="teams-create-cancel"
            onclick={closeCreateStrip}
          >
            {m.wsadmin_cancel()}
          </button>
          <button
            type="button"
            class="primary-button"
            data-testid="teams-create-save"
            disabled={context.createTeamPending}
            onclick={saveCreateTeam}
          >
            {m.wsadmin_save()}
          </button>
        </div>
      </div>
      {#if createError}
        <InlineFeedback
          kind="error"
          message={createError ?? ''}
          testid="teams-create-error"
        />
      {/if}
    </div>
  {/if}

  {#if teams.length === 0}
    <p class="empty-state" data-testid="teams-empty">
      {m.wsadmin_teams_empty()}
    </p>
  {:else}
    <div class="team-list">
      {#each teams as team (team.id)}
        {@const expanded = isExpanded(team.id)}
        {@const memberState = context.membersFor(team.id)}
        {@const showControls = canManage && !team.isPrimary}
        {@const rowError = context.teamRowErrorFor(team.id)}
        <div class="team-row" data-testid={`team-row-${team.id}`}>
          <div class="row-main" class:expanded>
            <button
              type="button"
              class="toggle"
              data-testid={`team-toggle-${team.id}`}
              aria-expanded={expanded}
              aria-label={expanded
                ? m.wsadmin_team_collapse()
                : m.wsadmin_team_expand()}
              onclick={() => toggleTeam(team.id)}
            >
              {#if expanded}
                <CaretDown size="0.75rem" aria-hidden="true" />
              {:else}
                <CaretRight size="0.75rem" aria-hidden="true" />
              {/if}
            </button>

            {#if team.isPrimary}
              <span class="everyone-icon" aria-hidden="true">
                <Users size="0.8125rem" />
              </span>
            {/if}

            {#if renamingTeamId === team.id}
              <div class="rename-form">
                <div class="rename-fields">
                  <input
                    type="text"
                    class="rename-input"
                    data-testid={`team-rename-input-${team.id}`}
                    aria-label={m.wsadmin_team_name_label()}
                    bind:value={renameValue}
                  />
                  <div class="rename-actions">
                    <button
                      type="button"
                      class="secondary-button"
                      data-testid={`team-rename-cancel-${team.id}`}
                      onclick={cancelRename}
                    >
                      {m.wsadmin_cancel()}
                    </button>
                    <button
                      type="button"
                      class="primary-button"
                      data-testid={`team-rename-save-${team.id}`}
                      disabled={context.isTeamRowPending(team.id)}
                      onclick={() => saveRename(team.id)}
                    >
                      {m.wsadmin_save()}
                    </button>
                  </div>
                </div>
                {#if rowError}
                  <InlineFeedback
                    kind="error"
                    message={rowError ?? ''}
                    testid={`team-rename-error-${team.id}`}
                  />
                {/if}
              </div>
            {:else}
              <span class="name" data-testid={`team-name-${team.id}`}>
                {team.name}
              </span>
              {#if memberState.status === 'ready'}
                <span
                  class="member-count"
                  data-testid={`team-member-count-${team.id}`}
                >
                  {m.wsadmin_member_count({
                    count: memberState.members.length
                  })}
                </span>
              {/if}
              <div class="row-actions">
                {#if showControls}
                  <button
                    type="button"
                    class="icon-button"
                    data-testid={`team-rename-${team.id}`}
                    aria-label={m.wsadmin_team_rename()}
                    onclick={() => enterRename(team)}
                  >
                    <PencilSimple size="0.8125rem" aria-hidden="true" />
                  </button>
                  <button
                    type="button"
                    class="icon-button danger"
                    data-testid={`team-delete-${team.id}`}
                    aria-label={m.wsadmin_team_delete()}
                    onclick={() => openDeleteConfirm(team)}
                  >
                    <Trash size="0.8125rem" aria-hidden="true" />
                  </button>
                {/if}
              </div>
            {/if}
          </div>

          {#if deleteConfirmTeamId === team.id}
            <div
              class="delete-confirm"
              data-testid={`team-delete-confirm-${team.id}`}
            >
              <ConfirmStrip
                message={m.wsadmin_team_delete_confirm({ name: team.name })}
                onConfirm={() => confirmDelete(team.id)}
                onCancel={closeDeleteConfirm}
              />
            </div>
          {/if}

          {#if expanded}
            <div class="member-area">
              {@render memberArea?.(team)}
            </div>
          {/if}
        </div>
      {/each}
    </div>
  {/if}
</div>

<style>
  .teams-section {
    display: flex;
    flex-direction: column;
  }

  .section-header {
    display: flex;
    flex-wrap: wrap;
    align-items: flex-start;
    justify-content: space-between;
    gap: 0.75rem;
    margin-bottom: 1.25rem;
  }

  .heading h2 {
    margin: 0 0 0.25rem;
    color: var(--color-text);
    font-size: 0.8125rem;
    font-weight: 600;
  }

  .heading .description {
    margin: 0;
    color: var(--color-text-faint);
    font-size: 0.78125rem;
    line-height: 1.5;
  }

  .create-trigger {
    display: inline-flex;
    flex-shrink: 0;
    align-items: center;
    gap: 0.375rem;
    padding: 0.4375rem 0.75rem;
    border: 1px solid var(--color-border);
    border-radius: var(--radius-control);
    background: var(--color-surface);
    color: var(--color-text-muted);
    font: inherit;
    font-size: 0.78125rem;
    font-weight: 500;
    cursor: pointer;
  }

  .create-trigger:hover {
    background: var(--color-hover);
    color: var(--color-text);
  }

  .create-trigger:focus-visible {
    outline: none;
    box-shadow: var(--focus-ring-accent);
  }

  .create-strip {
    display: flex;
    flex-direction: column;
    gap: 0.5rem;
    margin-bottom: 1rem;
    padding: 0.625rem 0.75rem;
    border: 1px solid var(--color-accent-line);
    border-radius: var(--radius-surface);
    background: var(--color-accent-soft);
  }

  .create-fields,
  .rename-fields {
    display: flex;
    flex-wrap: wrap;
    align-items: center;
    gap: 0.5rem;
  }

  .create-input,
  .rename-input {
    flex: 1;
    min-width: 10rem;
    padding: 0.5625rem 0.75rem;
    border: 1px solid var(--color-border);
    border-radius: var(--radius-control);
    background: var(--color-surface);
    color: var(--color-text);
    font: inherit;
    font-size: 0.84375rem;
  }

  .create-input:focus-visible,
  .rename-input:focus-visible {
    outline: none;
    border-color: var(--color-accent);
    box-shadow: var(--focus-ring-accent);
  }

  .create-actions,
  .rename-actions {
    display: flex;
    flex-shrink: 0;
    gap: 0.5rem;
  }

  .primary-button,
  .secondary-button {
    padding: 0.5rem 1rem;
    border: 1px solid transparent;
    border-radius: var(--radius-control);
    font: inherit;
    font-size: 0.78125rem;
    font-weight: 600;
    cursor: pointer;
  }

  .primary-button {
    background: var(--color-accent);
    color: var(--color-accent-contrast);
  }

  .primary-button:not(:disabled):hover {
    filter: brightness(1.05);
  }

  .primary-button:disabled {
    border-color: var(--color-border);
    background: var(--color-surface);
    color: var(--color-text-faint);
    cursor: not-allowed;
  }

  .secondary-button {
    border-color: var(--color-border);
    background: var(--color-surface);
    color: var(--color-text-muted);
  }

  .secondary-button:hover {
    background: var(--color-hover);
  }

  .primary-button:focus-visible,
  .secondary-button:focus-visible {
    outline: none;
    box-shadow: var(--focus-ring-accent);
  }

  .empty-state {
    margin: 0;
    padding: 0.875rem;
    border: 1px dashed var(--color-border);
    border-radius: var(--radius-surface);
    color: var(--color-text-faint);
    font-size: 0.8125rem;
    text-align: center;
  }

  .team-list {
    display: flex;
    flex-direction: column;
    border: 1px solid var(--color-border);
    border-radius: var(--radius-surface);
    overflow: hidden;
  }

  .team-row + .team-row {
    border-top: 1px solid var(--color-border-soft);
  }

  .row-main {
    display: flex;
    align-items: center;
    gap: 0.5rem;
    padding: 0.625rem 0.875rem;
  }

  .row-main.expanded {
    background: var(--color-surface-alt);
  }

  .toggle {
    display: inline-flex;
    flex-shrink: 0;
    align-items: center;
    justify-content: center;
    padding: 0.25rem;
    border: 0;
    border-radius: var(--radius-control);
    background: transparent;
    color: var(--color-text-muted);
    cursor: pointer;
  }

  .toggle:hover {
    background: var(--color-hover);
  }

  .toggle:focus-visible {
    outline: none;
    box-shadow: var(--focus-ring-accent);
  }

  .everyone-icon {
    display: inline-flex;
    flex-shrink: 0;
    align-items: center;
    color: var(--color-accent);
  }

  .name {
    flex: 1;
    min-width: 0;
    overflow: hidden;
    color: var(--color-text);
    font-size: 0.8125rem;
    font-weight: 600;
    white-space: nowrap;
    text-overflow: ellipsis;
  }

  .member-count {
    flex-shrink: 0;
    color: var(--color-text-muted);
    font-size: 0.75rem;
  }

  .row-actions {
    display: flex;
    flex-shrink: 0;
    gap: 0.125rem;
  }

  .icon-button {
    display: inline-flex;
    align-items: center;
    justify-content: center;
    padding: 0.375rem;
    border: 0;
    border-radius: var(--radius-control);
    background: transparent;
    color: var(--color-text-faint);
    cursor: pointer;
  }

  .icon-button:hover {
    background: var(--color-hover);
    color: var(--color-text);
  }

  .icon-button.danger {
    color: var(--color-danger);
  }

  .icon-button.danger:hover {
    background: var(--color-danger-soft);
  }

  .icon-button:focus-visible {
    outline: none;
    box-shadow: var(--focus-ring-accent);
  }

  .icon-button.danger:focus-visible {
    box-shadow: var(--focus-ring-danger);
  }

  .rename-form {
    display: flex;
    flex: 1;
    flex-direction: column;
    gap: 0.5rem;
    min-width: 0;
  }

  .delete-confirm {
    border-top: 1px solid var(--color-border-soft);
  }

  .member-area {
    padding: 0.5rem 0.875rem 0.75rem;
    border-top: 1px solid var(--color-border-soft);
  }

  /* Accessibility floor beats pixel fidelity at phone widths, even where the prototype uses
     28px icon buttons (design/tokens.md "Touch targets"; same rule 003 applied). Matches the
     existing <=56.25rem breakpoint used by AppShell.svelte/DocumentLibrary.svelte. */
  @media (max-width: 56.25rem) {
    .toggle,
    .icon-button {
      min-width: var(--control-dense);
      min-height: var(--control-dense);
    }
  }
</style>
