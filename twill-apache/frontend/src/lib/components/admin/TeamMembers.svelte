<script lang="ts">
  /**
   * TeamMembers — renders and manages ONE already-expanded team's member list (feature
   * 008-workspace-team-admin, T028; US1 "Manage teams and their members"). Mounted by
   * `TeamsSection` (T027) only once that team's members have resolved to the `ready` branch of
   * `AdminContext.membersFor(teamId)` — this component never fetches, loads, or renders
   * loading/error chrome itself (`team-members.svelte.test.ts`'s "SCOPE BOUNDARY").
   *
   * Normative sources: contracts/admin-page.md §Teams ("Expanded team" / "Add member" / "Role
   * change" / "Remove"); design/design-notes.md §Teams (member-row anatomy, wildcard mono chip,
   * add-member strip) + design/tokens.md (color/typography mapping); research.md D-003 (role
   * change = members re-POST with the flipped `editor` flag, no dedicated operation), D-004
   * (`Everyone` recognized via `isPrimary`), D-007 (inline danger `ConfirmStrip`, Everyone-removal
   * only — every other removal is immediate), D-008 (add-member client-side syntax gate before any
   * request); spec Clarifications 2026-07-10 + FR-015 (no invited/registration marker for any
   * member) + FR-020 (editor self-guard). The exact prop/testid contract is pinned VERBATIM by
   * `team-members.svelte.test.ts` (T019) — do not diverge.
   *
   * Props: every callback name is literally "on" + the `AdminContext` method `TeamsSection` is
   * expected to bind it to (minus the already-bound `teamId`) — see the test file's own header
   * comment for the full rationale. `isMemberRowPending`/`memberRowErrorFor` are per-email GETTER
   * functions (not a precomputed map): the caller already has the store in scope, and this
   * component never needs to know `teamId` itself.
   *
   * GATING: member controls (add form, role select, remove) are NOT gated by
   * `canManageWorkspace` here — every role that reaches this component (owner/admin/editor)
   * manages members of the teams `TeamsSection` chooses to show it (T015 design-review note). The
   * ONLY conditional inside this component is the FR-020 self-guard below.
   *
   * SELF-GUARD (FR-020): computed HERE, per row, from `currentUserId`/`currentRole` —
   * `currentRole === 'editor' && member.id === currentUserId`. Owner/admin rows are never
   * self-guarded, even on their own row. A self-guarded row renders a static `member-role-label`
   * in place of the role `<select>` and has no `member-remove` control at all.
   *
   * REMOVE FLOW: a non-`isPrimary` team removes immediately (`onRemoveTeamMember(email)` on
   * click). The `isPrimary` (`Everyone`) team instead swaps the row's inner content for a danger
   * `ConfirmStrip` (mirrors the team-delete row pattern — design-notes.md "re-use this exact
   * pattern for the Everyone-removal confirmation") — the row's own `member-row-<email>` wrapper
   * is the element that stays mounted while its children swap between the normal row and the
   * confirm strip, so it stays locatable by the same testid throughout (never a separate
   * `{#if}`/`{:else}` pair with two different root elements for the same keyed `{#each}` entry).
   *
   * ADD-FORM VALIDATION (D-008): `validateMemberInput` (`$lib/admin`) runs on submit, not per
   * keystroke. `{valid:false}` shows a LOCAL `member-add-validation-error` (mapped from `code`)
   * and never calls `onAddTeamMember`; `{valid:true}` clears it, resets the field, and calls
   * `onAddTeamMember(value, editor)`. Kept in a slot separate from the server-side `addMemberError`
   * prop (`member-add-error`) — the two can never legitimately co-occur (a request is only ever
   * issued once client validation has passed).
   *
   * Every local mode-switching handler (open/close the remove-confirm, set/clear the add-form
   * validation error) calls `flushSync()` right after its `$state` write — `team-members.svelte
   * .test.ts` queries the DOM synchronously immediately after a raw `.click()`, with no
   * intervening `await tick()` (mirrors `DocumentDetail.svelte`/`DocumentRow.svelte`'s idiom).
   *
   * DEVIATION (documented; not pinned either way by T019 — no assertion checks font-family): the
   * prototype source (`WorkspaceSettingsPage.tsx`) and `desktop-admin-teams-light.png` apply
   * `--font-mono` ONLY to the wildcard chip, not to a plain row's email (its `fontFamily` is
   * unset, inheriting the body sans font) — this component follows the screenshot exactly rather
   * than the broader "font-mono shared by every row's email" reading offered in T019's own header
   * comment, to stay pixel-faithful for T030's visual verification.
   */
  import { flushSync } from 'svelte';
  import { m } from '$lib/paraglide/messages';
  import { validateMemberInput } from '$lib/admin';
  import type { AdminTeamMember, MemberInputValidation } from '$lib/admin';
  import { Plus, X } from '$lib/components/icons';
  import ConfirmStrip from './ConfirmStrip.svelte';
  import InlineFeedback from './InlineFeedback.svelte';
  import MemberInvitation from './MemberInvitation.svelte';

  let {
    isPrimary,
    members,
    currentUserId,
    currentRole,
    addMemberPending,
    addMemberError,
    onAddTeamMember,
    isMemberRowPending,
    memberRowErrorFor,
    onChangeMemberRole,
    onRemoveTeamMember
  }: {
    isPrimary: boolean;
    members: AdminTeamMember[];
    currentUserId: string;
    currentRole: string;
    addMemberPending: boolean;
    addMemberError: string | null;
    onAddTeamMember: (email: string, editor: boolean) => void;
    isMemberRowPending: (email: string) => boolean;
    memberRowErrorFor: (email: string) => string | null;
    onChangeMemberRole: (email: string, editor: boolean) => void;
    onRemoveTeamMember: (email: string) => void;
  } = $props();

  type RoleValue = 'member' | 'editor';
  type ValidationCode = Extract<
    MemberInputValidation,
    { valid: false }
  >['code'];

  let addInputValue = $state('');
  let addRoleValue = $state<RoleValue>('member');
  let addValidationCode = $state<ValidationCode | null>(null);
  /** Email of the row currently showing the isPrimary-team remove `ConfirmStrip`, or `null` — at
   *  most one row confirms removal at a time (mirrors "one team expanded at a time" elsewhere in
   *  this feature). */
  let removeConfirmEmail = $state<string | null>(null);

  function isSelfGuarded(member: AdminTeamMember): boolean {
    return currentRole === 'editor' && member.id === currentUserId;
  }

  function roleLabel(editor: boolean): string {
    return editor ? m.wsadmin_role_editor() : m.wsadmin_role_member();
  }

  function handleRoleSelectChange(email: string, event: Event): void {
    const value = (event.currentTarget as HTMLSelectElement).value as RoleValue;
    onChangeMemberRole(email, value === 'editor');
  }

  function handleRemoveClick(email: string): void {
    if (isPrimary) {
      removeConfirmEmail = email;
      flushSync();
      return;
    }
    onRemoveTeamMember(email);
  }

  function confirmRemove(email: string): void {
    removeConfirmEmail = null;
    flushSync();
    onRemoveTeamMember(email);
  }

  function cancelRemove(): void {
    removeConfirmEmail = null;
    flushSync();
  }

  function validationMessage(code: ValidationCode): string {
    return code === 'too-long'
      ? m.wsadmin_error_name_too_long()
      : m.wsadmin_error_invalid_email_or_wildcard();
  }

  function handleAddSubmit(): void {
    const result = validateMemberInput(addInputValue);
    if (!result.valid) {
      addValidationCode = result.code;
      flushSync();
      return;
    }

    const email = addInputValue;
    const editor = addRoleValue === 'editor';
    addValidationCode = null;
    addInputValue = '';
    addRoleValue = 'member';
    flushSync();
    onAddTeamMember(email, editor);
  }
</script>

<div class="team-members" data-testid="team-members">
  <div class="member-rows" role="list">
    {#each members as member (member.email)}
      <div
        class="member-row"
        role="listitem"
        data-testid={`member-row-${member.email}`}
      >
        {#if removeConfirmEmail === member.email}
          <div
            class="remove-confirm"
            data-testid={`member-remove-confirm-${member.email}`}
          >
            <ConfirmStrip
              message={m.wsadmin_everyone_removal_confirm({
                email: member.email
              })}
              onConfirm={() => confirmRemove(member.email)}
              onCancel={cancelRemove}
            />
          </div>
        {:else}
          <div class="row-main">
            <div class="identity">
              <span
                class="member-email"
                class:wildcard-chip={member.isWildcard}
                data-testid="member-email"
              >
                {member.email}
              </span>
              {#if !member.isWildcard && member.firstLoginCode}
                <MemberInvitation
                  email={member.email}
                  code={member.firstLoginCode}
                />
              {/if}
              {#if member.nick !== ''}
                <span class="member-nick" data-testid="member-nick"
                  >{member.nick}</span
                >
              {/if}
            </div>

            <div class="controls">
              {#if isSelfGuarded(member)}
                <span class="member-role-label" data-testid="member-role-label">
                  {roleLabel(member.isEditor)}
                </span>
              {:else}
                <select
                  class="member-role-select"
                  data-testid="member-role-select"
                  aria-label={m.wsadmin_member_role_label()}
                  value={member.isEditor ? 'editor' : 'member'}
                  disabled={isMemberRowPending(member.email)}
                  onchange={(event) =>
                    handleRoleSelectChange(member.email, event)}
                >
                  <option value="member">{m.wsadmin_role_member()}</option>
                  <option value="editor">{m.wsadmin_role_editor()}</option>
                </select>

                <button
                  type="button"
                  class="member-remove"
                  data-testid="member-remove"
                  aria-label={m.wsadmin_member_remove()}
                  disabled={isMemberRowPending(member.email)}
                  onclick={() => handleRemoveClick(member.email)}
                >
                  <X size={13} aria-hidden="true" />
                </button>
              {/if}
            </div>
          </div>

          {#if memberRowErrorFor(member.email)}
            <InlineFeedback
              kind="error"
              message={memberRowErrorFor(member.email) ?? ''}
              testid="member-row-error"
            />
          {/if}
        {/if}
      </div>
    {/each}
  </div>

  <div class="add-member-form">
    {#if addValidationCode}
      <InlineFeedback
        kind="error"
        message={validationMessage(addValidationCode)}
        testid="member-add-validation-error"
      />
    {/if}
    {#if addMemberError}
      <InlineFeedback
        kind="error"
        message={addMemberError}
        testid="member-add-error"
      />
    {/if}
    <div class="add-row">
      <input
        type="text"
        class="add-input"
        data-testid="member-add-input"
        placeholder={m.wsadmin_member_add_placeholder()}
        aria-label={m.wsadmin_member_add_placeholder()}
        bind:value={addInputValue}
      />
      <select
        class="add-role-select"
        data-testid="member-add-role-select"
        aria-label={m.wsadmin_member_role_label()}
        bind:value={addRoleValue}
      >
        <option value="member">{m.wsadmin_role_member()}</option>
        <option value="editor">{m.wsadmin_role_editor()}</option>
      </select>
      <button
        type="button"
        class="add-submit"
        data-testid="member-add-submit"
        disabled={addMemberPending}
        onclick={handleAddSubmit}
      >
        <Plus size={12} aria-hidden="true" />
        {m.wsadmin_add()}
      </button>
    </div>
  </div>
</div>

<style>
  .team-members {
    display: flex;
    flex-direction: column;
    background: var(--color-bg);
  }

  .member-rows {
    display: flex;
    flex-direction: column;
  }

  .member-row {
    display: flex;
    flex-direction: column;
    gap: 0.375rem;
    padding: 0.4375rem 1rem;
    border-block-end: 1px solid var(--color-border-soft);
  }

  .row-main {
    display: flex;
    flex-wrap: wrap;
    align-items: center;
    gap: 0.625rem;
  }

  .identity {
    display: flex;
    flex: 1 1 auto;
    align-items: center;
    gap: 0.5rem;
    min-width: 0;
  }

  .member-email {
    overflow: hidden;
    min-width: 0;
    color: var(--color-text-muted);
    font-size: 0.8125rem;
    text-overflow: ellipsis;
    white-space: nowrap;
  }

  .member-email.wildcard-chip {
    flex-shrink: 0;
    padding: 0.125rem 0.5rem;
    overflow: visible;
    border: 1px solid var(--color-accent-line);
    border-radius: var(--radius-control);
    background: var(--color-accent-soft);
    color: var(--color-accent);
    font-family: var(--font-mono);
    font-size: 0.78125rem;
    font-weight: 600;
    white-space: normal;
    text-overflow: clip;
    overflow-wrap: anywhere;
    letter-spacing: 0.01em;
  }

  .member-nick {
    flex-shrink: 0;
    overflow: hidden;
    color: var(--color-text-faint);
    font-size: 0.75rem;
    text-overflow: ellipsis;
    white-space: nowrap;
  }

  .controls {
    display: flex;
    flex-shrink: 0;
    align-items: center;
    gap: 0.375rem;
    margin-inline-start: auto;
  }

  .member-role-label {
    padding: 0.25rem 0.5rem;
    color: var(--color-text-muted);
    font-size: 0.75rem;
  }

  .member-role-select {
    padding: 0.25rem 0.5rem;
    border: 1px solid var(--color-border-soft);
    border-radius: var(--radius-control);
    background: var(--color-surface-alt);
    color: var(--color-text);
    font: inherit;
    font-size: 0.75rem;
  }

  .member-role-select:disabled {
    cursor: not-allowed;
    opacity: 0.6;
  }

  .member-role-select:focus-visible {
    outline: none;
    box-shadow: var(--focus-ring-accent);
  }

  .member-remove {
    display: inline-flex;
    flex-shrink: 0;
    align-items: center;
    justify-content: center;
    width: 1.75rem;
    height: 1.75rem;
    padding: 0;
    border: 0;
    border-radius: var(--radius-control);
    background: transparent;
    color: var(--color-text-faint);
    cursor: pointer;
  }

  .member-remove:hover:not(:disabled) {
    background: var(--color-danger-soft);
    color: var(--color-danger);
  }

  .member-remove:focus-visible {
    outline: none;
    box-shadow: var(--focus-ring-danger);
  }

  .member-remove:disabled {
    cursor: not-allowed;
    opacity: 0.5;
  }

  .add-member-form {
    display: flex;
    flex-direction: column;
    gap: 0.5rem;
    padding: 0.625rem 1rem;
    border-block-start: 1px solid var(--color-border-soft);
  }

  .add-row {
    display: flex;
    flex-wrap: wrap;
    align-items: center;
    gap: 0.375rem;
  }

  .add-input {
    flex: 1 1 12rem;
    min-width: 12rem;
    padding: 0.4375rem 0.625rem;
    border: 1px solid var(--color-border);
    border-radius: var(--radius-control);
    background: var(--color-surface);
    color: var(--color-text);
    font: inherit;
    font-size: 0.8125rem;
  }

  .add-input:focus-visible {
    outline: none;
    box-shadow: var(--focus-ring-accent);
  }

  .add-role-select {
    padding: 0.4375rem 0.625rem;
    border: 1px solid var(--color-border-soft);
    border-radius: var(--radius-control);
    background: var(--color-surface-alt);
    color: var(--color-text);
    font: inherit;
    font-size: 0.8125rem;
  }

  .add-role-select:focus-visible {
    outline: none;
    box-shadow: var(--focus-ring-accent);
  }

  .add-submit {
    display: inline-flex;
    flex-shrink: 0;
    align-items: center;
    gap: 0.3125rem;
    padding: 0.4375rem 0.875rem;
    border: 1px solid var(--color-border);
    border-radius: var(--radius-control);
    background: transparent;
    color: var(--color-text-muted);
    font: inherit;
    font-size: 0.8125rem;
    font-weight: 600;
    cursor: pointer;
  }

  .add-submit:hover:not(:disabled) {
    background: var(--color-hover);
  }

  .add-submit:focus-visible {
    outline: none;
    box-shadow: var(--focus-ring-accent);
  }

  .add-submit:disabled {
    cursor: not-allowed;
    opacity: 0.6;
  }

  /* Accessibility floor beats pixel fidelity at phone widths, parity with TeamsSection.svelte's
     .toggle/.icon-button rule (design/tokens.md "Touch targets"; same rule 003 applied). Matches
     the existing <=56.25rem breakpoint used by AppShell.svelte/DocumentLibrary.svelte.
     .member-role-select/.add-role-select are included because their natural (unset) height is
     also below --control-dense at this breakpoint. */
  @media (max-width: 56.25rem) {
    .member-remove,
    .member-role-select,
    .add-role-select {
      min-width: var(--control-dense);
      min-height: var(--control-dense);
    }
  }
</style>
