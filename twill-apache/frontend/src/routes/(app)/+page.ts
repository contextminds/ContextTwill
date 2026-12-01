import { redirect } from '@sveltejs/kit';

import { getUserSettings, getWorkspaces } from '$lib/shell/api';
import { resolveLanding } from '$lib/shell';

import type { PageLoad } from './$types';

/**
 * Root landing resolver (contracts/shell-routes.md "Landing algorithm"): the 001 home
 * page is gone — `/` never renders content, it only decides where a signed-in user
 * should land and redirects there.
 *
 * `getUserSettings` + `getWorkspaces` run in parallel (independent reads); the result
 * feeds the shared, unit-tested `resolveLanding` (also reused by the `/w/[workspaceId]`
 * access guard's fallback re-resolution, per the contract).
 *
 * Error handling intentionally mirrors the contract's error table, not this page's own
 * component (there is none — no `+page.svelte` sibling, so every path below must either
 * redirect or let an error propagate to SvelteKit's error boundary; nothing here can
 * render broken workspace content, SC-006):
 * - `getUserSettings` never throws except `SessionExpiredError` (already redirected to
 *   sign-in by `authFetch`) — left to propagate.
 * - `getWorkspaces` throws `ShellApiError` on a non-401 failure. Per backend-usage.md
 *   "Error semantics", the shell cannot establish access truth in that case — there is
 *   no resolvable id and no evidence of "no workspaces" either, so this is left to
 *   propagate to the framework's error boundary (a real, visible error — never a fake
 *   empty/workspace page) rather than being guessed at.
 * - A 401 on either call is handled entirely by `authFetch` (redirect to sign-in +
 *   `SessionExpiredError`) before it reaches here.
 */
export const load: PageLoad = async () => {
  const [settings, workspaces] = await Promise.all([
    getUserSettings(),
    getWorkspaces()
  ]);

  const workspaceId = resolveLanding(settings, workspaces);

  if (workspaceId === null) {
    redirect(303, '/no-workspace');
  }

  redirect(303, `/w/${workspaceId}`);
};
