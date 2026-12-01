/**
 * Typed fetchers for the workspace shell's backend calls (feature
 * 003-workspace-shell-navigation) — normative semantics in
 * specs/003-workspace-shell-navigation/contracts/backend-usage.md.
 *
 * Every call goes through `authFetch` ($lib/auth, feature 002): an unauthenticated
 * response clears the session, redirects to sign-in and throws `SessionExpiredError`,
 * which these fetchers let propagate — the page is being left, callers must stop.
 * Types live in ./types.ts; response bodies are plain JSON (no envelope).
 *
 * Wire `Id` fields (`Workspace.id`/`.owner`, `User.id`) are NOT plain strings on the wire —
 * see specs/live-backend-testing/contracts/id-normalization.md. Every fetcher below parses
 * its body through `parseWorkspace`/`parseUser` (./parse.ts) at the boundary, so every
 * consumer of this module keeps seeing plain `string` ids (`types.ts` is unchanged).
 */

import { authFetch, SessionExpiredError } from '$lib/auth';

import { parseUser, parseWorkspace } from './parse';
import type { User, Workspace, WorkspaceWithRole } from './types';

// Id normalization boundary (feature live-backend-testing); re-exported for app consumers.
export { normalizeId, MalformedIdError } from './id';
// Shared new-tab helper (openspec change `document-graph-visualizer`, D13); consumed by the
// document library's `openInNewTab` and by the graph view's raw-data download.
export { fillTab } from './new-tab';
// Parsers (feature live-backend-testing) applying that boundary to wire bodies; re-exported
// for app consumers and reused directly by the leaf-module-importing live contract tests.
export { parseUser, parseWorkspace } from './parse';

/**
 * Non-200 response on an endpoint whose failure is surfaced to the caller
 * (retryable error state or logged fire-and-forget retry — never a broken page).
 */
export class ShellApiError extends Error {
  readonly endpoint: string;
  readonly status: number;

  constructor(endpoint: string, status: number) {
    super(`${endpoint} failed with status ${status}`);
    this.name = 'ShellApiError';
    this.endpoint = endpoint;
    this.status = status;
  }
}

async function getJson<T>(endpoint: string, init?: RequestInit): Promise<T> {
  const response = init
    ? await authFetch(endpoint, init)
    : await authFetch(endpoint);

  if (!response.ok) {
    throw new ShellApiError(endpoint, response.status);
  }

  return (await response.json()) as T;
}

/**
 * GET /api/user — identity shown in the shell (FR-008).
 * Non-200 → throws `ShellApiError`. A 200 with a malformed `id` throws
 * `MalformedIdError` instead of resolving a broken `User`
 * (specs/live-backend-testing/contracts/id-normalization.md "Surfacing": identical
 * propagation to `ShellApiError` — never degraded).
 */
export async function getCurrentUser(): Promise<User> {
  const raw = await getJson<unknown>('/api/user');

  return parseUser(raw);
}

/**
 * GET /api/workspace — the accessible-workspace list (access truth, FR-006).
 * Non-200 (non-401) → throws `ShellApiError`: the shell cannot establish access
 * truth, so the resolver shows a retryable error state (SC-006) — never a broken
 * workspace page. Every entry is parsed through `parseWorkspace`
 * (specs/live-backend-testing/contracts/id-normalization.md): a malformed `id`/
 * `owner` on ANY entry throws `MalformedIdError`, which propagates identically to
 * `ShellApiError` — reaching the same retryable error boundary, never a silently
 * truncated list (research.md D5).
 */
export async function getWorkspaces(init?: RequestInit): Promise<Workspace[]> {
  const raw = await getJson<unknown[]>('/api/workspace', init);

  return raw.map((entry) => parseWorkspace(entry));
}

/**
 * GET /api/workspace/{id} — workspace detail + role; the access gate (FR-010).
 * Non-200 → resolves `null`: the workspace is treated as inaccessible for this
 * entry and the caller re-resolves the landing (FR-015); no error page, no throw.
 * A 200 response's `workspace` is parsed through `parseWorkspace`: a malformed
 * `id`/`owner` throws `MalformedIdError` rather than degrading to `null` —
 * reclassifying undecodable data as "inaccessible workspace" would repaint wire
 * drift as a normal access outcome (research.md D5;
 * specs/live-backend-testing/contracts/id-normalization.md "Surfacing"). `role`
 * handling is unchanged (still the raw, un-narrowed string — research.md D4).
 *
 * A 403 is not treated as session expiry, so this fetcher can degrade it to `null` just like
 * 404/5xx responses as specified by the contract's error table.
 */
export async function getWorkspaceDetail(
  id: string,
  init?: RequestInit
): Promise<WorkspaceWithRole | null> {
  const endpoint = `/api/workspace/${encodeURIComponent(id)}`;
  const response = init
    ? await authFetch(endpoint, init)
    : await authFetch(endpoint);

  if (!response.ok) {
    return null;
  }

  const raw = (await response.json()) as { role: string; workspace: unknown };

  return { role: raw.role, workspace: parseWorkspace(raw.workspace) };
}

/**
 * GET /api/user/settings — the shared, schema-less user-settings document
 * (research.md D3 rule 1). Never an error surface: a failed request, non-200
 * response, unparseable body or non-object body (array/null/scalar) resolves
 * `{}` so landing resolution simply falls back (FR-002/FR-015).
 * Sole exception: `SessionExpiredError` is re-thrown — `authFetch` has already
 * redirected to sign-in and the caller must stop processing.
 */
export async function getUserSettings(
  init?: RequestInit
): Promise<Record<string, unknown>> {
  let response: Response;

  try {
    const endpoint = '/api/user/settings';
    response = init
      ? await authFetch(endpoint, init)
      : await authFetch(endpoint);
  } catch (error) {
    if (error instanceof SessionExpiredError) {
      throw error;
    }

    return {};
  }

  if (!response.ok) {
    return {};
  }

  let body: unknown;

  try {
    body = await response.json();
  } catch {
    return {};
  }

  if (typeof body !== 'object' || body === null || Array.isArray(body)) {
    return {};
  }

  return body as Record<string, unknown>;
}

/**
 * GET /api/user/settings — STRICT variant of `getUserSettings`. Where
 * `getUserSettings` normalizes every failure to `{}` (fine for its
 * fire-and-forget landing-resolution caller, which cannot tell "empty" from
 * "failed" apart and doesn't need to), this variant distinguishes a FAILED
 * read from an EMPTY document: it resolves the parsed object (including `{}`)
 * only on a 200 response with a valid JSON object body, and REJECTS on a
 * non-200 response, an unparseable body, or a non-object JSON body
 * (array/null/scalar) — each as a `ShellApiError`. A network error (`authFetch`
 * itself rejecting) propagates as-is, unwrapped. `SessionExpiredError`
 * propagates unchanged too (`authFetch` has already redirected to sign-in).
 *
 * Callers that must never silently merge a write onto a failure-normalized
 * `{}` (007's `persistAppearance` strict read-merge-write and session
 * preference sync — specs/007-user-settings/contracts/backend-usage.md § Read
 * / § Write; 003's `persistLastOpenedWorkspaceId` writer hardening) use this
 * instead of `getUserSettings`.
 */
export async function getUserSettingsStrict(): Promise<
  Record<string, unknown>
> {
  const response = await authFetch('/api/user/settings');

  if (!response.ok) {
    throw new ShellApiError('/api/user/settings', response.status);
  }

  let body: unknown;

  try {
    body = await response.json();
  } catch {
    throw new ShellApiError('/api/user/settings', response.status);
  }

  if (typeof body !== 'object' || body === null || Array.isArray(body)) {
    throw new ShellApiError('/api/user/settings', response.status);
  }

  return body as Record<string, unknown>;
}

/**
 * PUT /api/user/settings — replaces the WHOLE document, so callers own the
 * read-merge-write discipline (research.md D3 rule 2; clobbering other features'
 * keys is a defect). Non-200 → throws `ShellApiError` so the fire-and-forget
 * caller can log and naturally retry on the next activation (D3 rule 3);
 * navigation never blocks on this call.
 */
export async function putUserSettings(
  document: Record<string, unknown>
): Promise<void> {
  const response = await authFetch('/api/user/settings', {
    method: 'PUT',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(document)
  });

  if (!response.ok) {
    throw new ShellApiError('/api/user/settings', response.status);
  }
}
