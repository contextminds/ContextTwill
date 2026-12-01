/**
 * Wire types for the workspace shell (feature 003-workspace-shell-navigation).
 *
 * Source of truth: twill-test/contracts/openapi.yaml — see
 * specs/003-workspace-shell-navigation/contracts/backend-usage.md.
 * Types only; fetchers live in src/lib/shell/api/index.ts.
 */

/** components.schemas.User (required: id, email, nick, locale) */
export interface User {
  id: string;
  email: string;
  nick: string;
  locale: string | null;
}

/** components.schemas.Workspace (required: id, owner, name) */
export interface Workspace {
  id: string;
  owner: string;
  name: string;
}

/**
 * components.schemas.WorkspaceRole — keep in sync manually.
 *
 * Parsing rule: the shell accepts ANY string here and applies research.md D4
 * (unknown → accessible, most-restricted, raw label). Do not throw on new values.
 */
export type WorkspaceRole = 'owner' | 'admin' | 'editor' | 'member' | 'viewer';

/** components.schemas.WorkspaceWithRole (required: workspace, role) */
export interface WorkspaceWithRole {
  workspace: Workspace;
  /** Deliberately `string`, not the closed union — research.md D4. */
  role: string;
}
