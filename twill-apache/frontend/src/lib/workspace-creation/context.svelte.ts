import { clearSession, readStoredToken } from '$lib/auth';
import { parse, validate } from '$lib/config';

import {
  createWorkspace,
  deleteCreatedWorkspace,
  getWorkspaceTemplate,
  getWorkspaceTemplates,
  putWorkspaceCustomization,
  type WorkspaceFailure,
  type WorkspaceTemplateList
} from './api';

export type WorkspaceCreationState =
  | {
      status:
        | 'idle'
        | 'submitting'
        | 'invalid-template'
        | 'create-uncertain'
        | 'sign-in';
    }
  | { status: 'create-rejected'; failure: WorkspaceFailure }
  | { status: 'created'; workspaceId: string }
  | {
      status: 'settings-failed';
      workspaceId: string;
      failure: WorkspaceFailure | null;
      removed: boolean;
      signInRequired: boolean;
    };

function currentToken(): string | null {
  return readStoredToken(window.localStorage);
}

async function loadCustomization(
  templateId: string,
  workspaceName: string,
  companyName: string
): Promise<Record<string, unknown> | null> {
  try {
    const raw = await getWorkspaceTemplate(templateId);
    if (typeof raw !== 'object' || raw === null || Array.isArray(raw))
      return null;

    const settings = { ...raw, workspaceName, companyName };
    const { document } = parse(settings);
    return document && validate(document).length === 0 ? settings : null;
  } catch {
    return null;
  }
}

export class WorkspaceCreation {
  templates = $state<WorkspaceTemplateList | { status: 'loading' }>({
    status: 'loading'
  });
  state = $state<WorkspaceCreationState>({ status: 'idle' });

  get locked(): boolean {
    const { state } = this;
    return (
      state.status === 'submitting' ||
      state.status === 'created' ||
      state.status === 'sign-in' ||
      (state.status === 'settings-failed' && state.signInRequired)
    );
  }

  async loadTemplates(): Promise<void> {
    this.templates = await getWorkspaceTemplates();
  }

  async submit(
    templateId: string | null,
    name: string,
    organization: string,
    {
      masterKey,
      onCreated
    }: { masterKey?: string; onCreated?: () => void } = {}
  ): Promise<void> {
    const workspaceName = name.trim();
    const companyName = organization.trim();
    if (
      this.locked ||
      this.templates.status !== 'ready' ||
      templateId === null ||
      !this.templates.ids.includes(templateId) ||
      !workspaceName ||
      !companyName
    )
      return;

    const token = currentToken();
    if (!token) {
      this.state = { status: 'sign-in' };
      return;
    }

    this.state = { status: 'submitting' };
    const settings = await loadCustomization(
      templateId,
      workspaceName,
      companyName
    );
    if (!settings) {
      this.state = { status: 'invalid-template' };
      return;
    }
    if (currentToken() !== token) {
      this.state = { status: 'sign-in' };
      return;
    }

    const result = await createWorkspace(workspaceName, masterKey);
    if (result.status === 'uncertain') {
      this.state = { status: 'create-uncertain' };
      return;
    }
    if (result.status === 'rejected') {
      if (result.failure.httpStatus === 401) {
        if (currentToken() === token) clearSession();
        this.state = { status: 'sign-in' };
      } else {
        this.state = { status: 'create-rejected', failure: result.failure };
      }
      return;
    }

    onCreated?.();
    const { workspaceId } = result;
    const saved =
      currentToken() === token
        ? await putWorkspaceCustomization(workspaceId, settings)
        : ({ status: 'failed', failure: null } as const);

    if (saved.status === 'saved') {
      this.state = { status: 'created', workspaceId };
      return;
    }

    // Use the creating account for cleanup.
    const cleanup =
      currentToken() === token
        ? await deleteCreatedWorkspace(workspaceId)
        : { removed: false, sessionExpired: false };
    const expired = saved.failure?.httpStatus === 401 || cleanup.sessionExpired;
    if (expired && currentToken() === token) clearSession();

    this.state = {
      status: 'settings-failed',
      workspaceId,
      failure: saved.failure,
      removed: cleanup.removed,
      signInRequired: currentToken() !== token
    };
  }
}
