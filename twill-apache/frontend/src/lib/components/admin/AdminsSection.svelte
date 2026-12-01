<script lang="ts">
  /**
   * AdminsSection — the "Admins" section of the workspace administration page (feature
   * 008-workspace-team-admin, T046; US3 "Transfer ownership and manage admins"). Mounted by
   * `AdminPage.svelte` (T048) for owner/admin only (`canManageWorkspace(role)`, same gate
   * `WorkspaceSection` already uses) — this component owns its own section chrome (title +
   * description, mirrors `TeamsSection`/`WorkspaceSection`'s own `SectionHeader`).
   *
   * Normative sources: design/design-notes.md §Admins ("Bordered list: rows ... initials avatar
   * (30px square, 6px radius, bar-alt bg / accent initials), name 13px/500 + email 11.5px faint
   * MONO, then either the Owner badge (uppercase chip) or a danger X remove button. Owner row
   * background: bar-alt." + "Add row: email input + primary 'Add admin' + transient 'Added'
   * badge") + the T039 addendum (Owner badge maps to `--color-warning-soft`/`--color-warning`/
   * `--color-warning-line`, reuses `shell_role_owner` — D-014; the owner avatar's optional
   * accent-tinted background; the prototype's client-side "already an admin" pre-check is
   * explicitly NOT ported — verified against the prototype SOURCE
   * (`WorkspaceSettingsPage.tsx`'s `AdminsSection`/`Badge`/`IconButton`), which this component's
   * token/geometry values mirror 1:1); contracts/admin-page.md §Admins (list = `GET
   * /secondary-owners`; the entry whose id equals `workspace.owner` renders the Owner badge and
   * no remove control, FR-008/D-002; every other entry gets an immediate remove; add = email
   * input + Add, 400 → FR-006 message, list unchanged, success → refetch + transient
   * confirmation) and "Section × role matrix" (Admins: owner/admin identical capability, no role
   * branch — hence NO `role` prop and NO internal role branch here, unlike
   * `TeamsSection`/`WorkspaceSection`); research.md D-002 (owner identified by id-match against
   * `workspace.owner`, tolerate the owner being absent from the list entirely) and D-010 (errors
   * surface truthfully); data-model.md "Validation rules" (admin-add target: plausible email,
   * NO wildcard variant, D-008 contrast — `isPlausibleEmail`, `$lib/admin`); decisions-log.md
   * D-014 (Owner badge reuses `shell_role_owner`, never a new key) and D-019 (row/form errors
   * render the store message UNWRAPPED, never `wsadmin_error_generic`). The exact prop/DOM/
   * testid contract below is pinned VERBATIM by `admins-section.svelte.test.ts` (T040) — do not
   * diverge.
   *
   * Props:
   * - `context`: the page store (`AdminContext`, `$lib/admin`), passed WHOLE — several members
   *   are id-keyed accessors (`isAdminRowPending`, `adminRowErrorFor`) that don't flatten across
   *   the admins array. Typed against the local `AdminsSectionContext` STRUCTURAL interface
   *   below (mirrors `TeamsSectionContext`/`WorkspaceSectionContext`'s own "TYPING NOTE") rather
   *   than the concrete `AdminContext` class, which would additionally brand-check its
   *   `#private` fields — no plain test fixture could ever satisfy that. `adminsState` keeps the
   *   FULL `loading|ready|error` union (unlike `TeamsSectionContext.state`, which `AdminPage`
   *   pre-narrows to `ready` before ever mounting `TeamsSection`): the admins list is a
   *   SEPARATE, independently-sequenced fetch (`context.svelte.ts`'s own header: populated only
   *   after `getTeams` AND the settings load have both settled), so it can still be
   *   loading/erroring even once the page's overall `state` is `ready` — this component is the
   *   one place that owns rendering all three variants.
   * - `ownerId`: the normalized `workspace.owner` (research.md D-002), resolved and passed by
   *   `AdminPage` — this component does its OWN `admin.id === ownerId` comparison per row, never
   *   a pre-resolved boolean/index, so the same comparison rule stays in one place regardless of
   *   which row (if any) matches.
   *
   * NO ROLE PROP / NO SELF-GUARD: unlike every other section in this feature, Admins gives
   * owner and admin the IDENTICAL capability (contracts/admin-page.md role matrix, no asterisk) —
   * `AdminPage` decides WHETHER to mount this section at all; once mounted, every control here is
   * unconditionally offered. There is also no self-guard: an owner/admin removing their OWN
   * non-owner admin row is a real, allowed action (only the owner ROW itself — identified by
   * `admin.id === ownerId` — is exempt from removal, per FR-008).
   *
   * MONOGRAM (`admin-avatar`'s initials over `nick || email`): restates — deliberately does NOT
   * import — `WorkspaceSwitcher.svelte`'s own unexported per-word `monogram()` (decisions-log.md
   * D-017's restate-over-cross-import precedent). NOT the prototype source's naive
   * `name.split(" ").map(n => n[0]).join("").slice(0, 2)` (which would yield a ONE-CHARACTER
   * result for any whitespace-free source, e.g. a bare email) — the per-word algorithm's
   * single-word branch (first two characters of that one token) is required for a sensible
   * two-character monogram over an email address, the common case here.
   *
   * ADD FORM (single combined error slot, deliberately unlike `TeamMembers`' two separate
   * validation/server error slots): `handleAddSubmit` mirrors `TeamsSection.saveCreateTeam`'s
   * client-guard-then-store-call shape — `isPlausibleEmail` (`$lib/admin`) runs on submit, not
   * per keystroke (mirrors `TeamMembers.handleAddSubmit`); a failing check sets the LOCAL
   * `localValidationError` and returns without ever calling `context.addAdmin` (D-010 — no
   * client-side EXISTENCE pre-check is ever performed, only a syntax gate: the design-notes T039
   * addendum explicitly says the prototype's client-side "already an admin" check is NOT
   * ported). `admin-add-submit` is disabled ONLY while the trimmed input is empty or
   * `addAdminPending` — never merely for a malformed/wildcard shape, so a submit attempt is
   * always reachable and can always surface its own local error. `admin-add-error` shows, in ONE
   * slot, the first of: (1) `localValidationError` — a FRESH client-side validation error on a
   * resubmit always wins over a STALE `context.addAdminUserNotFound`/`context.addAdminError`,
   * since the store only clears those flags INSIDE `addAdmin` itself, never on a client-rejected
   * resubmit (review-finding regression fix; mirrors `TeamsSection`'s `createLocalError ??
   * context.createTeamError` / `WorkspaceSection`'s `nameTooLong ? ... : context.renameError`
   * local-first precedent); (2) else `context.addAdminUserNotFound` →
   * `m.wsadmin_error_user_not_found()`; (3) else `context.addAdminError` verbatim (D-010/D-019 —
   * never wrapped in `wsadmin_error_generic`). Every submit attempt (valid or not) first clears
   * any stale `admin-add-saved` badge/timer — "cleared on ... resubmit".
   *
   * TIMING: mirrors `WorkspaceSection`'s posture — no `flushSync()` calls anywhere. Every
   * user-visible effect this component produces is either a synchronous prop/derived read (the
   * initial render, and the disabled/error states, which the pinned tests probe via Svelte's
   * own reactive re-render — no manual flush needed since assertions poll) or the result of an
   * `await`ed store call (`admin-add-saved`), which the tests observe via polling helpers
   * instead of a synchronous post-click assertion.
   */
  import { onDestroy } from 'svelte';

  import { isPlausibleEmail } from '$lib/admin';
  import type { AdminAdminsState, AdminUser } from '$lib/admin';
  import { m } from '$lib/paraglide/messages';
  import { X } from '$lib/components/icons';

  import InlineFeedback from './InlineFeedback.svelte';

  /** Transient "Added" badge duration (design-notes.md §Admins "transient 'Added' badge", ~2.5s
   *  per the Workspace/Ownership sibling sections) — mirrors `WorkspaceSection`'s own
   *  `SAVED_BADGE_DURATION_MS`. */
  const SAVED_BADGE_DURATION_MS = 2500;

  /**
   * Structural subset of `AdminContext` this component reads (see the header comment's "Props"
   * section for the full typing rationale).
   */
  interface AdminsSectionContext {
    readonly adminsState: AdminAdminsState;
    readonly addAdminPending: boolean;
    readonly addAdminError: string | null;
    readonly addAdminUserNotFound: boolean;
    addAdmin: (email: string) => Promise<void>;
    isAdminRowPending: (email: string) => boolean;
    adminRowErrorFor: (email: string) => string | null;
    removeAdmin: (email: string) => Promise<void>;
  }

  let { context, ownerId }: { context: AdminsSectionContext; ownerId: string } =
    $props();

  // --- admins list (a separately-sequenced fetch — see the header's "Props" note) -------------
  const adminsReady = $derived(context.adminsState.status === 'ready');
  const admins: AdminUser[] = $derived(
    context.adminsState.status === 'ready' ? context.adminsState.admins : []
  );
  const adminsErrorMessage = $derived(
    context.adminsState.status === 'error' ? context.adminsState.message : null
  );

  /**
   * Per-word monogram over `source` (design-notes §Admins "initials avatar"). Restates (never
   * imports) `WorkspaceSwitcher.svelte`'s own identical algorithm — see this file's header
   * comment's "MONOGRAM" note for why the prototype's own naive full-string slice is NOT used
   * instead.
   */
  function monogram(source: string): string {
    const words = source
      .split(/\s+/)
      .filter((word) => /\p{L}|\p{N}/u.test(word));

    if (words.length >= 2) {
      return (words[0].charAt(0) + words[1].charAt(0)).toUpperCase();
    }

    if (words.length === 1) {
      return words[0]
        .slice(0, 2)
        .toUpperCase()
        .padEnd(2, words[0].charAt(0).toUpperCase());
    }

    return '--';
  }

  // --- add-admin form -------------------------------------------------------------------------
  let addInputValue = $state('');
  let localValidationError = $state<string | null>(null);
  let addedSaved = $state(false);
  let addedSavedTimer: ReturnType<typeof setTimeout> | undefined;

  const trimmedAddValue = $derived(addInputValue.trim());
  const addSubmitDisabled = $derived(
    trimmedAddValue === '' || context.addAdminPending
  );
  const addErrorText = $derived(
    localValidationError ??
      (context.addAdminUserNotFound
        ? m.wsadmin_error_user_not_found()
        : context.addAdminError)
  );

  function clearAddedSavedTimer(): void {
    if (addedSavedTimer !== undefined) {
      clearTimeout(addedSavedTimer);
      addedSavedTimer = undefined;
    }
  }

  async function handleAddSubmit(): Promise<void> {
    const value = trimmedAddValue;

    clearAddedSavedTimer();
    addedSaved = false;

    if (!isPlausibleEmail(value)) {
      localValidationError = m.wsadmin_error_invalid_email();
      return;
    }

    localValidationError = null;
    await context.addAdmin(value);
    if (context.addAdminError === null && !context.addAdminUserNotFound) {
      addInputValue = '';
      addedSaved = true;
      addedSavedTimer = setTimeout(() => {
        addedSaved = false;
        addedSavedTimer = undefined;
      }, SAVED_BADGE_DURATION_MS);
    }
  }

  onDestroy(() => {
    clearAddedSavedTimer();
  });
</script>

<div class="admins-section" data-testid="admins-section">
  <div class="section-header">
    <h2>{m.wsadmin_section_admins_title()}</h2>
    <p class="description">{m.wsadmin_section_admins_description()}</p>
  </div>

  {#if adminsReady}
    <div class="admin-list">
      {#each admins as admin (admin.email)}
        {@const isOwnerRow = admin.id === ownerId}
        {@const rowError = context.adminRowErrorFor(admin.email)}
        <div
          class="admin-row"
          class:owner-row={isOwnerRow}
          data-testid={`admin-row-${admin.email}`}
        >
          <div class="row-main">
            <span
              class="admin-avatar"
              class:owner-avatar={isOwnerRow}
              data-testid="admin-avatar"
              aria-hidden="true"
            >
              {monogram(admin.nick || admin.email)}
            </span>

            <div class="identity">
              {#if admin.nick !== ''}
                <span class="admin-nick" data-testid="admin-nick"
                  >{admin.nick}</span
                >
              {/if}
              <span class="admin-email" data-testid="admin-email"
                >{admin.email}</span
              >
            </div>

            {#if isOwnerRow}
              <span class="admin-owner-badge" data-testid="admin-owner-badge">
                {m.shell_role_owner()}
              </span>
            {:else}
              <button
                type="button"
                class="admin-remove"
                data-testid="admin-remove"
                aria-label={m.wsadmin_admin_remove()}
                disabled={context.isAdminRowPending(admin.email)}
                onclick={() => context.removeAdmin(admin.email)}
              >
                <X size={13} aria-hidden="true" />
              </button>
            {/if}
          </div>

          {#if rowError}
            <InlineFeedback
              kind="error"
              message={rowError}
              testid={`admin-row-error-${admin.email}`}
            />
          {/if}
        </div>
      {/each}
    </div>
  {:else if adminsErrorMessage}
    <div class="list-error">
      <InlineFeedback
        kind="error"
        message={adminsErrorMessage}
        testid="admins-list-error"
      />
    </div>
  {:else}
    <!-- adminsState.status === 'loading' (T051 a11y-sweep follow-up, decisions-log.md D-024): a
         truthful loading affordance, never an empty gap between the section header and the add
         form — mirrors AdminPage.svelte's own page-level/`memberArea` loading paragraphs (same
         shared `wsadmin_loading` copy, `role="status"`, token-driven muted text). -->
    <p class="list-loading" role="status" data-testid="admins-list-loading">
      {m.wsadmin_loading()}
    </p>
  {/if}

  <div class="add-form">
    {#if addErrorText}
      <InlineFeedback
        kind="error"
        message={addErrorText}
        testid="admin-add-error"
      />
    {/if}
    <div class="add-row">
      <input
        type="text"
        class="add-input"
        data-testid="admin-add-input"
        placeholder={m.wsadmin_admin_add_placeholder()}
        aria-label={m.wsadmin_admin_add_placeholder()}
        bind:value={addInputValue}
      />
      <button
        type="button"
        class="primary-button"
        data-testid="admin-add-submit"
        disabled={addSubmitDisabled}
        onclick={handleAddSubmit}
      >
        {m.wsadmin_add_admin()}
      </button>
      {#if addedSaved}
        <InlineFeedback
          kind="success"
          message={m.wsadmin_badge_added()}
          testid="admin-add-saved"
        />
      {/if}
    </div>
  </div>
</div>

<style>
  .admins-section {
    display: flex;
    flex-direction: column;
  }

  .section-header {
    margin-bottom: 1.25rem;
  }

  .section-header h2 {
    margin: 0 0 0.25rem;
    color: var(--color-text);
    font-size: 0.8125rem; /* 13px */
    font-weight: 600;
  }

  .section-header .description {
    margin: 0;
    color: var(--color-text-faint);
    font-size: 0.78125rem; /* 12.5px */
    line-height: 1.5;
  }

  .admin-list {
    display: flex;
    flex-direction: column;
    margin-bottom: 1rem;
    border: 1px solid var(--color-border);
    border-radius: var(--radius-surface);
    overflow: hidden;
  }

  .list-error {
    margin-bottom: 1rem;
  }

  .list-loading {
    margin: 0 0 1rem;
    color: var(--color-text-muted);
    font-size: 0.8125rem;
  }

  .admin-row {
    display: flex;
    flex-direction: column;
    gap: 0.375rem;
    padding: 0.625rem 0.875rem; /* 10px 14px, design-notes §Admins */
    background: var(--color-surface);
  }

  .admin-row.owner-row {
    background: var(--color-surface-alt);
  }

  .admin-row + .admin-row {
    border-top: 1px solid var(--color-border-soft);
  }

  .row-main {
    display: flex;
    align-items: center;
    gap: 0.625rem; /* 10px */
  }

  .admin-avatar {
    display: flex;
    flex: none;
    align-items: center;
    justify-content: center;
    width: 1.875rem; /* 30px */
    height: 1.875rem;
    border: 1px solid var(--color-border-soft);
    border-radius: var(
      --radius-control
    ); /* 6px design value, tokens.md 5-6px row */
    background: var(--color-surface-alt);
    color: var(--color-accent);
    font-size: 0.6875rem; /* 11px */
    font-weight: 700;
  }

  /* Optional refinement (T039 addendum): the owner row's own avatar gets a subtle accent tint
     rather than the plain surface-alt every other avatar uses — not required for FR-008
     correctness, purely cosmetic. */
  .admin-avatar.owner-avatar {
    background: var(--color-accent-soft);
  }

  .identity {
    display: flex;
    flex: 1 1 auto;
    flex-direction: column;
    gap: 0.125rem;
    min-width: 0;
  }

  .admin-nick {
    overflow: hidden;
    color: var(--color-text);
    font-size: 0.8125rem; /* 13px */
    font-weight: 500;
    white-space: nowrap;
    text-overflow: ellipsis;
  }

  .admin-email {
    overflow: hidden;
    min-width: 0;
    color: var(--color-text-faint);
    font-family: var(--font-mono);
    font-size: 0.71875rem; /* 11.5px */
    white-space: nowrap;
    text-overflow: ellipsis;
  }

  .admin-owner-badge {
    display: inline-flex;
    flex: none;
    align-items: center;
    padding: 0.125rem 0.4375rem; /* "2px 7px" */
    border: 1px solid var(--color-warning-line);
    border-radius: var(--radius-control);
    background: var(--color-warning-soft);
    color: var(--color-warning);
    font-family: var(--font-mono);
    font-size: 0.65625rem; /* 10.5px */
    font-weight: 600;
    letter-spacing: 0.04em;
    text-transform: uppercase;
  }

  .admin-remove {
    display: inline-flex;
    flex: none;
    align-items: center;
    justify-content: center;
    width: 1.75rem; /* 28px, mirrors TeamMembers' .member-remove */
    height: 1.75rem;
    padding: 0;
    border: 0;
    border-radius: var(--radius-control);
    background: transparent;
    color: var(--color-text-faint);
    cursor: pointer;
  }

  .admin-remove:hover:not(:disabled) {
    background: var(--color-danger-soft);
    color: var(--color-danger);
  }

  .admin-remove:focus-visible {
    outline: none;
    box-shadow: var(--focus-ring-danger);
  }

  .admin-remove:disabled {
    cursor: not-allowed;
    opacity: 0.5;
  }

  .add-form {
    display: flex;
    flex-direction: column;
    gap: 0.5rem;
  }

  .add-row {
    display: flex;
    flex-wrap: wrap;
    align-items: center;
    gap: 0.5rem; /* 8px, mirrors WorkspaceSection's .control-row */
  }

  .add-input {
    flex: 1;
    min-width: 12rem;
    padding: 0.5625rem 0.75rem; /* 9px 12px */
    border: 1px solid var(--color-border);
    border-radius: var(--radius-control);
    background: var(--color-surface);
    color: var(--color-text);
    font: inherit;
    font-size: 0.84375rem; /* 13.5px */
  }

  .add-input:focus-visible {
    outline: none;
    border-color: var(--color-accent);
    box-shadow: var(--focus-ring-accent);
  }

  .primary-button {
    flex-shrink: 0;
    padding: 0.5rem 1rem; /* 8px 16px */
    border: 1px solid transparent;
    border-radius: var(--radius-control);
    background: var(--color-accent);
    color: var(--color-accent-contrast);
    font: inherit;
    font-size: 0.78125rem;
    font-weight: 600;
    cursor: pointer;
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

  .primary-button:focus-visible {
    outline: none;
    box-shadow: var(--focus-ring-accent);
  }

  /* Accessibility floor beats pixel fidelity at phone widths, even where the prototype uses a
     28px icon button (design/tokens.md "Touch targets"; same rule 003/TeamMembers applied).
     Matches the existing <=56.25rem breakpoint used by AppShell.svelte/DocumentLibrary.svelte. */
  @media (max-width: 56.25rem) {
    .admin-remove {
      min-width: var(--control-dense);
      min-height: var(--control-dense);
    }
  }
</style>
