import type { PageLoad } from './$types';

/**
 * Page-title seam (T031, contracts/shell-routes.md route table): returns the
 * message KEY, never a resolved string — resolving here would freeze the
 * locale at load time instead of staying reactive to a later switch. The
 * `w/[workspaceId]` layout maps this key to a Paraglide message function at
 * render time.
 */
export const load: PageLoad = () => {
  return { title: 'shell_page_title_dashboard' as const };
};
