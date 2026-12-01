import { authFetch } from '$lib/auth';

const TEMPLATE_URL = '/scripts/customizations.php';
const TEMPLATE_AUTH = { sessionExpiryStatuses: new Set<number>() };

export type WorkspaceTemplateList =
  | { status: 'ready'; ids: string[] }
  | { status: 'empty' }
  | { status: 'error' };

export async function getWorkspaceTemplates(): Promise<WorkspaceTemplateList> {
  try {
    const response = await authFetch(
      TEMPLATE_URL,
      { cache: 'no-store' },
      TEMPLATE_AUTH
    );
    if (response.status === 404) return { status: 'empty' };
    if (!response.ok) return { status: 'error' };

    const body: unknown = await response.json();
    if (!Array.isArray(body) || !body.every((id) => typeof id === 'string')) {
      return { status: 'error' };
    }

    return body.length ? { status: 'ready', ids: body } : { status: 'empty' };
  } catch {
    return { status: 'error' };
  }
}

export async function getWorkspaceTemplate(id: string): Promise<unknown> {
  const query = new URLSearchParams({ t: id });
  const response = await authFetch(
    `${TEMPLATE_URL}?${query}`,
    { cache: 'no-store', redirect: 'error' },
    TEMPLATE_AUTH
  );
  if (response.status !== 200)
    throw new Error(`Template request failed (${response.status})`);

  return response.json();
}
