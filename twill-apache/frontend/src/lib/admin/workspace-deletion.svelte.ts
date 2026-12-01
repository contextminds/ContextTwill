import { goto } from '$app/navigation';
import { resolve } from '$app/paths';
import { SvelteMap } from 'svelte/reactivity';
import { SessionExpiredError } from '$lib/auth';
import { registerSignOutTeardown, resolveLanding, shell } from '$lib/shell';
import { getUserSettings, getWorkspaces } from '$lib/shell/api';
import { checkWorkspaceAfterDelete, deleteWorkspace } from './api';

type Outcome = 'deleted' | 'rejected' | 'present' | 'inaccessible' | 'unknown';
export const WORKSPACE_DELETE_CONFIRMATION = 'Delete';

class WorkspaceDeletion {
  pendingId = $state<string | null>(null);
  #outcomes = new SvelteMap<string, Outcome>();
  #generation = 0;

  outcome(workspaceId: string): Outcome | undefined {
    return this.#outcomes.get(workspaceId);
  }

  reset(): void {
    this.#generation++;
    this.pendingId = null;
    this.#outcomes.clear();
  }

  async run(workspaceId: string, confirmation: string): Promise<void> {
    const current = shell.current;
    const outcome = this.outcome(workspaceId);
    if (
      confirmation !== WORKSPACE_DELETE_CONFIRMATION ||
      this.pendingId !== null ||
      current?.workspace.id !== workspaceId ||
      current.role !== 'owner' ||
      (outcome !== undefined && outcome !== 'rejected')
    )
      return;

    const generation = this.#generation;
    this.pendingId = workspaceId;
    try {
      const result = await deleteWorkspace(workspaceId);
      if (generation !== this.#generation) return;
      if (result === 'deleted') {
        this.#outcomes.set(workspaceId, 'deleted');
        await this.#leaveDeletedWorkspace(workspaceId, generation);
      } else {
        this.#outcomes.set(workspaceId, 'unknown');
        await this.#checkStatus(workspaceId, generation);
      }
    } catch (error) {
      if (error instanceof SessionExpiredError) return;
      if (
        generation === this.#generation &&
        this.outcome(workspaceId) !== 'deleted'
      ) {
        this.#outcomes.set(workspaceId, 'rejected');
      }
    } finally {
      if (generation === this.#generation) this.pendingId = null;
    }
  }

  async check(workspaceId: string): Promise<void> {
    if (this.pendingId !== null || shell.current?.workspace.id !== workspaceId)
      return;
    const generation = this.#generation;
    this.pendingId = workspaceId;
    try {
      if (this.outcome(workspaceId) === 'deleted') {
        await this.#leaveDeletedWorkspace(workspaceId, generation);
      } else {
        await this.#checkStatus(workspaceId, generation);
      }
    } catch (error) {
      if (
        generation === this.#generation &&
        !(error instanceof SessionExpiredError) &&
        this.outcome(workspaceId) !== 'deleted'
      ) {
        this.#outcomes.set(workspaceId, 'unknown');
      }
    } finally {
      if (generation === this.#generation) this.pendingId = null;
    }
  }

  async #checkStatus(workspaceId: string, generation: number): Promise<void> {
    let outcome: Outcome = 'unknown';
    try {
      outcome = await checkWorkspaceAfterDelete(workspaceId);
    } catch (error) {
      if (error instanceof SessionExpiredError) throw error;
    }
    if (generation === this.#generation)
      this.#outcomes.set(workspaceId, outcome);
  }

  async #leaveDeletedWorkspace(
    workspaceId: string,
    generation: number
  ): Promise<void> {
    const init = {
      cache: 'no-store',
      signal: AbortSignal.timeout(15_000)
    } satisfies RequestInit;
    const [settings, workspaces] = await Promise.all([
      getUserSettings(init),
      getWorkspaces(init)
    ]);
    if (
      generation !== this.#generation ||
      shell.current?.workspace.id !== workspaceId
    )
      return;
    shell.workspaces = workspaces.filter(({ id }) => id !== workspaceId);
    const nextId = resolveLanding(settings, shell.workspaces);
    const href =
      nextId === null
        ? resolve('/no-workspace')
        : resolve('/(app)/w/[workspaceId]', { workspaceId: nextId });
    await goto(href, { replaceState: true, invalidateAll: true });
  }
}

export const workspaceDeletion = new WorkspaceDeletion();
registerSignOutTeardown(() => workspaceDeletion.reset());
