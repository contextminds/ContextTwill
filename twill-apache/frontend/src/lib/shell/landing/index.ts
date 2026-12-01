/**
 * Landing resolution algorithm (feature 003-workspace-shell-navigation) —
 * normative source: specs/003-workspace-shell-navigation/contracts/shell-routes.md
 * § "Landing algorithm (root resolver, `/`)" (FR-001, FR-002, FR-003, FR-015).
 *
 * Shared by the root resolver (`/`) and the `/w/[workspaceId]` access guard's
 * fallback re-resolution — one unit-tested algorithm, two callers.
 */

import type { Workspace } from '../api/types';

import { readLastOpenedWorkspaceId } from '../settings-keys';

/**
 * Resolves which workspace a signed-in user should land on, given the
 * schema-less user-settings document and the caller's accessible workspace
 * list (already fetched by the caller — this function performs no fetch of
 * its own and is pure: it never mutates either argument).
 *
 * Algorithm (contract order matters — the empty-list check precedes the
 * stored-id read):
 * 1. Empty `workspaces` → `null` (no-workspace outcome, FR-003). Callers
 *    redirect to `/no-workspace` in this case.
 * 2. Otherwise read the stored id via {@link readLastOpenedWorkspaceId}
 *    (string-only extraction — a missing key or non-string value is "no
 *    usable record"). If it is present in `workspaces`, resolve to it
 *    (FR-001).
 * 3. Else (no usable stored id, or a stored id no longer in the list —
 *    access revoked) fall back to the first entry in `workspaces`, in the
 *    order the backend returned it — the shell never reorders the list
 *    (FR-002, FR-015).
 *
 * Callers own the route strings (`/w/{id}`, `/no-workspace`); this function
 * only returns the resolved workspace id, or `null`.
 */
export function resolveLanding(
  settings: Record<string, unknown>,
  workspaces: Workspace[]
): string | null {
  if (workspaces.length === 0) {
    return null;
  }

  const stored = readLastOpenedWorkspaceId(settings);
  if (
    stored !== null &&
    workspaces.some((workspace) => workspace.id === stored)
  ) {
    return stored;
  }

  return workspaces[0].id;
}
