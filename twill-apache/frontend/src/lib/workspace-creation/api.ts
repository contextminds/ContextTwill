import { parseErrorEnvelope } from '$lib/admin';
import { authFetch } from '$lib/auth';
import { normalizeId } from '$lib/shell/api';

export {
  getWorkspaceTemplate,
  getWorkspaceTemplates,
  type WorkspaceTemplateList
} from '$lib/workspace-templates';

const WORKSPACE_URL = '/api/workspace';
// Report creation and cleanup outcomes before offering sign-in.
const WORKSPACE_AUTH = { sessionExpiryStatuses: new Set<number>() };

export type WorkspaceFailure = { httpStatus: number; detail: string | null };

type CreateWorkspaceResult =
  | { status: 'created'; workspaceId: string }
  | { status: 'rejected'; failure: WorkspaceFailure }
  | { status: 'uncertain' };

type WorkspaceSettingsResult =
  { status: 'saved' } | { status: 'failed'; failure: WorkspaceFailure | null };

async function readFailure(response: Response): Promise<WorkspaceFailure> {
  const body: unknown = await response.json().catch(() => null);
  return {
    httpStatus: response.status,
    detail: parseErrorEnvelope(body)?.message.trim() || null
  };
}

export async function createWorkspace(
  name: string,
  masterKey?: string
): Promise<CreateWorkspaceResult> {
  try {
    const form = new URLSearchParams({ name });
    if (masterKey !== undefined) form.set('masterKey', masterKey);

    const response = await authFetch(
      WORKSPACE_URL,
      {
        method: 'POST',
        body: form,
        redirect: 'error'
      },
      WORKSPACE_AUTH
    );

    if (response.status >= 500 || response.status === 408) {
      return { status: 'uncertain' };
    }
    if (response.status === 403) {
      return { status: 'rejected', failure: { httpStatus: 403, detail: null } };
    }
    if (!response.ok) {
      return { status: 'rejected', failure: await readFailure(response) };
    }

    const body = (await response.json()) as { id: unknown };
    return {
      status: 'created',
      workspaceId: normalizeId(body.id, 'workspace.id')
    };
  } catch {
    return { status: 'uncertain' };
  }
}

export async function putWorkspaceCustomization(
  workspaceId: string,
  document: Record<string, unknown>
): Promise<WorkspaceSettingsResult> {
  try {
    const response = await authFetch(
      `${WORKSPACE_URL}/${encodeURIComponent(workspaceId)}/settings`,
      {
        method: 'PUT',
        redirect: 'error',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify(document)
      },
      WORKSPACE_AUTH
    );

    return response.ok
      ? { status: 'saved' }
      : { status: 'failed', failure: await readFailure(response) };
  } catch {
    return { status: 'failed', failure: null };
  }
}

export async function deleteCreatedWorkspace(workspaceId: string): Promise<{
  removed: boolean;
  sessionExpired: boolean;
}> {
  try {
    const response = await authFetch(
      `${WORKSPACE_URL}/${encodeURIComponent(workspaceId)}`,
      { method: 'DELETE', redirect: 'error' },
      WORKSPACE_AUTH
    );
    return { removed: response.ok, sessionExpired: response.status === 401 };
  } catch {
    return { removed: false, sessionExpired: false };
  }
}
