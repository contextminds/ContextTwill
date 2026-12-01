/**
 * Public surface of the workspace shell (feature 003-workspace-shell-navigation, T012).
 *
 * Normative export list: specs/003-workspace-shell-navigation/contracts/workspace-context.md.
 * Consumers (features 004–011 and the shell's own routes/components) import from
 * `$lib/shell` only — never from the internal modules directly.
 *
 * The 002 session seam (`SIGN_IN_PATH`, `authFetch` — the contract's `shellFetch`)
 * is owned by and imported from `$lib/auth`; only `signOut` lives here.
 *
 * `readLastOpenedWorkspaceId`/`persistLastOpenedWorkspaceId` are the ONLY
 * sanctioned access to the 003-owned `lastOpenedWorkspaceId` settings key — see
 * the "Settings-key helpers" section of contracts/workspace-context.md.
 */

export {
  activateWorkspace,
  enterNoWorkspace,
  registerConfigActivation,
  registerSignOutTeardown,
  resetShellContext,
  shell,
  type ConfigActivationHook,
  type ShellStatus
} from './context/index.svelte';
export { signOut } from './context/signout';
export { resolveLanding } from './landing';
export {
  isPersonalSettingsActive,
  personalSettingsRoute,
  SHELL_MENU,
  type ShellMenuItem
} from './menu';
export { canManageWorkspace, canOpenWorkspaceAdmin, roleLabel } from './roles';
export {
  persistLastOpenedWorkspaceId,
  readLastOpenedWorkspaceId
} from './settings-keys';
export type {
  User,
  Workspace,
  WorkspaceRole,
  WorkspaceWithRole
} from './api/types';
