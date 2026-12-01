import type { PageLoad } from './$types';

/**
 * Personal-settings route load (T008, contracts/settings-page.md § Route):
 * returns the page-title message KEY, never a resolved string — resolving
 * here would freeze the locale at load time instead of staying reactive to
 * a later switch (same seam as `settings/+page.ts` /
 * `settings/workspace/+page.ts`). The `w/[workspaceId]` layout maps this
 * key to a Paraglide message function at render time via its
 * `titleMessages` map.
 *
 * No page-own guard: access is inherited from the `(app)` layout
 * (`requireSession`) and the workspace layout (workspace-access gate) —
 * every signed-in member may open their own personal settings, regardless
 * of workspace role.
 */
export const load: PageLoad = () => {
  return { title: 'shell_page_title_personal_settings' as const };
};
