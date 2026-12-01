/**
 * Workspace & team administration page store (feature 008-workspace-team-admin, T024):
 * `AdminContext` — a per-page runes-class instance (`new AdminContext()`, e.g. from
 * `AdminPage.svelte`, T029), NOT a module-scope singleton (unlike `$lib/shell`'s `shell` or
 * `$lib/config`'s `config` — mirrors `src/lib/library/context.svelte.ts`'s `LibraryContext`
 * instead: one instance per route mount, no `setContext`/`getContext`).
 *
 * Normative sources: data-model.md "State & transitions" (`loading -> ready (teams, isPrimary
 * first) | error(truthful message + retry)`; "Member lists load per team on expand ... and are
 * cached per page visit until a mutation refetches them (D-009)"; "Membership lifecycle"
 * cascades) and "Internal model" (`AdminTeam`/`AdminTeamMember`); research.md D-009 (every
 * mutation is followed by a server refetch of the affected list(s); Everyone-removal ALSO
 * refetches `GET /teams`; mutating controls disable per-row/per-form, never a global spinner),
 * D-003 (role change = members re-POST with the flipped `editor` flag, then refetch — no
 * dedicated role-change wire operation), D-010 (errors surface truthfully on the owning
 * form/row, never a page-wide crash); contracts/admin-page.md (the role matrix + page states;
 * "Each row: expand/collapse (one expanded at a time)"; Teams > Create: "on success the new
 * team appears and expands").
 *
 * SCOPE: T024 (US1) delivered teams + team members — `.load()`, per-team member expand/cache,
 * team create/rename/delete, member add/role-change/remove, including the FR-018/FR-019
 * Everyone cascade. T036 (US2) EXTENDED the same class with the workspace settings surface:
 * `.languageState` (content-language display — decisions-log.md D-013: the READ reuses
 * `$lib/config`'s `fetchWorkspaceSettings`, never reimplemented here), `.saveContentLanguage()`
 * (research.md D-005's GET→PUT retry-once dance, delegated whole to `./api.ts`; decisions-log.md
 * D-016 item 2's raw `TypeError` never escapes), and `.renameWorkspace()` (research.md D-006/
 * D-009's "rename -> re-read the workspace detail" shell refresh — the ONE place this store
 * imports `$lib/shell`/`$lib/shell/api`, narrowly, for that seam alone). T045 (US3, this
 * revision) FURTHER EXTENDS the class with admins (secondary owners) + ownership transfer:
 * `.adminsState` (research.md D-002; populated role-agnostically, mirroring `.languageState`'s
 * own precedent), `.addAdmin()`/`.removeAdmin()` (D-009 refetch discipline; decisions-log.md
 * D-022's shared `status === 400 || status === 404` "user not found" predicate — live-verified
 * 2026-07-13: staging's `transfer-ownership` answers an undocumented 404 for the identical
 * not-found input where `secondary-owners` correctly answers the documented 400), and
 * `.transferOwnership()` (research.md D-006 "submit directly, re-derive everything from the
 * backend" — REUSING `.renameWorkspace()`'s own shell-refresh mechanism via a shared private
 * `#refreshShellAfterOwnerChange()` helper, plus a SEPARATE `.adminsState` refetch of its own,
 * since a transfer can change who appears in the admin list). Role-based control gating
 * (owner/admin vs. editor) and the editor self-guard (FR-020) remain UI-level concerns for
 * `TeamsSection`/`TeamMembers` (T027/T028), `WorkspaceSection` (T037), and now
 * `AdminsSection`/`OwnershipSection` (T046/T047) — this store imports `$lib/shell` ONLY for the
 * narrow rename/transfer shell-refresh seam, never for role gating.
 *
 * FR-018/FR-019 REFETCH + CROSS-CACHE INVALIDATION CONTRACT (the load-bearing cascade this store
 * enforces — see {@link AdminContext.removeTeamMember} and {@link AdminContext.addTeamMember}):
 * adding a member to any team also adds them to the primary `Everyone` team server-side (FR-018);
 * removing a member from `Everyone` removes them from the workspace entirely, i.e. from every
 * team (FR-019). This store never computes either cascade locally — per D-009 it always re-reads
 * the MUTATED team's own list from the server instead of patching it in place. But `GET /teams`
 * carries NO membership at all, so it can never refresh any OTHER team's already-cached `ready`
 * `membersFor` entry — the only truthful move for those is to invalidate them back to
 * `{status:'unloaded'}` so a later {@link AdminContext.expandTeam} of that team fetches fresh,
 * rather than leaving a stale roster rendering as trustworthy (a reviewer-caught Principle II
 * gap). Concretely: a regular-team member mutation refetches ONLY that team's member list; a
 * removal on the `isPrimary` team ALSO refetches `.state.teams` AND invalidates every OTHER
 * cached team's member list (FR-019: gone from every team); an add on a REGULAR team ALSO
 * invalidates the `isPrimary` team's cached member list, if cached (FR-018: added to `Everyone`
 * too). Either way, the team actually mutated keeps its own freshly-refetched entry untouched —
 * only OTHER teams' caches are invalidated, and only entries that were actually cached in the
 * first place (an un-cached team is already `unloaded` via the {@link membersFor} fallback).
 *
 * Every mutation: clears its own error bucket at the START (before the request), sets its
 * pending flag SYNCHRONOUSLY (before the first `await`, so a caller that doesn't await the
 * returned promise still observes the pending state), refetches the affected list(s) on
 * success, sets a truthful failure message on the owning bucket otherwise, and resets pending
 * in a `finally` block. `.state.status` NEVER flips back to `'loading'` for a mutation refetch
 * (an already-rendered page stays rendered) — mirrors `LibraryContext`'s non-disruptive
 * `#refetchDocuments`/`#refetchFolders`. A `SessionExpiredError` (`$lib/auth`) from ANY fetch —
 * `.load()` or a mutation — PROPAGATES UNCHANGED (the auth redirect has already fired, the page
 * is being left) rather than becoming an `error`/row-error state, mirroring every other
 * api-consuming store in this codebase.
 *
 * Mirrors the runes-class idiom in `src/lib/config/context/index.svelte.ts` and
 * `src/lib/library/context.svelte.ts`: plain class fields assigned via `$state`, private `#`
 * fields for internal bookkeeping, a monotonic per-instance sequence guarding `.load()`'s
 * result against a stale/superseded resolve.
 *
 * NOT a leaf module: imports `./api` (network) directly — NOT the `$lib/admin` barrel — for
 * every team/member/settings/rename/admin/transfer fetcher this store drives its mutations
 * through (mirrors `LibraryContext`'s own `./api` import and its `createFolder as
 * apiCreateFolder` aliasing idiom, used here to avoid shadowing this class's identically-named
 * methods). T036 (US2) added four further narrowly-scoped non-leaf imports: `$lib/config`'s
 * `fetchWorkspaceSettings` (decisions-log.md D-013 — the settings READ, reused unchanged) and
 * `$lib/shell`'s `activateWorkspace` + `$lib/shell/api`'s `getWorkspaceDetail`/`getWorkspaces`
 * (the shell-refresh seam — see {@link AdminContext.#refreshShellAfterOwnerChange}'s own TSDoc
 * for the deep-import rationale, including the reviewer's FR-002 fix requiring the fresh
 * workspace LIST too, not just the renamed workspace's own detail). T045 (US3) introduces NO
 * further non-leaf imports: `.transferOwnership()` reuses that SAME seam (via the shared private
 * helper) rather than opening a new one.
 */

import { SessionExpiredError } from '$lib/auth';
import { config, fetchWorkspaceSettings, parse, validate } from '$lib/config';
import type { WorkspaceSettingsResult } from '$lib/config';
import { activateWorkspace, shell } from '$lib/shell';
import { getWorkspaceDetail, getWorkspaces } from '$lib/shell/api';
import { getWorkspaceTemplate } from '$lib/workspace-templates';

import {
  addSecondaryOwner as apiAddSecondaryOwner,
  addTeamMember as apiAddTeamMember,
  AdminApiError,
  createTeam as apiCreateTeam,
  deleteTeam as apiDeleteTeam,
  getSecondaryOwners as apiGetSecondaryOwners,
  getSettingsDocument,
  getTeamMembers as apiGetTeamMembers,
  getTeams as apiGetTeams,
  isSettingsConflict,
  removeSecondaryOwner as apiRemoveSecondaryOwner,
  removeTeamMember as apiRemoveTeamMember,
  renameTeam as apiRenameTeam,
  renameWorkspace as apiRenameWorkspace,
  saveContentLanguage as apiSaveContentLanguage,
  transferOwnership as apiTransferOwnership,
  writeSettingsDocument
} from './api';
import { extractKbLanguage } from './kb-language';
import type {
  AdminTeam,
  AdminTeamMember,
  AdminUser,
  KbLanguage
} from './types';

/**
 * `AdminContext.state`'s discriminated union (data-model.md "State & transitions"). `loading`
 * is also the value before `.load()` is ever called.
 */
export type AdminState =
  | { status: 'loading' }
  | {
      status: 'error';
      /** A truthful, non-empty message (D-010) — the underlying error's `message`, never a
       *  generic placeholder. */
      message: string;
      /** Re-issues the SAME `.load()` call (same `workspaceId`) that produced this error.
       *  Declared `() => void` (callers don't have to await it) but actually returns the
       *  reload's promise — assignable; callers MAY await it (mirrors `LibraryState`). */
      retry: () => void;
    }
  | {
      status: 'ready';
      /** `getTeams()`'s result with the `isPrimary` entry moved first, the rest kept in their
       *  original relative (backend) order. */
      teams: AdminTeam[];
    };

/**
 * The per-team member-list cache entry {@link AdminContext.membersFor} returns (data-model.md
 * "Member lists load per team on expand ... and are cached per page visit until a mutation
 * refetches them", D-009). `unloaded` is the value before a team has ever been expanded; an
 * `error` entry is NOT treated as cached — the next {@link AdminContext.expandTeam} call for
 * that team retries the fetch.
 */
export type AdminTeamMembersState =
  | { status: 'unloaded' }
  | { status: 'loading' }
  | { status: 'ready'; members: AdminTeamMember[] }
  | { status: 'error'; message: string };

/**
 * `AdminContext.languageState`'s discriminated union (US2, FR-003; research.md D-005) — the
 * workspace's content-language selector state for display. `loading` is also the value before
 * `.load()` ever resolves, and again at the very start of every `.load()`/`retry()` call (the
 * same synchronous prefix as {@link AdminState}). `unavailable` collapses TWO distinct causes
 * the control doesn't need to tell apart (it disables identically either way): a settings-read
 * failure (`$lib/config`'s `fetchWorkspaceSettings` resolving `{ok:false}`) OR a well-formed read
 * whose document has no usable `kbLanguage` (`./kb-language.ts`'s `extractKbLanguage` returning
 * `null`).
 */
export type AdminLanguageState =
  | { status: 'loading' }
  | { status: 'ready'; kbLanguage: KbLanguage }
  | { status: 'unavailable' };

/**
 * `AdminContext.adminsState`'s discriminated union (US3, FR-006/FR-007; research.md D-002) — the
 * workspace admin (secondary-owners) list's state. `loading` is also the value before `.load()`
 * ever resolves, and again at the very start of every `.load()`/`retry()` call (the same
 * synchronous prefix as {@link AdminState}/{@link AdminLanguageState}). Unlike {@link AdminState}'s
 * `error` variant, this carries no `retry` field — the only way to retry is a fresh `.load()`,
 * since the list is loaded unconditionally of role in the first place (mirrors
 * {@link AdminLanguageState}'s own role-agnostic precedent: an editor's 403 lands here truthfully
 * and is simply never rendered, since `AdminsSection` — owner/admin only per contracts/
 * admin-page.md's role matrix — is the only consumer).
 */
export type AdminAdminsState =
  | { status: 'loading' }
  | { status: 'ready'; admins: AdminUser[] }
  | { status: 'error'; message: string };

/** Shared value for an un-expanded team — avoids allocating a fresh object on every
 *  {@link AdminContext.membersFor} call that misses the cache. */
const UNLOADED_MEMBERS: AdminTeamMembersState = { status: 'unloaded' };

/** Truthful failure message for any thrown value (D-010) — the `Error`/`AdminApiError`
 *  message when there is one, else the value's string form. Never a generic placeholder. */
function toErrorMessage(err: unknown): string {
  return err instanceof Error ? err.message : String(err);
}

/** `getTeams()`'s result with the `isPrimary` (`Everyone`) team moved first, the rest kept in
 *  their original relative order (data-model.md "State & transitions"; research.md D-004). A
 *  plain two-pass filter preserves backend order within each partition. */
function orderTeams(teams: AdminTeam[]): AdminTeam[] {
  return [
    ...teams.filter((team) => team.isPrimary),
    ...teams.filter((team) => !team.isPrimary)
  ];
}

/** Classifies a `fetchWorkspaceSettings` result into {@link AdminLanguageState} — shared by
 *  {@link AdminContext.load} (via `#loadLanguageState`) and
 *  {@link AdminContext.saveContentLanguage}'s post-save refetch, so both go through the IDENTICAL
 *  ready/unavailable rule (research.md D-005). */
function toLanguageState(result: WorkspaceSettingsResult): AdminLanguageState {
  if (!result.ok) {
    return { status: 'unavailable' };
  }

  const kbLanguage = extractKbLanguage(result.body);

  return kbLanguage === null
    ? { status: 'unavailable' }
    : { status: 'ready', kbLanguage };
}

function asSettingsObject(value: unknown): Record<string, unknown> | null {
  return value && typeof value === 'object' && !Array.isArray(value)
    ? (value as Record<string, unknown>)
    : null;
}

type WorkspaceTemplateResult =
  | 'saved'
  | 'refresh-failed'
  | 'conflict'
  | 'incomplete'
  | 'invalid'
  | 'download-failed'
  | 'save-failed';

/** Whether `err` is an `AdminApiError` carrying one of the two "target user not found" statuses
 *  (400 or 404 — decisions-log.md D-022, live-verified 2026-07-13: staging's `transfer-ownership`
 *  operation answers an UNDOCUMENTED 404 for the identical not-found input where the sibling
 *  `secondary-owners` add operation correctly answers the documented 400) — the shared
 *  discriminator behind {@link AdminContext.addAdmin} and {@link AdminContext.transferOwnership}
 *  (FR-006). A single predicate accepting BOTH statuses keeps the two mutations' "user not
 *  found" handling identical regardless of which operation actually raised the error. */
function isUserNotFoundError(err: unknown): boolean {
  return (
    err instanceof AdminApiError && (err.status === 400 || err.status === 404)
  );
}

/** Composite key for the per-`(teamId, email)` member-row pending/error buckets. `JSON.stringify`
 *  of the `[teamId, email]` pair round-trips unambiguously for any string content (unlike a
 *  fixed-delimiter join, which would need an assumption about which characters can't appear in
 *  either part), so this can never collide across teams/emails. */
function memberKey(teamId: string, email: string): string {
  return JSON.stringify([teamId, email]);
}

/**
 * The workspace & team administration page store — one instance per `…/settings/workspace`
 * mount. See the module header for the full state machine, the D-009 refetch discipline, and
 * the FR-018/FR-019 cascade contract.
 */
export class AdminContext {
  /** {@link AdminState}. Starts `{ status: 'loading' }` even before `.load()` is ever
   *  called. */
  state = $state<AdminState>({ status: 'loading' });

  /** {@link AdminLanguageState} (US2, FR-003) — the content-language selector's state. Starts
   *  `{status:'loading'}` even before `.load()` is ever called; reset to `loading` synchronously
   *  at the very start of every {@link load} call (same synchronous prefix as {@link state}),
   *  then populated SEQUENTIALLY once `getTeams` has succeeded — see {@link load}'s own TSDoc.
   *  Role-agnostic: populated regardless of the caller's role, mirroring {@link load}'s existing
   *  single-`workspaceId`-parameter surface. */
  languageState = $state<AdminLanguageState>({ status: 'loading' });

  /** {@link AdminAdminsState} (US3, FR-007) — the workspace admin (secondary-owners) list's
   *  state. Starts `{status:'loading'}` even before `.load()` is ever called; reset to `loading`
   *  synchronously at the very start of every {@link load} call (same synchronous prefix as
   *  {@link state}/{@link languageState}), then populated SEQUENTIALLY once `getTeams` has
   *  succeeded AND {@link languageState}'s own settings-load step has settled — see {@link load}'s
   *  own TSDoc. Role-agnostic, mirroring {@link languageState}'s identical precedent. */
  adminsState = $state<AdminAdminsState>({ status: 'loading' });

  /** The one currently expanded team (contracts/admin-page.md "one expanded at a time"),
   *  `null` initially. Set by {@link expandTeam}; cleared by {@link collapseTeam}. */
  expandedTeamId = $state<string | null>(null);

  /** Per-team member cache, keyed by team id — backs {@link membersFor}. Entries persist across
   *  an {@link expandTeam}/{@link collapseTeam} cycle (D-009 "cached per page visit"); replaced
   *  wholesale (never merged) by every fetch/refetch. */
  #members = $state<Record<string, AdminTeamMembersState>>({});

  /** The create-team FORM's pending/error (there is no existing row yet, so this isn't a
   *  per-team bucket). See {@link createTeam}. */
  createTeamPending = $state(false);
  createTeamError = $state<string | null>(null);

  /** Per-team-row pending/error, SHARED by {@link renameTeam} and {@link deleteTeam} (mutually
   *  exclusive actions on the same row) — independent per team id. Back
   *  {@link isTeamRowPending}/{@link teamRowErrorFor}. */
  #teamRowPending = $state<Record<string, boolean>>({});
  #teamRowErrors = $state<Record<string, string | null>>({});

  /** Per-team add-member FORM pending/error — independent per team id (a different team's add
   *  form is unaffected). Back {@link isAddMemberPending}/{@link addMemberErrorFor}. */
  #addMemberPending = $state<Record<string, boolean>>({});
  #addMemberErrors = $state<Record<string, string | null>>({});

  /** Per-`(teamId, email)` member-row pending/error, SHARED by {@link changeMemberRole} and
   *  {@link removeTeamMember} (mutually exclusive actions on the same row) — keyed via
   *  {@link memberKey}; independent per row, including two different rows in the SAME team.
   *  Back {@link isMemberRowPending}/{@link memberRowErrorFor}. */
  #memberRowPending = $state<Record<string, boolean>>({});
  #memberRowErrors = $state<Record<string, string | null>>({});

  /** The content-language settings FORM's pending/error/conflict (US2). See
   *  {@link saveContentLanguage}. `saveLanguageConflict` is a SEPARATE discriminator from
   *  `saveLanguageError` (which always carries the truthful underlying message in both the
   *  conflict and non-conflict case) — a component branches on this flag alone for the
   *  `wsadmin_error_settings_conflict` mapping, never by string-matching the error message. */
  saveLanguagePending = $state(false);
  saveLanguageError = $state<string | null>(null);
  saveLanguageConflict = $state(false);

  /** The workspace-rename FORM's pending/error (US2). See {@link renameWorkspace}. */
  renamePending = $state(false);
  renameError = $state<string | null>(null);
  renameSyncFailed = $state(false);
  templatePending = $state(false);

  get settingsPending(): boolean {
    return (
      this.renamePending || this.saveLanguagePending || this.templatePending
    );
  }

  /** The add-admin FORM's pending/error/user-not-found (US3). A SINGLE bucket — mirrors
   *  {@link createTeamPending}/{@link createTeamError} (there is no existing row for an add
   *  form). See {@link addAdmin}. */
  addAdminPending = $state(false);
  addAdminError = $state<string | null>(null);
  addAdminUserNotFound = $state(false);

  /** Per-admin-row pending/error, keyed by EMAIL ALONE (there is no team dimension on this
   *  list, unlike {@link memberKey}'s composite key) — backs {@link removeAdmin}, the only row
   *  mutation on this list. Back {@link isAdminRowPending}/{@link adminRowErrorFor}. */
  #adminRowPending = $state<Record<string, boolean>>({});
  #adminRowErrors = $state<Record<string, string | null>>({});

  /** The ownership-transfer FORM's pending/error/user-not-found (US3). See
   *  {@link transferOwnership}. */
  transferPending = $state(false);
  transferError = $state<string | null>(null);
  transferUserNotFound = $state(false);

  /** Monotonic per-instance call sequence — guards {@link load} (including a `retry()`) against
   *  a stale/superseded call's late settle clobbering a newer result. Mirrors
   *  `LibraryContext`'s/`$lib/config`'s `#seq`/`activationSeq` idiom. Plain field, not reactive
   *  state: never read by a consumer, only compared internally. */
  #seq = 0;

  /** The `workspaceId` most recently passed to {@link load} — remembered so every mutation
   *  method (none of which take a `workspaceId` parameter in the pinned surface) can issue its
   *  request/refetch without the caller re-threading it through every action. `null` before the
   *  first `load()` call (defensive; every mutation method no-ops in that state — unreachable
   *  in practice, since none of their affordances render before `.state` is `ready`). */
  #workspaceId: string | null = null;

  /**
   * Loads (or reloads) the page for `workspaceId`: sets `.state`, `.languageState`, AND
   * `.adminsState` to `loading` synchronously, then calls `getTeams(workspaceId)` and resolves
   * `.state` to `ready` with the teams reordered (`isPrimary` first, {@link orderTeams}) or to
   * `error` with a truthful message and a `retry()` that re-invokes this same call.
   * `.expandedTeamId` and the member cache are left untouched (D-009 "cached per page visit" — a
   * `retry()` after a transient failure has nothing cached yet to disturb).
   *
   * Once (and only once) `.state` resolves `ready`, this SEQUENTIALLY populates `.languageState`
   * via {@link #loadLanguageState} (US2, FR-003), THEN — only after THAT step has settled —
   * `.adminsState` via {@link #loadAdminsState} (US3, FR-007; research.md D-002). Either the
   * settings-load or the admins-load failing never affects `.state`/`teams`, only its own field;
   * conversely, if `getTeams` itself fails, NEITHER `.languageState` NOR `.adminsState` is ever
   * touched — both stay on the `loading` value this method just set at its own start (nothing
   * would render either while `.state` is `error`).
   *
   * A `SessionExpiredError` from `getTeams` or from {@link #loadAdminsState}'s own read
   * PROPAGATES UNCHANGED (the page is being left) rather than becoming an `error`/stuck-`loading`
   * state (`#loadLanguageState`'s underlying `fetchWorkspaceSettings` never itself throws — see
   * that method's own TSDoc).
   */
  async load(workspaceId: string): Promise<void> {
    const seq = ++this.#seq;
    if (this.#workspaceId !== workspaceId) this.renameSyncFailed = false;
    this.#workspaceId = workspaceId;
    this.state = { status: 'loading' };
    this.languageState = { status: 'loading' };
    this.adminsState = { status: 'loading' };

    let teams: AdminTeam[];
    try {
      teams = await apiGetTeams(workspaceId);
    } catch (err) {
      if (err instanceof SessionExpiredError) {
        throw err;
      }

      if (seq !== this.#seq) {
        return; // superseded by a newer load()/retry() while the fetch was in flight
      }

      this.state = {
        status: 'error',
        message: toErrorMessage(err),
        retry: () => this.load(workspaceId)
      };
      return;
    }

    if (seq !== this.#seq) {
      return; // superseded by a newer load()/retry() while the fetch was in flight
    }

    this.state = { status: 'ready', teams: orderTeams(teams) };

    await this.#loadLanguageState(workspaceId, seq);
    await this.#loadAdminsState(workspaceId, seq);
  }

  /** {@link load}'s settings-load step (US2, FR-003) — called ONLY once `getTeams` has already
   *  resolved successfully, guarded by the SAME captured `seq` {@link load} itself uses (a
   *  superseded `load()`/`retry()`'s late settle is discarded here too, not just for `.state`).
   *  Delegates the read to `$lib/config`'s `fetchWorkspaceSettings` (decisions-log.md D-013 —
   *  reused unchanged, never reimplemented here) and classifies the result via the shared
   *  {@link toLanguageState}. Needs no try/catch of its own: `fetchWorkspaceSettings` never
   *  throws (its own documented contract) — every failure it can hit is already folded into its
   *  `{ok:false}` return value. */
  async #loadLanguageState(workspaceId: string, seq: number): Promise<void> {
    const result = await fetchWorkspaceSettings(workspaceId);

    if (seq !== this.#seq) {
      return; // superseded by a newer load()/retry() while the fetch was in flight
    }

    this.languageState = toLanguageState(result);
  }

  /** {@link load}'s admins-load step (US3, FR-007; research.md D-002) — called ONLY once
   *  `getTeams` has already resolved successfully AND {@link #loadLanguageState} has itself
   *  settled, guarded by the SAME captured `seq` {@link load} itself uses (a superseded
   *  `load()`/`retry()`'s late settle is discarded here too, not just for `.state`/
   *  `.languageState`). Delegates the read to `./api.ts`'s `getSecondaryOwners`, role-agnostically
   *  (mirrors {@link #loadLanguageState}'s identical precedent) — an editor's 403 lands as a
   *  truthful `{status:'error'}` rather than crashing the page. A `SessionExpiredError`
   *  PROPAGATES UNCHANGED, same as every other fetch in this store. */
  async #loadAdminsState(workspaceId: string, seq: number): Promise<void> {
    let admins: AdminUser[];
    try {
      admins = await apiGetSecondaryOwners(workspaceId);
    } catch (err) {
      if (err instanceof SessionExpiredError) {
        throw err;
      }

      if (seq !== this.#seq) {
        return; // superseded by a newer load()/retry() while the fetch was in flight
      }

      this.adminsState = { status: 'error', message: toErrorMessage(err) };
      return;
    }

    if (seq !== this.#seq) {
      return; // superseded by a newer load()/retry() while the fetch was in flight
    }

    this.adminsState = { status: 'ready', admins };
  }

  /**
   * Sets `.expandedTeamId = teamId` (implicitly collapsing whichever team was previously
   * expanded — there is no separate "collapse the old one" step; {@link collapseTeam} is only
   * for closing the currently expanded team with nothing taking its place). If that team's
   * member cache is `unloaded` or `error`, fetches `getTeamMembers(workspaceId, teamId)` and
   * populates the cache (`loading` is set SYNCHRONOUSLY first, so a caller that doesn't await
   * the returned promise still observes it); a cache entry that is already `ready` — OR already
   * `loading` from a still-in-flight call — is left as-is: no second fetch (D-009 "cached per
   * page visit").
   *
   * A `SessionExpiredError` from `getTeamMembers` PROPAGATES UNCHANGED.
   */
  async expandTeam(teamId: string): Promise<void> {
    this.expandedTeamId = teamId;

    const cached = this.membersFor(teamId);
    if (cached.status === 'ready' || cached.status === 'loading') {
      return;
    }

    const workspaceId = this.#workspaceId;
    if (workspaceId === null) {
      return; // defensive; unreachable in practice — see #workspaceId
    }

    this.#setMembers(teamId, { status: 'loading' });

    try {
      const members = await apiGetTeamMembers(workspaceId, teamId);
      this.#setMembers(teamId, { status: 'ready', members });
    } catch (err) {
      if (err instanceof SessionExpiredError) {
        throw err;
      }

      this.#setMembers(teamId, {
        status: 'error',
        message: toErrorMessage(err)
      });
    }
  }

  /** Sets `.expandedTeamId = null`; does NOT touch the member cache — a later {@link expandTeam}
   *  of the same team is served from cache, same as any other re-expand. */
  collapseTeam(): void {
    this.expandedTeamId = null;
  }

  /** `teamId`'s member-list cache entry ({@link AdminTeamMembersState}) — `{status:'unloaded'}`
   *  if that team has never been expanded. */
  membersFor(teamId: string): AdminTeamMembersState {
    return this.#members[teamId] ?? UNLOADED_MEMBERS;
  }

  /**
   * Creates a team (contracts/admin-page.md Teams > Create). Clears {@link createTeamError} and
   * sets {@link createTeamPending} synchronously; on success, refetches `.state.teams`
   * ({@link #refetchTeams}, D-009) AND expands the newly created team
   * ({@link expandTeam}`(created.id)`, "on success the new team appears and expands") — reusing
   * {@link expandTeam} also fetches its (empty) member list for free. On failure, sets
   * {@link createTeamError} to a truthful message (D-010) and leaves `.state`/`.expandedTeamId`
   * untouched — nothing is expanded for a create that never happened. {@link createTeamPending}
   * resets in a `finally` block either way. A `SessionExpiredError` propagates unchanged.
   */
  async createTeam(name: string): Promise<void> {
    const workspaceId = this.#workspaceId;
    if (workspaceId === null) {
      return; // defensive; unreachable in practice — see #workspaceId
    }

    this.createTeamError = null;
    this.createTeamPending = true;
    try {
      const created = await apiCreateTeam(workspaceId, name);
      await this.#refetchTeams();
      await this.expandTeam(created.id);
      this.createTeamError = null;
    } catch (err) {
      if (err instanceof SessionExpiredError) {
        throw err;
      }

      this.createTeamError = toErrorMessage(err);
    } finally {
      this.createTeamPending = false;
    }
  }

  /** Whether {@link renameTeam} or {@link deleteTeam} is in flight for `teamId` — SHARED
   *  bucket, independent per team. */
  isTeamRowPending(teamId: string): boolean {
    return this.#teamRowPending[teamId] ?? false;
  }

  /** The truthful failure message (D-010) from the last failed {@link renameTeam}/
   *  {@link deleteTeam} on `teamId`'s row, or `null` on success/never-attempted. */
  teamRowErrorFor(teamId: string): string | null {
    return this.#teamRowErrors[teamId] ?? null;
  }

  /**
   * Renames `teamId` (the caller is responsible for never offering this on the immutable
   * `isPrimary` team, FR-017 — this store does not itself guard it). Clears
   * {@link teamRowErrorFor}`(teamId)` and sets {@link isTeamRowPending}`(teamId)` synchronously;
   * on success, refetches `.state.teams` ({@link #refetchTeams}, D-009); on failure, sets a
   * truthful row error (D-010) and leaves `.state.teams` unchanged. Pending resets in `finally`.
   * A `SessionExpiredError` propagates unchanged.
   */
  async renameTeam(teamId: string, name: string): Promise<void> {
    const workspaceId = this.#workspaceId;
    if (workspaceId === null) {
      return;
    }

    this.#setTeamRowError(teamId, null);
    this.#setTeamRowPending(teamId, true);
    try {
      await apiRenameTeam(workspaceId, teamId, name);
      await this.#refetchTeams();
      this.#setTeamRowError(teamId, null);
    } catch (err) {
      if (err instanceof SessionExpiredError) {
        throw err;
      }

      this.#setTeamRowError(teamId, toErrorMessage(err));
    } finally {
      this.#setTeamRowPending(teamId, false);
    }
  }

  /**
   * Deletes `teamId`, behind the caller's confirm (research.md D-007; the caller is responsible
   * for never offering this on the immutable `isPrimary` team, FR-017). Same pending/error/
   * refetch discipline as {@link renameTeam}, sharing the same {@link isTeamRowPending}/
   * {@link teamRowErrorFor} bucket. A `SessionExpiredError` propagates unchanged.
   */
  async deleteTeam(teamId: string): Promise<void> {
    const workspaceId = this.#workspaceId;
    if (workspaceId === null) {
      return;
    }

    this.#setTeamRowError(teamId, null);
    this.#setTeamRowPending(teamId, true);
    try {
      await apiDeleteTeam(workspaceId, teamId);
      await this.#refetchTeams();
      this.#setTeamRowError(teamId, null);
    } catch (err) {
      if (err instanceof SessionExpiredError) {
        throw err;
      }

      this.#setTeamRowError(teamId, toErrorMessage(err));
    } finally {
      this.#setTeamRowPending(teamId, false);
    }
  }

  /** Whether {@link addTeamMember} is in flight for `teamId`'s add-member form. */
  isAddMemberPending(teamId: string): boolean {
    return this.#addMemberPending[teamId] ?? false;
  }

  /** The truthful failure message (D-010) from the last failed {@link addTeamMember} on
   *  `teamId`'s add form, or `null` on success/never-attempted. Distinct from
   *  {@link memberRowErrorFor} — this is the FORM's error, not any existing row's. */
  addMemberErrorFor(teamId: string): string | null {
    return this.#addMemberErrors[teamId] ?? null;
  }

  /**
   * Adds `email` (a plain address or a `*@domain` wildcard, research.md D-008 — validated by
   * the caller via `./wildcard.ts` BEFORE calling this, never here) to `teamId` with the given
   * `editor` role (FR-011–FR-016). Clears {@link addMemberErrorFor}`(teamId)` and sets
   * {@link isAddMemberPending}`(teamId)` synchronously; on success, refetches `teamId`'s member
   * list ({@link #refetchMembers}, D-009) — this alone never triggers the FR-018 cascade's
   * team-list refetch, since adding a member never changes which teams exist or their
   * `isPrimary` flag.
   *
   * **FR-018 cross-cache invalidation** (module header): when `teamId` is a REGULAR
   * (non-`isPrimary`) team, the add also adds `email` to the `isPrimary` `Everyone` team
   * server-side, so this ALSO invalidates Everyone's own cached member list back to
   * `{status:'unloaded'}` ({@link #invalidatePrimaryTeamMemberCache}) if it was cached — a later
   * {@link expandTeam} of Everyone then fetches fresh instead of rendering a roster that's
   * missing the new member. Adding directly TO the `isPrimary` team skips this — its own entry
   * already got the normal refetch above, and there is no OTHER team to invalidate.
   *
   * On failure, sets a truthful form error (D-010). Pending resets in `finally`. A
   * `SessionExpiredError` propagates unchanged.
   */
  async addTeamMember(
    teamId: string,
    email: string,
    editor: boolean
  ): Promise<void> {
    const workspaceId = this.#workspaceId;
    if (workspaceId === null) {
      return;
    }

    this.#setAddMemberError(teamId, null);
    this.#setAddMemberPending(teamId, true);
    try {
      await apiAddTeamMember(workspaceId, teamId, email, editor);
      await this.#refetchMembers(teamId);

      if (!this.#isPrimaryTeam(teamId)) {
        this.#invalidatePrimaryTeamMemberCache();
      }

      this.#setAddMemberError(teamId, null);
    } catch (err) {
      if (err instanceof SessionExpiredError) {
        throw err;
      }

      this.#setAddMemberError(teamId, toErrorMessage(err));
    } finally {
      this.#setAddMemberPending(teamId, false);
    }
  }

  /** Whether {@link changeMemberRole} or {@link removeTeamMember} is in flight for the
   *  `(teamId, email)` row — SHARED bucket (mutually exclusive row actions), independent per
   *  row, including two different rows in the SAME team. */
  isMemberRowPending(teamId: string, email: string): boolean {
    return this.#memberRowPending[memberKey(teamId, email)] ?? false;
  }

  /** The truthful failure message (D-010) from the last failed {@link changeMemberRole}/
   *  {@link removeTeamMember} on the `(teamId, email)` row, or `null` on success/
   *  never-attempted. Distinct from {@link addMemberErrorFor} — a role-change/remove failure on
   *  an existing row never touches the add form's error. */
  memberRowErrorFor(teamId: string, email: string): string | null {
    return this.#memberRowErrors[memberKey(teamId, email)] ?? null;
  }

  /**
   * Changes `email`'s role on `teamId` (FR-013) by re-issuing the SAME wire operation as
   * {@link addTeamMember} with the flipped `editor` flag (research.md D-003: there is no
   * dedicated role-change operation; the backend updates `isEditor` in place rather than
   * duplicating the row) — a DISTINCT store method with its OWN {@link isMemberRowPending}/
   * {@link memberRowErrorFor} bucket, since this acts on an EXISTING row, not the add form.
   * Clears the row error and sets the row pending synchronously; on success, refetches
   * `teamId`'s member list ({@link #refetchMembers}, D-009). On failure, sets a truthful row
   * error (D-010) — never touches {@link addMemberErrorFor}. Pending resets in `finally`. A
   * `SessionExpiredError` propagates unchanged.
   */
  async changeMemberRole(
    teamId: string,
    email: string,
    editor: boolean
  ): Promise<void> {
    const workspaceId = this.#workspaceId;
    if (workspaceId === null) {
      return;
    }

    this.#setMemberRowError(teamId, email, null);
    this.#setMemberRowPending(teamId, email, true);
    try {
      await apiAddTeamMember(workspaceId, teamId, email, editor);
      await this.#refetchMembers(teamId);
      this.#setMemberRowError(teamId, email, null);
    } catch (err) {
      if (err instanceof SessionExpiredError) {
        throw err;
      }

      this.#setMemberRowError(teamId, email, toErrorMessage(err));
    } finally {
      this.#setMemberRowPending(teamId, email, false);
    }
  }

  /**
   * Removes `email` from `teamId` (FR-011); behind the caller's confirmation when `teamId` is
   * the `isPrimary` team (research.md D-007) — an editor removing themselves is blocked
   * client-side (FR-020), never attempted here. Clears the row error and sets the row pending
   * synchronously (SHARED with {@link changeMemberRole}).
   *
   * **FR-018/FR-019 refetch + cross-cache invalidation contract** (module header; the
   * load-bearing cascade): on success, ALWAYS refetches `teamId`'s member list
   * ({@link #refetchMembers}, D-009); when `teamId` is the `isPrimary` `Everyone` team, the
   * removed person is gone from the workspace entirely (FR-019), so this ALSO refetches
   * `.state.teams` ({@link #refetchTeams}) — every OTHER team's membership may have just changed
   * server-side, and the only truthful way to observe THAT team's own row/count is a fresh
   * `GET /teams` (this store never infers it locally). But `GET /teams` carries no membership at
   * all, so it can never refresh any OTHER team's already-cached (`ready`) `membersFor` entry —
   * those are invalidated back to `{status:'unloaded'}` instead
   * ({@link #invalidateOtherTeamMemberCaches}), so a later {@link expandTeam} of that team
   * fetches fresh rather than rendering a stale roster that still includes the removed person. A
   * regular (non-primary) team removal refetches ONLY that team's members and invalidates
   * nothing else — removing someone from one team never touches their `Everyone` membership
   * (FR-018's cascade runs the other direction, on ADD).
   *
   * On failure, sets a truthful row error (D-010) and attempts no refetch at all. Pending
   * resets in `finally`. A `SessionExpiredError` propagates unchanged.
   */
  async removeTeamMember(teamId: string, email: string): Promise<void> {
    const workspaceId = this.#workspaceId;
    if (workspaceId === null) {
      return;
    }

    this.#setMemberRowError(teamId, email, null);
    this.#setMemberRowPending(teamId, email, true);
    try {
      await apiRemoveTeamMember(workspaceId, teamId, email);
      await this.#refetchMembers(teamId);

      if (this.#isPrimaryTeam(teamId)) {
        await this.#refetchTeams();
        this.#invalidateOtherTeamMemberCaches(teamId);
      }

      this.#setMemberRowError(teamId, email, null);
    } catch (err) {
      if (err instanceof SessionExpiredError) {
        throw err;
      }

      this.#setMemberRowError(teamId, email, toErrorMessage(err));
    } finally {
      this.#setMemberRowPending(teamId, email, false);
    }
  }

  /**
   * Saves the workspace's content-language selection (US2, FR-003; research.md D-005) by
   * delegating the WHOLE GET→apply→PUT retry-once dance to `./api.ts`'s OWN
   * `saveContentLanguage` — this method never re-implements that transport logic, only
   * classifies the settled outcome. Clears {@link saveLanguageError}/{@link saveLanguageConflict}
   * and sets {@link saveLanguagePending} synchronously.
   *
   * On success: refetches the settings document through the SAME `$lib/config`
   * `fetchWorkspaceSettings` {@link load} uses and updates {@link languageState} from it via the
   * shared {@link toLanguageState} classifier — WITHOUT a transient `loading` flash (D-009,
   * mirrors {@link #refetchTeams}/{@link #refetchMembers}: the control is already rendered,
   * disabled via its own pending flag, not a first-fetch).
   *
   * On failure: a POST-RETRY `AdminApiError` whose `status` is 409 or 412
   * ({@link isSettingsConflict}) sets {@link saveLanguageConflict}` = true`; ANY other failure —
   * a different-status `AdminApiError`, OR (decisions-log.md D-016 item 2) an untyped `TypeError`
   * thrown by `applyKbLanguageDefault` when a concurrent edit strips `kbLanguage` between the
   * retry's re-GET and re-apply — sets {@link saveLanguageConflict}` = false`. EITHER way
   * {@link saveLanguageError} becomes a truthful message (D-010) and the returned promise
   * RESOLVES — it never rejects/throws, including for the raw `TypeError` case.
   * {@link languageState} is left COMPLETELY UNTOUCHED on any failure (the selector keeps the
   * last-saved value). {@link saveLanguagePending} resets in `finally`. A `SessionExpiredError`
   * propagates unchanged, mirroring every other mutation in this file.
   */
  async saveContentLanguage(language: string): Promise<void> {
    const workspaceId = this.#workspaceId;
    if (workspaceId === null || this.settingsPending) {
      return;
    }

    this.saveLanguageError = null;
    this.saveLanguageConflict = false;
    this.saveLanguagePending = true;
    try {
      await apiSaveContentLanguage(workspaceId, language);

      const result = await fetchWorkspaceSettings(workspaceId);
      this.languageState = toLanguageState(result);

      this.saveLanguageError = null;
      this.saveLanguageConflict = false;
    } catch (err) {
      if (err instanceof SessionExpiredError) {
        throw err;
      }

      this.saveLanguageConflict = isSettingsConflict(err);
      this.saveLanguageError = toErrorMessage(err);
    } finally {
      this.saveLanguagePending = false;
    }
  }

  /**
   * Renames the workspace (US2, FR-002; owner-only server-side — a non-owner caller gets a 403 →
   * `AdminApiError`, surfaced like any other mutation failure here) by delegating to `./api.ts`'s
   * `renameWorkspace`. Client-side name-length/empty validation is the CALLER's job
   * (`WorkspaceSection`, T037) — mirrors how `./wildcard.ts`'s add-member validation happens in
   * the caller, never in this store. Clears {@link renameError} and sets {@link renamePending}
   * synchronously.
   *
   * On success, refreshes the shell via the SHARED {@link #refreshShellAfterOwnerChange} helper
   * (research.md D-006/D-009 "workspace rename -> re-read the workspace detail"; reviewer
   * should-fix FR-002 — see that helper's own TSDoc for the full mechanism, including the
   * `getWorkspaces()` best-effort-fallback/`SessionExpiredError` nuances and the `null`-detail
   * skip). {@link transferOwnership} (US3) reuses the IDENTICAL helper, since a transfer needs
   * the exact same "re-read detail + list, reactivate" shape (research.md D-006).
   *
   * On a RENAME failure (the api call itself, not the refresh), sets a truthful
   * {@link renameError} (D-010) and never attempts any part of the shell refresh — mirrors "no
   * refetch after a failed mutation" throughout this file. {@link renamePending} resets in
   * `finally`. A `SessionExpiredError` from `apiRenameWorkspace` or from within
   * {@link #refreshShellAfterOwnerChange} propagates unchanged.
   */
  async renameWorkspace(name: string): Promise<void> {
    const workspaceId = this.#workspaceId;
    if (workspaceId === null || this.settingsPending) {
      return;
    }

    this.renameError = null;
    this.renameSyncFailed = false;
    this.renamePending = true;
    try {
      await apiRenameWorkspace(workspaceId, name);
      const current = shell.current;
      if (current?.workspace.id === workspaceId) {
        shell.current = {
          ...current,
          workspace: { ...current.workspace, name }
        };
        shell.workspaces = shell.workspaces.map((workspace) =>
          workspace.id === workspaceId ? { ...workspace, name } : workspace
        );
      }
      await this.#synchronizeName(workspaceId);
      if (this.#workspaceId === workspaceId) {
        await this.#refreshShellAfterOwnerChange().catch((error: unknown) => {
          if (error instanceof SessionExpiredError) throw error;
        });
      }
    } catch (err) {
      if (err instanceof SessionExpiredError) {
        throw err;
      }

      this.renameError = toErrorMessage(err);
    } finally {
      this.renamePending = false;
    }
  }

  async retryWorkspaceNameSync(): Promise<void> {
    const workspaceId = this.#workspaceId;
    if (!workspaceId || !this.renameSyncFailed || this.settingsPending) return;
    this.renamePending = true;
    try {
      await this.#synchronizeName(workspaceId);
      if (
        !this.renameSyncFailed &&
        shell.current?.workspace.id === workspaceId
      ) {
        await this.#refreshShellAfterOwnerChange().catch((error: unknown) => {
          if (error instanceof SessionExpiredError) throw error;
        });
      }
    } finally {
      this.renamePending = false;
    }
  }

  async #synchronizeName(workspaceId: string): Promise<void> {
    try {
      await this.#writeCurrentWorkspaceName(workspaceId).catch(
        (error: unknown) => {
          if (!isSettingsConflict(error)) throw error;
          return this.#writeCurrentWorkspaceName(workspaceId);
        }
      );
      if (this.#workspaceId === workspaceId) this.renameSyncFailed = false;
    } catch (error) {
      if (this.#workspaceId === workspaceId) this.renameSyncFailed = true;
      if (error instanceof SessionExpiredError) throw error;
    }
  }

  async #writeCurrentWorkspaceName(workspaceId: string): Promise<void> {
    const { doc, etag } = await getSettingsDocument(workspaceId);
    const current = await getWorkspaceDetail(workspaceId, {
      cache: 'no-store'
    });
    const settings = asSettingsObject(doc);
    if (!settings || !current || current.role !== 'owner') {
      throw new Error(
        'Could not read the workspace settings and owner metadata.'
      );
    }
    if (settings.workspaceName !== current.workspace.name) {
      await writeSettingsDocument(
        workspaceId,
        { ...settings, workspaceName: current.workspace.name },
        etag
      );
    }
  }

  async applyWorkspaceTemplate(
    templateId: string
  ): Promise<WorkspaceTemplateResult> {
    const workspaceId = this.#workspaceId;
    const current = shell.current;
    if (
      !workspaceId ||
      this.settingsPending ||
      current?.workspace.id !== workspaceId ||
      (current.role !== 'owner' && current.role !== 'admin')
    )
      return 'save-failed';

    this.templatePending = true;
    try {
      const template = await getWorkspaceTemplate(templateId).catch(() => null);
      if (template === null) return 'download-failed';

      const { doc, etag } = await getSettingsDocument(workspaceId);
      const settings = asSettingsObject(doc);
      if (
        !settings ||
        typeof settings.workspaceName !== 'string' ||
        !settings.workspaceName.trim() ||
        typeof settings.companyName !== 'string' ||
        !settings.companyName.trim() ||
        !asSettingsObject(settings.interfaceLanguage) ||
        !asSettingsObject(settings.kbLanguage)
      )
        return 'incomplete';

      const source = asSettingsObject(template);
      if (!source) return 'invalid';
      const next = {
        ...source,
        workspaceName: settings.workspaceName,
        companyName: settings.companyName,
        interfaceLanguage: settings.interfaceLanguage,
        kbLanguage: settings.kbLanguage
      };
      const { document } = parse(next);
      if (!document || validate(document).length > 0) return 'invalid';

      try {
        await writeSettingsDocument(workspaceId, next, etag);
      } catch (error) {
        if (isSettingsConflict(error)) return 'conflict';
        throw error;
      }
      return (await this.#refreshWorkspaceConfiguration(workspaceId))
        ? 'saved'
        : 'refresh-failed';
    } catch (error) {
      if (error instanceof SessionExpiredError) throw error;
      return 'save-failed';
    } finally {
      this.templatePending = false;
    }
  }

  async retryWorkspaceConfiguration(): Promise<boolean> {
    const workspaceId = this.#workspaceId;
    if (!workspaceId || this.settingsPending) return false;
    this.templatePending = true;
    try {
      return await this.#refreshWorkspaceConfiguration(workspaceId);
    } finally {
      this.templatePending = false;
    }
  }

  async #refreshWorkspaceConfiguration(workspaceId: string): Promise<boolean> {
    const current = shell.current;
    if (current?.workspace.id !== workspaceId) return false;
    const [loaded, result] = await Promise.all([
      config.reload(current),
      fetchWorkspaceSettings(workspaceId)
    ]);
    if (this.#workspaceId !== workspaceId) return false;
    this.languageState = toLanguageState(result);
    return loaded && result.ok && result.provenance === 'live';
  }

  /**
   * Adds `email` as a workspace admin/secondary-owner (US3, FR-006/FR-007) by delegating to
   * `./api.ts`'s `addSecondaryOwner`. A SINGLE form bucket (no per-row map — there is no
   * existing row for an add form) — mirrors {@link createTeamPending}/{@link createTeamError}.
   * Clears {@link addAdminError}/{@link addAdminUserNotFound} and sets {@link addAdminPending}
   * synchronously.
   *
   * On success: refetches {@link adminsState} ({@link #refetchAdmins}, D-009) and clears the
   * error bucket again. On an `AdminApiError` for which {@link isUserNotFoundError} is true
   * (`status` 400 OR 404 — decisions-log.md D-022: staging's sibling `transfer-ownership`
   * operation answers an undocumented 404 for the identical not-found input where THIS operation
   * correctly answers the documented 400, so both statuses are treated as the SAME outcome), sets
   * {@link addAdminUserNotFound}` = true` with a truthful {@link addAdminError} (D-010, FR-006)
   * and attempts NO refetch — {@link adminsState} is left exactly as it was. Any OTHER failure
   * sets {@link addAdminUserNotFound}` = false` with a truthful {@link addAdminError}, same
   * "no refetch" rule. {@link addAdminPending} resets in `finally`. A `SessionExpiredError`
   * propagates unchanged.
   */
  async addAdmin(email: string): Promise<void> {
    const workspaceId = this.#workspaceId;
    if (workspaceId === null) {
      return;
    }

    this.addAdminError = null;
    this.addAdminUserNotFound = false;
    this.addAdminPending = true;
    try {
      await apiAddSecondaryOwner(workspaceId, email);
      await this.#refetchAdmins();

      this.addAdminError = null;
      this.addAdminUserNotFound = false;
    } catch (err) {
      if (err instanceof SessionExpiredError) {
        throw err;
      }

      this.addAdminUserNotFound = isUserNotFoundError(err);
      this.addAdminError = toErrorMessage(err);
    } finally {
      this.addAdminPending = false;
    }
  }

  /** Whether {@link removeAdmin} is in flight for `email`'s admin row — keyed by EMAIL ALONE
   *  (there is no team dimension on this list, unlike {@link isMemberRowPending}'s composite
   *  key) — independent per row. */
  isAdminRowPending(email: string): boolean {
    return this.#adminRowPending[email] ?? false;
  }

  /** The truthful failure message (D-010) from the last failed {@link removeAdmin} on `email`'s
   *  row, or `null` on success/never-attempted. */
  adminRowErrorFor(email: string): string | null {
    return this.#adminRowErrors[email] ?? null;
  }

  /**
   * Removes `email` from the admin list (US3, FR-007) by delegating to `./api.ts`'s
   * `removeSecondaryOwner`; issued IMMEDIATELY with no confirmation step of its own (the
   * CALLER/component decides whether to confirm — mirrors every other row mutation in this file,
   * e.g. {@link removeTeamMember}). Clears the row error and sets the row pending
   * synchronously. On success: refetches {@link adminsState} ({@link #refetchAdmins}, D-009). On
   * failure: sets a truthful row error (D-010) and attempts NO refetch at all. Pending resets in
   * `finally`. A `SessionExpiredError` propagates unchanged.
   */
  async removeAdmin(email: string): Promise<void> {
    const workspaceId = this.#workspaceId;
    if (workspaceId === null) {
      return;
    }

    this.#setAdminRowError(email, null);
    this.#setAdminRowPending(email, true);
    try {
      await apiRemoveSecondaryOwner(workspaceId, email);
      await this.#refetchAdmins();
      this.#setAdminRowError(email, null);
    } catch (err) {
      if (err instanceof SessionExpiredError) {
        throw err;
      }

      this.#setAdminRowError(email, toErrorMessage(err));
    } finally {
      this.#setAdminRowPending(email, false);
    }
  }

  /**
   * Transfers workspace ownership to `email` (US3, FR-005/FR-006; research.md D-006 "submit
   * directly, re-derive everything from the backend" — issued with no confirmation step of its
   * own, same as the rest of this store) by delegating to `./api.ts`'s `transferOwnership`.
   * Clears {@link transferError}/{@link transferUserNotFound} and sets {@link transferPending}
   * synchronously.
   *
   * On SUCCESS: refreshes the shell via the SAME SHARED {@link #refreshShellAfterOwnerChange}
   * helper {@link renameWorkspace} uses (research.md D-006/D-009's "re-read the detail... the
   * shell's role re-derivation drives what happens next" — the previous owner's new role may no
   * longer pass `canOpenWorkspaceAdmin`, which the NEXT navigation's guard picks up), AND
   * SEPARATELY refetches {@link adminsState} ({@link #refetchAdmins}, D-009) — the new owner may
   * now appear in (or the old one disappear from) the admin list. Both steps run only once the
   * transfer itself has already succeeded.
   *
   * On an `AdminApiError` for which {@link isUserNotFoundError} is true (`status` 400 OR 404 —
   * decisions-log.md D-022: live staging's `transfer-ownership` answers an undocumented 404 for
   * this exact case where the sibling `secondary-owners` add correctly answers the documented
   * 400), sets {@link transferUserNotFound}` = true` with a truthful {@link transferError}
   * (D-010, FR-006) and attempts NEITHER the shell refresh NOR the admins refetch — no state
   * change at all (data-model.md "State & transitions" > "Ownership transfer": "On 400 -> FR-006
   * error, no state change"). Any OTHER failure sets {@link transferUserNotFound}` = false` with
   * a truthful {@link transferError}, same "no state change" rule. {@link transferPending} resets
   * in `finally`. A `SessionExpiredError` from `apiTransferOwnership`, or from within
   * {@link #refreshShellAfterOwnerChange}, propagates unchanged.
   */
  async transferOwnership(email: string): Promise<void> {
    const workspaceId = this.#workspaceId;
    if (workspaceId === null) {
      return;
    }

    this.transferError = null;
    this.transferUserNotFound = false;
    this.transferPending = true;
    try {
      await apiTransferOwnership(workspaceId, email);
      await this.#refreshShellAfterOwnerChange();
      await this.#refetchAdmins();

      this.transferError = null;
      this.transferUserNotFound = false;
    } catch (err) {
      if (err instanceof SessionExpiredError) {
        throw err;
      }

      this.transferUserNotFound = isUserNotFoundError(err);
      this.transferError = toErrorMessage(err);
    } finally {
      this.transferPending = false;
    }
  }

  /** Re-reads `GET /teams` and replaces `.state.teams` with the reordered result
   *  ({@link orderTeams}) WITHOUT flipping `.status` back to `'loading'` (D-009) — every caller
   *  is a team mutation, reachable only once `.state` is already `ready`. No-op if `.load()`
   *  has never run ({@link #workspaceId} `null`; unreachable in practice). */
  async #refetchTeams(): Promise<void> {
    const workspaceId = this.#workspaceId;
    if (workspaceId === null) {
      return;
    }

    const teams = await apiGetTeams(workspaceId);
    this.state = { status: 'ready', teams: orderTeams(teams) };
  }

  /** Re-reads `teamId`'s member list and replaces its cache entry, WITHOUT first flipping it to
   *  `'loading'` — unlike {@link expandTeam}'s first-fetch, a mutation refetch happens while
   *  the row is already rendered and disabled via its own pending flag (research.md D-009
   *  "per-row/per-form pending state, not a global spinner"), so a transient loading
   *  placeholder would add nothing here. On failure, stores a truthful `error` entry
   *  (defensive — every caller only reaches this after its own mutation already SUCCEEDED, so a
   *  failure here means the follow-up GET itself failed). No-op if `.load()` has never run. A
   *  `SessionExpiredError` propagates unchanged. */
  async #refetchMembers(teamId: string): Promise<void> {
    const workspaceId = this.#workspaceId;
    if (workspaceId === null) {
      return;
    }

    try {
      const members = await apiGetTeamMembers(workspaceId, teamId);
      this.#setMembers(teamId, { status: 'ready', members });
    } catch (err) {
      if (err instanceof SessionExpiredError) {
        throw err;
      }

      this.#setMembers(teamId, {
        status: 'error',
        message: toErrorMessage(err)
      });
    }
  }

  /**
   * Shared shell-refresh mechanism behind BOTH {@link renameWorkspace} and
   * {@link transferOwnership} (research.md D-006/D-009 "re-read the workspace detail... the
   * shell's role re-derivation drives what happens next") — extracted here once both mutations
   * needed the IDENTICAL "re-read detail + list, reactivate" shape. Re-reads `GET /workspace/
   * {workspaceId}` via `$lib/shell/api`'s ALREADY-EXISTING `getWorkspaceDetail` — a deliberate,
   * narrow, documented exception to "features import only `$lib/shell`" (`$lib/shell/index.ts`'s
   * own header comment), justified the same way 003's own `w/[workspaceId]/+layout.ts` already
   * deep-imports this identical function: reusing the ONE existing canonical detail-read rather
   * than duplicating it inside `$lib/admin/api.ts` (which owns no workspace-read of its own).
   *
   * When that detail resolves non-null and `shell.user` is non-null, this ALSO re-reads the
   * accessible workspace LIST via `$lib/shell/api`'s `getWorkspaces()` — reactivating the shell
   * with a STALE `shell.workspaces` snapshot would leave the workspace-switcher flyout (which
   * renders directly from `shell.workspaces`) showing an out-of-date entry (FR-002 reviewer fix,
   * generalized to this shared helper). The fresh `{workspace, role}` detail and the fresh
   * `workspaces` list are then fed together through `$lib/shell`'s EXISTING `activateWorkspace` —
   * the ONLY sanctioned mutator of `shell.current`/`shell.workspaces` — paired with the CURRENT
   * `shell.user` (neither a rename nor a transfer changes the SIGNED-IN user's own identity).
   * This is a real network re-read, never a local patch.
   *
   * `getWorkspaces()`'s failure is handled asymmetrically from the rest of this store: a
   * `SessionExpiredError` still PROPAGATES UNCHANGED (the auth redirect has already fired, same as
   * every other fetch here), but ANY OTHER rejection (e.g. a transient `ShellApiError`) is caught
   * LOCALLY and falls back to the CURRENT `shell.workspaces` for the `activateWorkspace` call
   * instead — the triggering mutation already succeeded server-side by this point, so a
   * best-effort list-refetch hiccup alone must never be misreported as a mutation failure (the
   * caller's own error field is left untouched by this helper either way).
   *
   * A `null` detail (the triggering POST just succeeded, so this would be a rare transient hiccup
   * on the FOLLOW-UP read alone) skips the WHOLE shell refresh silently — neither
   * `getWorkspaces()` nor `activateWorkspace` is even attempted. `shell.user` being `null` skips
   * the refresh the same defensive way (unreachable in practice — this page only ever renders
   * once the shell is already `active`). No-op if `.load()` has never run ({@link #workspaceId}
   * `null`; unreachable in practice).
   */
  async #refreshShellAfterOwnerChange(): Promise<void> {
    const workspaceId = this.#workspaceId;
    if (workspaceId === null) {
      return; // defensive; unreachable in practice — see #workspaceId
    }

    const detail = await getWorkspaceDetail(workspaceId);
    if (detail === null || shell.user === null) {
      return;
    }

    let workspaces = shell.workspaces;
    try {
      workspaces = await getWorkspaces();
    } catch (err) {
      if (err instanceof SessionExpiredError) {
        throw err;
      }

      // Best-effort fallback: the triggering mutation already succeeded, so a transient
      // list-refetch hiccup falls back to the CURRENT shell.workspaces rather than being
      // misreported as a failure by the caller.
    }

    await activateWorkspace({
      user: shell.user,
      workspaces,
      workspace: detail.workspace,
      role: detail.role
    });
  }

  /** Re-reads `getSecondaryOwners` and replaces {@link adminsState} with the `ready` result,
   *  WITHOUT first flipping it to `loading` (D-009) — mirrors {@link #refetchTeams}/
   *  {@link #refetchMembers}: the row/form is already rendered and disabled via its own pending
   *  flag, so a transient loading placeholder would add nothing. Shared by {@link addAdmin}/
   *  {@link removeAdmin}'s own success refetch AND {@link transferOwnership}'s SEPARATE
   *  post-transfer refetch. On failure, stores a truthful `error` entry (defensive — every
   *  caller only reaches this after its own mutation already SUCCEEDED, so a failure here means
   *  the follow-up GET itself failed). No-op if `.load()` has never run. A `SessionExpiredError`
   *  propagates unchanged. */
  async #refetchAdmins(): Promise<void> {
    const workspaceId = this.#workspaceId;
    if (workspaceId === null) {
      return;
    }

    try {
      const admins = await apiGetSecondaryOwners(workspaceId);
      this.adminsState = { status: 'ready', admins };
    } catch (err) {
      if (err instanceof SessionExpiredError) {
        throw err;
      }

      this.adminsState = { status: 'error', message: toErrorMessage(err) };
    }
  }

  /** Whether `teamId` is the immutable `isPrimary` `Everyone` team, per the CURRENT
   *  `.state.teams` snapshot (research.md D-004) — drives {@link removeTeamMember}'s FR-018/
   *  FR-019 cascade decision. `false` when `.state` isn't `ready` or `teamId` isn't present
   *  (defensive; unreachable in practice, since a removal only targets an already-rendered
   *  row). */
  #isPrimaryTeam(teamId: string): boolean {
    if (this.state.status !== 'ready') {
      return false;
    }

    return this.state.teams.some(
      (team) => team.id === teamId && team.isPrimary
    );
  }

  /** The `isPrimary` `Everyone` team's id per the CURRENT `.state.teams` snapshot, or `null` when
   *  `.state` isn't `ready` or no team is flagged `isPrimary` (defensive; unreachable in practice
   *  — every workspace has exactly one `Everyone` team once `.state` is `ready`). Backs
   *  {@link #invalidatePrimaryTeamMemberCache}. */
  #primaryTeamId(): string | null {
    if (this.state.status !== 'ready') {
      return null;
    }

    return this.state.teams.find((team) => team.isPrimary)?.id ?? null;
  }

  /** Idempotent single-team primitive behind both FR-018/FR-019 cross-cache invalidations (module
   *  header "Cross-cache invalidation"): sets `teamId`'s member-list cache entry to
   *  `{status:'unloaded'}` — but ONLY if {@link #members} currently holds an entry for it AND
   *  that entry isn't already `unloaded`. A team never cached at all needs no write
   *  ({@link membersFor} already reports `unloaded` for it via the shared `UNLOADED_MEMBERS`
   *  fallback), and re-writing an already-`unloaded` entry would just churn {@link #members} for
   *  no observable change. */
  #invalidateMembersCache(teamId: string): void {
    const cached = this.#members[teamId];
    if (cached !== undefined && cached.status !== 'unloaded') {
      this.#setMembers(teamId, { status: 'unloaded' });
    }
  }

  /** FR-019 cascade (module header): invalidates every OTHER cached team's member-list entry —
   *  every key of {@link #members} except `exceptTeamId` — via {@link #invalidateMembersCache}.
   *  Called only by {@link removeTeamMember}, after a successful removal from the `isPrimary`
   *  team, with `exceptTeamId` set to that SAME team — its entry was just freshly refetched to
   *  `ready` by the caller and must be left alone. Removing someone from `Everyone` removes them
   *  from every team server-side (FR-019); since `GET /teams` carries no membership, invalidating
   *  every other cached roster (rather than eagerly refetching all of them) is the only truthful
   *  response — a later {@link expandTeam} of that team fetches fresh. */
  #invalidateOtherTeamMemberCaches(exceptTeamId: string): void {
    for (const teamId of Object.keys(this.#members)) {
      if (teamId !== exceptTeamId) {
        this.#invalidateMembersCache(teamId);
      }
    }
  }

  /** FR-018 cascade (module header): invalidates the `isPrimary` `Everyone` team's cached
   *  member-list entry, resolving its id via {@link #primaryTeamId} and delegating to
   *  {@link #invalidateMembersCache}. Called only by {@link addTeamMember}, after a successful
   *  add to a REGULAR (non-`isPrimary`) team — the caller is responsible for that guard, since an
   *  add directly to `isPrimary` itself needs no extra invalidation. A no-op when no `isPrimary`
   *  team is found (defensive; unreachable in practice). */
  #invalidatePrimaryTeamMemberCache(): void {
    const primaryTeamId = this.#primaryTeamId();
    if (primaryTeamId !== null) {
      this.#invalidateMembersCache(primaryTeamId);
    }
  }

  #setMembers(teamId: string, value: AdminTeamMembersState): void {
    this.#members = { ...this.#members, [teamId]: value };
  }

  #setTeamRowPending(teamId: string, pending: boolean): void {
    this.#teamRowPending = { ...this.#teamRowPending, [teamId]: pending };
  }

  #setTeamRowError(teamId: string, message: string | null): void {
    this.#teamRowErrors = { ...this.#teamRowErrors, [teamId]: message };
  }

  #setAddMemberPending(teamId: string, pending: boolean): void {
    this.#addMemberPending = { ...this.#addMemberPending, [teamId]: pending };
  }

  #setAddMemberError(teamId: string, message: string | null): void {
    this.#addMemberErrors = { ...this.#addMemberErrors, [teamId]: message };
  }

  #setMemberRowPending(teamId: string, email: string, pending: boolean): void {
    const key = memberKey(teamId, email);
    this.#memberRowPending = { ...this.#memberRowPending, [key]: pending };
  }

  #setMemberRowError(
    teamId: string,
    email: string,
    message: string | null
  ): void {
    const key = memberKey(teamId, email);
    this.#memberRowErrors = { ...this.#memberRowErrors, [key]: message };
  }

  #setAdminRowPending(email: string, pending: boolean): void {
    this.#adminRowPending = { ...this.#adminRowPending, [email]: pending };
  }

  #setAdminRowError(email: string, message: string | null): void {
    this.#adminRowErrors = { ...this.#adminRowErrors, [email]: message };
  }
}
