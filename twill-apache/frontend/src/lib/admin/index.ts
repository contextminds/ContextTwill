/**
 * Public surface of the workspace & team administration feature
 * (008-workspace-team-admin, T013).
 *
 * This barrel is the ONLY sanctioned import path for code outside `src/lib/admin/**` — route
 * files and `src/lib/components/admin/**` import from `$lib/admin`, never reach into
 * `./types`/`./parse`/`./wildcard`/`./kb-language`/`./api` directly (mirrors `$lib/config`,
 * `$lib/library`, `$lib/shell`). The live contract test
 * (`tests/live/workspace-team-admin.live.test.ts`) is the one sanctioned exception — its
 * standalone `tests/live/vitest.config.ts` has no `$lib` alias, so it imports the leaf modules
 * (`./types`, `./parse`, `./wildcard`, `./kb-language`) by relative path instead.
 *
 * Re-exports every public member of:
 * - `./types` (T005) — wire shapes (`UserWire`, `TeamWire`, `TeamWithFoldersWire`,
 *   `TeamMemberWire`, `FileInfoWire`, `ErrorEnvelope`, the structural `Id` alias) and the
 *   internal model (`AdminTeam`, `AdminTeamMember`, `AdminUser`, `KbLanguage`) components
 *   render directly.
 * - `./parse` (T010) — the wire-to-internal parsers (`parseTeams`, `parseTeam`,
 *   `parseTeamMembers`, `parseAdminUsers`, `parseFileInfo` + its `ParsedFileInfo` type) and the
 *   defensive `parseErrorEnvelope`.
 * - `./wildcard` (T011/T046) — the add-member client-side syntax gate (`validateMemberInput`,
 *   `isWildcard`, `MemberInputValidation`) the team-members add form uses before ever issuing a
 *   request, plus `isPlausibleEmail` (promoted at T046) — the wildcard-FREE single-user email
 *   check `AdminsSection.svelte`/`OwnershipSection.svelte` (T046/T047) use for their admin-add /
 *   transfer-ownership fields.
 * - `./names` — `MAX_NAME_LENGTH`, the shared client-side length gate for workspace/team names
 *   (decisions-log.md D-018 item 4), consumed by `TeamsSection.svelte` and
 *   `WorkspaceSection.svelte` so both name fields enforce the identical bound.
 * - `./kb-language` (T012) — the settings-document `kbLanguage` helpers (`extractKbLanguage`,
 *   `applyKbLanguageDefault`) the workspace-settings store uses to populate and validate the
 *   content-language selector.
 * - `./api` (T013) — `AdminApiError` and the thirteen backend fetchers (contracts/
 *   backend-usage.md) the store (`context.svelte.ts`) drives every mutation and read through.
 * - `./context.svelte` (T024/T036/T045) — the page store `AdminContext` (US1: teams + members;
 *   US2 extends the same class with settings [content language] + workspace rename; US3 further
 *   extends it with admins [secondary owners] + ownership transfer) + its `AdminState`/
 *   `AdminTeamMembersState`/`AdminLanguageState`/`AdminAdminsState` state types, so
 *   `AdminPage.svelte`/`TeamsSection.svelte`/`TeamMembers.svelte`/`WorkspaceSection.svelte`/
 *   `AdminsSection.svelte`/`OwnershipSection.svelte` (T027–T029, T037, T046/T047) import it from
 *   here — mirrors `$lib/library`'s own `LibraryContext` re-export.
 *
 * EXTENDED, never replaced, by later tasks as `src/lib/components/admin/**` land.
 */

export type {
  AdminTeam,
  AdminTeamMember,
  AdminUser,
  ErrorEnvelope,
  FileInfoWire,
  Id,
  KbLanguage,
  TeamMemberWire,
  TeamWire,
  TeamWithFoldersWire,
  UserWire
} from './types';

export type { ParsedFileInfo } from './parse';
export {
  parseAdminUsers,
  parseErrorEnvelope,
  parseFileInfo,
  parseTeam,
  parseTeamMembers,
  parseTeams
} from './parse';

export type { MemberInputValidation } from './wildcard';
export { isPlausibleEmail, isWildcard, validateMemberInput } from './wildcard';

export { MAX_NAME_LENGTH } from './names';

export { applyKbLanguageDefault, extractKbLanguage } from './kb-language';

export {
  AdminContext,
  type AdminAdminsState,
  type AdminLanguageState,
  type AdminState,
  type AdminTeamMembersState
} from './context.svelte';

export { AdminApiError } from './api';
export {
  addSecondaryOwner,
  addTeamMember,
  createTeam,
  deleteTeam,
  getSecondaryOwners,
  getTeamMembers,
  getTeams,
  removeSecondaryOwner,
  removeTeamMember,
  renameTeam,
  renameWorkspace,
  saveContentLanguage,
  transferOwnership
} from './api';
export {
  WORKSPACE_DELETE_CONFIRMATION,
  workspaceDeletion
} from './workspace-deletion.svelte';
