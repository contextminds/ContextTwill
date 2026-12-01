<script lang="ts">
  /**
   * OwnershipSection — the "Ownership" section of the workspace administration page (feature
   * 008-workspace-team-admin, T047; US3 "Transfer ownership and manage admins"). Mounted by
   * `AdminPage.svelte` (T048) ONLY for `role === 'owner'` (contracts/admin-page.md "Section ×
   * role matrix" — Ownership: owner only, hidden entirely for every other role): this component
   * takes NO `role` prop and adds no role branch of its own, mirroring how `WorkspaceSection` is
   * only ever mounted for owner/admin by `AdminPage`'s own `canManageWorkspace` gate.
   *
   * Normative sources: design/design-notes.md §Ownership ("Current-owner card: panel bg, 1px
   * border, 8px radius, 14px 16px padding — amber Crown icon, 'Current owner: **{name}**' 13px
   * dim + mono email faint"; "Info note: bar-alt bg, border-soft, 6px radius, 13px faint —
   * states the transfer is immediate, no confirmation, cannot be undone from here"; "Transfer
   * row: email input + primary 'Transfer ownership' + transient 'Transferred' badge; ErrorBanner
   * for not-found") + behavior delta 3 (the info note must NOT claim "The current owner becomes
   * a regular admin." — the contract is silent on the previous owner's resulting role, research.md
   * D-006) + the T039 addendum (the owner card comes from id-matching, never a mock flag; the
   * layout must tolerate the owner being absent from `context.adminsState`); research.md D-002
   * (the owner-card resolution chain: matched `adminsState` entry -> `shell.user` -> raw id,
   * NEVER invented, Principle II) and D-006 (transfer submits directly with NO confirmation,
   * FR-005; re-derives everything from the backend on success; makes no claim about the previous
   * owner's resulting role) and D-010 (row/form errors render UNWRAPPED, never framed in
   * `wsadmin_error_generic` — decisions-log.md D-019's convention note); contracts/admin-page.md
   * §Ownership ("Transfer form: email input + submit; NO confirmation step (FR-005)... Success ->
   * detail + admins refetch; owner-only controls disappear as the re-read role dictates");
   * data-model.md "Validation rules" (row "Transfer / admin-add target": "plausible email
   * (existence is decided by the backend -> FR-006)"); decisions-log.md D-014 (message-vocabulary
   * conventions) and D-022 (`transfer-ownership`'s not-found answers an undocumented 404 as well
   * as the documented 400 — folded at the STORE level into `context.transferUserNotFound`; this
   * component only ever reads that boolean, never re-derives it). The exact prop/DOM/testid
   * contract below is pinned VERBATIM by `ownership-section.svelte.test.ts` (T041) — do not
   * diverge.
   *
   * Props:
   * - `context`: the page store slice (`AdminContext`, `$lib/admin`), passed WHOLE — mirrors
   *   `AdminsSection`/`WorkspaceSection`'s own rationale (an inter-dependent pending/error/
   *   not-found trio that doesn't flatten cleanly). Typed against the local
   *   `OwnershipSectionContext` STRUCTURAL interface below, not the concrete `AdminContext`
   *   class, which would additionally brand-check its `#private` fields — no plain test fixture
   *   could ever satisfy that.
   * - `ownerId`: the normalized `workspace.owner` (research.md D-002), already resolved by the
   *   caller (`AdminPage`) — this component never re-normalizes an Id.
   *
   * D-002 RESOLUTION CHAIN (first match wins, research.md D-002): (1) `context.adminsState`
   * `status === 'ready'` and an entry's `id === ownerId` -> that entry's `nick`/`email`;
   * (2) else `shell.user !== null && shell.user.id === ownerId` -> `shell.user.nick`/
   * `shell.user.email` (read directly from `$lib/shell`, no prop — mirrors
   * `WorkspaceSection`/`DisplayNameSection`/`AccountSection`'s own direct `shell.*` reads);
   * (3) else the raw `ownerId` string, verbatim — never invented. A non-`ready` `adminsState`
   * (`loading`/`error`) skips branch 1 entirely and falls through to 2/3 without crashing.
   *
   * TRANSFER FORM: NO confirmation step anywhere (FR-005) — a single submit click calls
   * `context.transferOwnership(email)` DIRECTLY, synchronously (before any await). The submit
   * button disables ONLY while the trimmed input is empty or `context.transferPending` — a
   * syntactically malformed but non-empty value stays enabled; the client-side format gate runs
   * at SUBMIT time instead (mirrors `AdminsSection`'s `handleAddSubmit`, not `WorkspaceSection`'s
   * continuously-computed too-long gate): `isPlausibleEmail` (`$lib/admin`, T046) rejects a
   * non-empty, non-plausible value with the DEDICATED `m.wsadmin_error_invalid_email()` key —
   * never `wsadmin_error_invalid_email_or_wildcard()`, since this field (unlike the Team-member
   * add field) never accepts a wildcard (data-model.md's "Transfer / admin-add target" row says
   * plain "plausible email"; Principle II) — with NO store call made in that case. The combined
   * error slot's precedence (highest first): `localValidationError` — a FRESH client-side
   * validation error on a resubmit always wins over a STALE `transferUserNotFound`/
   * `transferError`, since the store only clears those flags INSIDE `transferOwnership` itself,
   * never on a client-rejected resubmit (review-finding regression fix; mirrors `TeamsSection`'s
   * `createLocalError ?? context.createTeamError` / `WorkspaceSection`'s
   * `nameTooLong ? ... : context.renameError` local-first precedent, and `AdminsSection`'s
   * identical fix) — then `transferUserNotFound` (replaces `transferError`) — then
   * `transferError` verbatim (D-010 — never wrapped in `wsadmin_error_generic`). The transient
   * "Transferred" badge (~2.5s, mirrors `WorkspaceSection`/`AdminsSection`'s own timer
   * discipline) shows once `transferOwnership` resolves with both
   * `transferUserNotFound === false` and `transferError === null`.
   *
   * TIMING: no `flushSync()` anywhere — mirrors `AdminsSection`/`WorkspaceSection`'s posture; the
   * pinned tests poll (`vi.waitFor`) for any post-interaction DOM change.
   */
  import { onDestroy } from 'svelte';

  import { isPlausibleEmail } from '$lib/admin';
  import type { AdminAdminsState, AdminUser } from '$lib/admin';
  import { shell } from '$lib/shell';
  import { m } from '$lib/paraglide/messages';
  import { Crown } from '$lib/components/icons';

  import InlineFeedback from './InlineFeedback.svelte';

  /** Transient "Transferred" badge duration (design-notes.md §Ownership "transient 'Transferred'
   *  badge"), mirrors `WorkspaceSection`/`AdminsSection`'s own ~2.5s convention. */
  const SAVED_BADGE_DURATION_MS = 2500;

  /**
   * Structural subset of `AdminContext` this component reads (see the header comment's "Props"
   * section for the full typing rationale).
   */
  interface OwnershipSectionContext {
    readonly adminsState: AdminAdminsState;
    readonly transferPending: boolean;
    readonly transferError: string | null;
    readonly transferUserNotFound: boolean;
    transferOwnership: (email: string) => Promise<void>;
  }

  let {
    context,
    ownerId
  }: { context: OwnershipSectionContext; ownerId: string } = $props();

  // --- D-002 owner-card resolution chain (research.md D-002; first match wins) ----------------
  type ResolvedOwner =
    | { kind: 'known'; nick: string; email: string }
    | { kind: 'raw'; id: string };

  const matchedAdmin: AdminUser | undefined = $derived(
    context.adminsState.status === 'ready'
      ? context.adminsState.admins.find((admin) => admin.id === ownerId)
      : undefined
  );

  const resolvedOwner: ResolvedOwner = $derived(
    matchedAdmin !== undefined
      ? { kind: 'known', nick: matchedAdmin.nick, email: matchedAdmin.email }
      : shell.user !== null && shell.user.id === ownerId
        ? { kind: 'known', nick: shell.user.nick, email: shell.user.email }
        : { kind: 'raw', id: ownerId }
  );

  // --- transfer form ----------------------------------------------------------------------------
  let transferInputValue = $state('');
  let localValidationError = $state<string | null>(null);
  let transferSaved = $state(false);
  let transferSavedTimer: ReturnType<typeof setTimeout> | undefined;

  const trimmedTransferValue = $derived(transferInputValue.trim());
  const transferSubmitDisabled = $derived(
    trimmedTransferValue === '' || context.transferPending
  );
  const transferErrorText = $derived(
    localValidationError ??
      (context.transferUserNotFound
        ? m.wsadmin_error_user_not_found()
        : context.transferError)
  );

  function clearTransferSavedTimer(): void {
    if (transferSavedTimer !== undefined) {
      clearTimeout(transferSavedTimer);
      transferSavedTimer = undefined;
    }
  }

  async function handleTransferSubmit(): Promise<void> {
    const value = trimmedTransferValue;

    clearTransferSavedTimer();
    transferSaved = false;

    if (!isPlausibleEmail(value)) {
      localValidationError = m.wsadmin_error_invalid_email();
      return;
    }

    localValidationError = null;
    await context.transferOwnership(value);
    if (context.transferError === null && !context.transferUserNotFound) {
      transferInputValue = '';
      transferSaved = true;
      transferSavedTimer = setTimeout(() => {
        transferSaved = false;
        transferSavedTimer = undefined;
      }, SAVED_BADGE_DURATION_MS);
    }
  }

  onDestroy(() => {
    clearTransferSavedTimer();
  });
</script>

<div class="ownership-section" data-testid="ownership-section">
  <div class="section-header">
    <h2>{m.wsadmin_section_ownership_title()}</h2>
    <p class="description">{m.wsadmin_section_ownership_description()}</p>
  </div>

  <div class="owner-card" data-testid="ownership-current-owner">
    <Crown size={20} class="owner-icon" aria-hidden="true" />
    <div class="owner-info">
      <span class="owner-label">{m.wsadmin_current_owner_label()}</span>
      {#if resolvedOwner.kind === 'known'}
        {#if resolvedOwner.nick !== ''}
          <strong class="owner-name">{resolvedOwner.nick}</strong>
        {/if}
        <span class="owner-email">{resolvedOwner.email}</span>
      {:else}
        <strong class="owner-name">{resolvedOwner.id}</strong>
      {/if}
    </div>
  </div>

  <p class="info-note" data-testid="ownership-info-note">
    {m.wsadmin_ownership_info_note()}
  </p>

  <div class="transfer-form">
    {#if transferErrorText}
      <InlineFeedback
        kind="error"
        message={transferErrorText}
        testid="ownership-transfer-error"
      />
    {/if}
    <div class="control-row">
      <input
        type="text"
        class="text-input"
        data-testid="ownership-transfer-input"
        placeholder={m.wsadmin_transfer_placeholder()}
        aria-label={m.wsadmin_transfer_placeholder()}
        bind:value={transferInputValue}
      />
      <button
        type="button"
        class="primary-button"
        data-testid="ownership-transfer-submit"
        disabled={transferSubmitDisabled}
        onclick={handleTransferSubmit}
      >
        {m.wsadmin_transfer_ownership()}
      </button>
      {#if transferSaved}
        <InlineFeedback
          kind="success"
          message={m.wsadmin_badge_transferred()}
          testid="ownership-transfer-saved"
        />
      {/if}
    </div>
  </div>
</div>

<style>
  .ownership-section {
    display: flex;
    flex-direction: column;
  }

  .section-header {
    margin-bottom: 1.25rem; /* 20px, design-notes.md "SectionHeader ... 20px bottom margin" */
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

  .owner-card {
    display: flex;
    align-items: flex-start;
    gap: 0.625rem; /* 10px */
    margin-bottom: 1rem;
    padding: 0.875rem 1rem; /* 14px 16px, design-notes.md §Ownership */
    border: 1px solid var(--color-border);
    border-radius: var(--radius-surface); /* 8px */
    background: var(--color-surface);
  }

  .owner-card :global(.owner-icon) {
    flex: none;
    margin-top: 0.125rem;
    color: var(--color-warning); /* amber Crown, design-notes.md §Ownership */
  }

  .owner-info {
    display: flex;
    flex-direction: column;
    gap: 0.125rem;
    min-width: 0;
  }

  .owner-label {
    color: var(--color-text-muted);
    font-size: 0.75rem; /* 12px */
    font-weight: 500;
  }

  .owner-name {
    overflow: hidden;
    color: var(--color-text);
    font-size: 0.8125rem; /* 13px */
    font-weight: 600;
    white-space: nowrap;
    text-overflow: ellipsis;
  }

  .owner-email {
    overflow: hidden;
    color: var(--color-text-faint);
    font-family: var(--font-mono);
    font-size: 0.71875rem; /* 11.5px, mirrors AdminsSection's .admin-email */
    white-space: nowrap;
    text-overflow: ellipsis;
  }

  .info-note {
    margin: 0 0 1.25rem;
    padding: 0.625rem 0.75rem;
    border: 1px solid var(--color-border-soft);
    border-radius: var(--radius-control); /* 6px */
    background: var(--color-surface-alt);
    color: var(--color-text-faint);
    font-size: 0.8125rem; /* 13px */
    line-height: 1.6;
  }

  .transfer-form {
    display: flex;
    flex-direction: column;
    gap: 0.5rem;
  }

  .control-row {
    display: flex;
    flex-wrap: wrap;
    align-items: center;
    gap: 0.5rem; /* 8px, mirrors WorkspaceSection's/AdminsSection's control row gap */
  }

  .text-input {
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

  .text-input:focus-visible {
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
</style>
