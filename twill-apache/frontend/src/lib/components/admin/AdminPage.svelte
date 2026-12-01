<script lang="ts">
  /**
   * AdminPage — the workspace & team administration page body (008-workspace-team-admin, T029).
   * Mounted by `src/routes/(app)/w/[workspaceId]/settings/workspace/+page.svelte`, whose
   * `+page.ts` load already restricted entry to `owner|admin|editor`
   * (`canOpenWorkspaceAdmin`, research.md D-001) before this component ever mounts — this
   * component adds no gate of its own.
   *
   * Owns a per-mount `AdminContext` (`$lib/admin`, T024 — one instance per route mount, not a
   * singleton) loaded from `shell.current.workspace.id` on mount and again on every workspace
   * switch (an `$effect` tracking that reactive read, mirroring `DocumentLibrary.svelte`'s own
   * `context.load()` idiom), and drives the three page states contracts/admin-page.md "Page
   * states" describes: `loading` (a status affordance), `error` (`context.state.message`
   * wrapped in the `wsadmin_error_generic` localized frame, D-010, + a `context.state.retry()`
   * control), `ready` (the section composition below).
   *
   * PAGE HEADER: the shell TopBar (`w/[workspaceId]/+layout.svelte`) already renders this
   * route's title (`shell_page_title_workspace_settings`) as the page's sole `<h1>` — this
   * component must not duplicate that text (same rule the personal-settings/document-library
   * pages already follow). The design-notes.md "56px header" IS that TopBar row; this
   * component's own contribution is the scrollable content column below it (`max-width: 660px`,
   * padding `32px 28px 80px`, expressed in rem per design/tokens.md's "no micro-spacing scale,
   * plain rem values" rule), landmarked as a `<section>` whose accessible name is the distinct
   * `wsadmin_page_title` message — mirrors the personal-settings page's
   * `aria-label={m[data.title]()}` pattern, using a page-local message key here instead since
   * this page needs no other data from the route's own `data` prop.
   *
   * SECTION COMPOSITION (contracts/admin-page.md "Section × role matrix"): US1 ships the Teams
   * section, rendered for every admitted role (owner/admin/editor) UNGATED by this component —
   * the route guard already restricted entry, `TeamsSection` (T027) internally gates its own
   * create/rename/delete controls via `canManageWorkspace`, and `TeamMembers` (T028) self-guards
   * the signed-in editor's own row (FR-020). US2 (T037) adds `WorkspaceSection`, mounted BEFORE
   * `TeamsSection` per the prototype's section order (Workspace, Teams, Admins, Ownership —
   * design-notes.md "UI flow") — UNLIKE `TeamsSection`, this component gates the mount itself
   * (`canManageWorkspace(role)`: owner|admin only) since, per the role matrix, an editor sees NO
   * Workspace section at all (not even a read-only variant). `AdminsSection`/`OwnershipSection`
   * (US3, T048) mount AFTER `TeamsSection`, each independently gated by this component the same
   * way `WorkspaceSection` is (never ungated like `TeamsSection`): `AdminsSection` behind the
   * SAME `canManageWorkspace(role)` check as `WorkspaceSection` (the role matrix gives owner and
   * admin IDENTICAL capability on that row, no asterisk); `OwnershipSection` behind
   * `role === 'owner'` alone (admin sees no Ownership section at all — the one row in the whole
   * matrix restricted to a single role). Both sit inside the SAME `.sections` wrapper below
   * (spaces every mounted section with the design-notes.md 36px divider rhythm, however many are
   * present — the divider rule is agnostic to which/how-many sections actually render), and both
   * receive this component's real `context` (the `AdminContext` instance) passed straight
   * through: unlike `TeamsSection`'s `state` (which needs narrowing to its `ready` variant, see
   * "ADMINSTATE TYPING" below), neither `AdminsSectionContext` nor `OwnershipSectionContext`
   * declares a narrower field type than what `AdminContext` already exposes, so the structural
   * match holds with no resolving step/adapter. This component does NOT render its own
   * "Teams"/"Workspace"/"Admins"/"Ownership" heading — each section component owns its own
   * chrome (their own header comments; flagged during `TeamsSection`'s review to avoid a
   * duplicate heading).
   *
   * OWNERID (US3, T048): the other prop `AdminsSection`/`OwnershipSection` share — the
   * normalized `workspace.owner` id (research.md D-002) each uses to identify the owner's own
   * row/card (`AdminsSection`'s per-row `admin.id === ownerId` compare; `OwnershipSection`'s own
   * D-002 resolution chain). `shell.current.workspace.owner` is ALREADY a normalized, plain
   * string by the time it reaches this component: every fetch that populates `shell.current`
   * (`getWorkspaces`/`getWorkspaceDetail`, `$lib/shell/api`) parses its body through
   * `parseWorkspace` (`$lib/shell/api/parse.ts`), which runs `normalizeId` on the wire `owner`
   * field — the exact same boundary `$lib/admin/parse.ts`'s `parseAdminUsers` runs on every
   * admin row's own `id`. So a bare `shell.current?.workspace.owner ?? ''` read below is both
   * correct and sufficient; a second `normalizeId` pass here would be redundant, not merely
   * unneeded. Reactivity: `ownerId`, like `role`, is a plain `$derived` off `shell.current` — a
   * successful ownership transfer re-reads the workspace detail and reactivates the shell
   * (`AdminContext.transferOwnership`, T045), which flips `shell.current.role` away from
   * `'owner'` and `shell.current.workspace.owner` to the new owner's id; both derived values pick
   * this up automatically, so `OwnershipSection` and `WorkspaceSection`'s owner-editable-name
   * branch disappear on the very next render with no extra wiring in this component.
   *
   * WORKSPACE-SWITCH RESEED (`WorkspaceSection`'s own header comment, "RESEED ON WORKSPACE
   * SWITCH"): this component is never remounted by the router across a workspace switch (only
   * `context.load()` re-runs, via the `$effect` below) — `WorkspaceSection`'s own local edit
   * buffers (the name input, the picked content language) would otherwise keep showing the
   * PREVIOUS workspace's values. Wrapping its mount in `{#key workspaceId}` (the SAME derived
   * value the load effect already tracks) forces Svelte to destroy and recreate that component
   * instance on every workspace switch, re-seeding its local state fresh — simpler than an
   * internal `$effect` inside `WorkspaceSection` itself tracking the same id.
   *
   * ADMINSTATE TYPING (T027's own "TYPING NOTE" flagged this for whichever task wired the real
   * store in): `TeamsSection` types its `context` prop against a STRUCTURAL, unexported
   * `TeamsSectionContext` interface narrowed to `state.status === 'ready'` — passing this
   * component's real `AdminContext` instance straight through does not type-check (TypeScript
   * does not retroactively narrow `AdminContext.state`'s declared `AdminState` union through
   * this component's OWN `{#if context.state.status === 'ready'}` branch once the whole
   * `context` object crosses a component boundary). `buildTeamsSectionContext` below is the
   * resolving step that comment anticipated: called only from the branch that has ALREADY
   * narrowed `context.state` to its `ready` variant (the `{@const readyState = context.state}`
   * binding at the call site), it forwards every other member by delegating to the real
   * `context`'s own methods (wrapped in arrow functions — `AdminContext`'s methods are plain
   * class methods and would lose their `this` binding if forwarded unwrapped; never
   * re-implementing their logic), shaped to exactly match what `TeamsSection` expects.
   *
   * `memberArea` (passed to `TeamsSection` as its expanded-team insertion point — that
   * component's own "COMPOSITION DECISION"): owns the per-team MEMBER loading/error/ready
   * chrome `TeamMembers`' own header comment left to this component — reads
   * `context.membersFor(team.id)` and renders `TeamMembers` only once that team's member list is
   * `ready`, wiring every callback to the `AdminContext` method it's named after (that
   * component's own naming rationale), with `teamId` already bound via closure so `TeamMembers`
   * itself never needs to know it.
   */
  import { AdminContext, type AdminState, type AdminTeam } from '$lib/admin';
  import { m } from '$lib/paraglide/messages';
  import { canManageWorkspace, shell } from '$lib/shell';
  import AdminsSection from './AdminsSection.svelte';
  import InlineFeedback from './InlineFeedback.svelte';
  import OwnershipSection from './OwnershipSection.svelte';
  import TeamMembers from './TeamMembers.svelte';
  import TeamsSection from './TeamsSection.svelte';
  import WorkspaceDeleteSection from './WorkspaceDeleteSection.svelte';
  import WorkspaceSection from './WorkspaceSection.svelte';

  const context = new AdminContext();

  // Defensive fallbacks (`shell.current`/`shell.user` are non-null whenever this page actually
  // mounts — the ambient `w/[workspaceId]` layout only renders route children once
  // `shell.status !== 'resolving'`, by which point `activateWorkspace` has already populated
  // both — but every other consumer in this codebase guards the same way rather than asserting
  // non-null, e.g. `DocumentLibrary.svelte`'s `shell.current?.role ?? ''`).
  const role = $derived(shell.current?.role ?? '');
  const currentUserId = $derived(shell.user?.id ?? '');
  const workspaceId = $derived(shell.current?.workspace.id ?? null);
  // Already normalized — never re-run normalizeId here (component header "OWNERID").
  const ownerId = $derived(shell.current?.workspace.owner ?? '');

  // Loads on mount and again whenever the active workspace changes (workspaceId is read
  // synchronously inside the effect, so Svelte tracks it) — mirrors DocumentLibrary.svelte.
  $effect(() => {
    const id = workspaceId;
    if (id === null) {
      return;
    }

    context.load(id).catch(() => {
      // SessionExpiredError: authFetch already redirected to sign-in; every other rejection is
      // already surfaced via context.state (status: 'error'), so this catch exists solely to
      // prevent an unhandled promise rejection.
    });
  });

  /** See the component header "ADMINSTATE TYPING". */
  function buildTeamsSectionContext(
    readyState: Extract<AdminState, { status: 'ready' }>
  ) {
    return {
      state: readyState,
      expandedTeamId: context.expandedTeamId,
      expandTeam: (teamId: string) => context.expandTeam(teamId),
      collapseTeam: () => context.collapseTeam(),
      membersFor: (teamId: string) => context.membersFor(teamId),
      createTeamPending: context.createTeamPending,
      createTeamError: context.createTeamError,
      createTeam: (name: string) => context.createTeam(name),
      isTeamRowPending: (teamId: string) => context.isTeamRowPending(teamId),
      teamRowErrorFor: (teamId: string) => context.teamRowErrorFor(teamId),
      renameTeam: (teamId: string, name: string) =>
        context.renameTeam(teamId, name),
      deleteTeam: (teamId: string) => context.deleteTeam(teamId)
    };
  }
</script>

<section class="admin-page" aria-label={m.wsadmin_page_title()}>
  {#if context.state.status === 'loading'}
    <p class="status-message" role="status">{m.wsadmin_loading()}</p>
  {:else if context.state.status === 'error'}
    {@const errorState = context.state}
    <div class="status-message error" role="alert">
      <p class="error-detail">
        {m.wsadmin_error_generic({ message: errorState.message })}
      </p>
      <button
        type="button"
        class="retry-button"
        onclick={() => errorState.retry()}
      >
        {m.wsadmin_retry()}
      </button>
    </div>
  {:else}
    {@const readyState = context.state}
    <div class="sections">
      <!-- US2 (T037) mounts WorkspaceSection here, before Teams (design-notes.md section
           order); US3 (T048) mounts AdminsSection/OwnershipSection after Teams, below. Gated by
           canManageWorkspace itself (unlike TeamsSection, which always mounts) — an editor sees
           no Workspace section at all. {#key workspaceId} re-seeds WorkspaceSection's local
           state on a workspace switch (component header "WORKSPACE-SWITCH RESEED"). -->
      {#if canManageWorkspace(role)}
        {#key workspaceId}
          <WorkspaceSection
            {context}
            {role}
            templateContext={context}
            settingsPending={context.settingsPending}
            nameSyncFailed={context.renameSyncFailed}
            onRetryNameSync={() => context.retryWorkspaceNameSync()}
          />
        {/key}
      {/if}
      <TeamsSection
        context={buildTeamsSectionContext(readyState)}
        {role}
        {memberArea}
      />
      <!-- US3 (T048): Admins (owner+admin — same gate as WorkspaceSection above), then Ownership
           (owner only) — contracts/admin-page.md "Section × role matrix". Both take `context`
           whole, unlike buildTeamsSectionContext above (component header "SECTION COMPOSITION"),
           and the SAME `ownerId` (component header "OWNERID"). -->
      {#if canManageWorkspace(role)}
        <AdminsSection {context} {ownerId} />
      {/if}
      {#if role === 'owner'}
        <OwnershipSection {context} {ownerId} />
        {#if workspaceId !== null}
          {#key workspaceId}
            <WorkspaceDeleteSection
              {workspaceId}
              workspaceName={shell.current?.workspace.name ?? ''}
              settingsPending={context.settingsPending}
            />
          {/key}
        {/if}
      {/if}
    </div>
  {/if}
</section>

{#snippet memberArea(team: AdminTeam)}
  {@const memberState = context.membersFor(team.id)}
  {#if memberState.status === 'ready'}
    <TeamMembers
      isPrimary={team.isPrimary}
      members={memberState.members}
      {currentUserId}
      currentRole={role}
      addMemberPending={context.isAddMemberPending(team.id)}
      addMemberError={context.addMemberErrorFor(team.id)}
      onAddTeamMember={(email, editor) =>
        context.addTeamMember(team.id, email, editor)}
      isMemberRowPending={(email) => context.isMemberRowPending(team.id, email)}
      memberRowErrorFor={(email) => context.memberRowErrorFor(team.id, email)}
      onChangeMemberRole={(email, editor) =>
        context.changeMemberRole(team.id, email, editor)}
      onRemoveTeamMember={(email) => context.removeTeamMember(team.id, email)}
    />
  {:else if memberState.status === 'error'}
    <InlineFeedback
      kind="error"
      message={memberState.message}
      testid={`member-area-error-${team.id}`}
    />
  {:else}
    <p class="member-area-loading" role="status">{m.wsadmin_loading()}</p>
  {/if}
{/snippet}

<style>
  .admin-page {
    max-width: 41.25rem; /* 660px, design-notes.md "Section anatomy" column width */
    padding: 2rem 1.75rem 5rem; /* 32px 28px 80px */
  }

  .status-message {
    margin: 0;
    color: var(--color-text-muted);
  }

  .status-message.error {
    color: var(--color-text);
  }

  .error-detail {
    margin: 0 0 0.875rem;
    color: var(--color-text-muted);
  }

  .retry-button {
    padding: 0.5rem 1rem;
    border: 1px solid var(--color-accent-line);
    border-radius: var(--radius-control);
    background: var(--color-accent-soft);
    color: var(--color-accent);
    font: inherit;
    font-weight: 600;
    cursor: pointer;
  }

  .retry-button:hover {
    background: var(--color-accent-line);
  }

  .retry-button:focus-visible {
    outline: none;
    box-shadow: var(--focus-ring-accent);
  }

  /* design-notes.md "sections separated by 1px border-soft dividers with 36px vertical margin"
     — applies uniformly regardless of how many sections are mounted (only Teams today; US2/US3
     add more into this same wrapper). Cross-component selector (mirrors
     settings/personal/+page.svelte's `.sections > :global(* + *)`): each section is a separate
     component instance, not a plain child element. */
  .sections > :global(* + *) {
    margin-top: 2.25rem; /* 36px */
    padding-top: 2.25rem;
    border-top: 1px solid var(--color-border-soft);
  }

  .member-area-loading {
    margin: 0;
    color: var(--color-text-muted);
    font-size: 0.8125rem;
  }
</style>
