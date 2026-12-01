import type { PageLoad } from './$types';

/**
 * Page-title seam (T031, contracts/shell-routes.md route table): returns the
 * message KEY, never a resolved string — resolving here would freeze the
 * locale at load time instead of staying reactive to a later switch. The
 * `w/[workspaceId]` layout maps this key to a Paraglide message function at
 * render time. The `from=upload` query marker is projected to a boolean so the page can render
 * the temporary folder-management return panel without coupling the library component to routing.
 */
export const load: PageLoad = ({ url }) => {
  return {
    title: 'shell_page_title_documents' as const,
    returnToUpload: url.searchParams.get('from') === 'upload'
  };
};
