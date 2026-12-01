import { redirect } from '@sveltejs/kit';

import { canOpenWorkspaceAdmin } from '$lib/shell';

import type { PageLoad } from './$types';

/**
 * Deep-link guard (originally T051/003 FR-012; widened by 008 FR-001/FR-009,
 * research.md D-001) — defense in depth alongside the settings-area UI's own
 * gating (SettingsArea.svelte): a role that cannot open workspace
 * administration landing here directly (bookmark, typed URL) is redirected
 * to the parent settings area rather than relying solely on the entry being
 * hidden from the UI. `canOpenWorkspaceAdmin` admits `owner`, `admin`, AND
 * `editor` (D-001) — a Team editor reaches this page and (per FR-009) sees
 * only their editor teams; the owner/admin-only sections rendered inside the
 * page (workspace settings, admin list, team create/rename/delete) remain
 * gated by `canManageWorkspace` itself, unchanged by this guard.
 *
 * `parent()` resolves the `w/[workspaceId]/+layout.ts` (T030) data, which
 * hydrates the shell store BEFORE this child load runs and returns
 * `{ user, workspaces, current }` — `current.role` is this workspace's role,
 * read from the parent data (not the store) so this guard has no dependency
 * on store-hydration timing.
 *
 * Page-title seam (T031, contracts/shell-routes.md route table): returns the
 * message KEY, never a resolved string — resolving here would freeze the
 * locale at load time instead of staying reactive to a later switch. The
 * `w/[workspaceId]` layout maps this key to a Paraglide message function at
 * render time.
 */
export const load: PageLoad = async ({ params, parent }) => {
  const { current } = await parent();

  if (!canOpenWorkspaceAdmin(current.role)) {
    throw redirect(303, `/w/${params.workspaceId}/settings`);
  }

  return { title: 'shell_page_title_workspace_settings' as const };
};
