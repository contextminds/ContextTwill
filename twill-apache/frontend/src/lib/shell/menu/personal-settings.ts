/**
 * Personal-settings route helpers (007-user-settings Amendment A, FR-013,
 * Clarifications Session 2026-07-11).
 *
 * The profile/identity control in the sidebar footer (UserIdentity.svelte) is
 * itself a selectable nav item that "owns" the personal-settings route: when
 * it is active, ShellNav's workspace-level Settings entry must NOT also
 * highlight (at most one nav affordance is highlighted at a time). Centralizing
 * the route string and the active-match predicate here lets UserIdentity and
 * ShellNav agree on both without either hardcoding (or drifting on) the other's
 * notion of the route.
 *
 * Pure leaf module (no `$lib`/`$app`/Svelte imports) so it can be imported from
 * plain test files and from `tests/live/**` without pulling in app wiring.
 */

/**
 * Builds the workspace-scoped personal-settings route.
 *
 * @param workspaceId - The active workspace id.
 * @returns The pathname for that workspace's personal-settings page.
 */
export function personalSettingsRoute(workspaceId: string): string {
  return `/w/${workspaceId}/settings/personal`;
}

/**
 * Whether `currentPath` is the personal-settings route (or a path nested
 * under it) for the given workspace.
 *
 * @param currentPath - The current pathname to test.
 * @param workspaceId - The active workspace id.
 * @returns `true` for an exact match on the route or any of its sub-paths.
 */
export function isPersonalSettingsActive(
  currentPath: string,
  workspaceId: string
): boolean {
  const href = personalSettingsRoute(workspaceId);
  return currentPath === href || currentPath.startsWith(`${href}/`);
}
