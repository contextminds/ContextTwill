import { m } from '$lib/paraglide/messages';

/**
 * The four spec-fixed shell roles (FR-010). The backend enum is wider
 * (e.g. legacy `viewer`); anything outside this set is handled by the
 * D4 fallback rules below.
 */
const ROLE_LABELS: Record<string, () => string> = {
  owner: () => m.shell_role_owner(),
  admin: () => m.shell_role_admin(),
  editor: () => m.shell_role_editor(),
  member: () => m.shell_role_member()
};

/**
 * Localized display label for a workspace role (FR-010, research.md D4).
 *
 * The four spec roles resolve through the `shell_role_*` catalog entries.
 * Any other backend value renders as the raw string with generic
 * capitalization (first letter uppercased, rest unchanged), bypassing the
 * catalog and therefore locale-invariant — never smoothed into a known
 * label (Principle II: no invented content). Applied to `''` this yields `''`.
 */
export function roleLabel(role: string): string {
  const known = ROLE_LABELS[role];
  if (known) {
    return known();
  }

  return role.charAt(0).toUpperCase() + role.slice(1);
}

/**
 * Gating source for owner/admin-only workspace management content (FR-012,
 * research.md D4): the owner/admin-only sections inside feature 008's
 * administration page (workspace settings, admin list, team
 * create/rename/delete) are derived exclusively from this predicate.
 * Unknown roles fall back to the most-restricted treatment (no management
 * access).
 *
 * The settings-area entry LINK's visibility is instead gated by
 * {@link canOpenWorkspaceAdmin} (008 D-001, amended 2026-07-10) — it admits
 * `editor` too, while this predicate intentionally stays owner/admin-only
 * (it must not admit `editor`; see research.md D-001 alternative (b),
 * rejected). The entry's label string (`shell_settings_workspace`) does not
 * vary by role.
 */
export function canManageWorkspace(role: string): boolean {
  return role === 'owner' || role === 'admin';
}

/**
 * Route-gate source for workspace administration (feature
 * 008-workspace-team-admin, FR-001/FR-009, research.md D-001): gates
 * `/w/[workspaceId]/settings/workspace`. Delegates to
 * {@link canManageWorkspace} and additionally admits `editor` — team
 * editors may open the page (and see exactly their editor teams) while the
 * owner/admin-only sections rendered inside it (workspace settings, admin
 * list, team create/rename/delete) continue to be gated by
 * `canManageWorkspace` itself, which this function does not widen. Unknown
 * or legacy roles (e.g. `viewer`) fall back to the most-restricted
 * treatment (no access), matching `canManageWorkspace`'s fallback.
 */
export function canOpenWorkspaceAdmin(role: string): boolean {
  return canManageWorkspace(role) || role === 'editor';
}
