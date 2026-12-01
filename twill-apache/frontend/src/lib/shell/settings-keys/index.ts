/**
 * Helpers for the `lastOpenedWorkspaceId` key in the shared, schema-less
 * `/api/user/settings` document (feature 003-workspace-shell-navigation) —
 * normative semantics in specs/003-workspace-shell-navigation/contracts/backend-usage.md
 * § "`lastOpenedWorkspaceId` — user-settings key contract" (research.md D3).
 *
 * Layering (backend-usage.md rule 1): `getUserSettings` (T009) owns
 * non-200/non-object-body normalization to `{}`; this module owns the
 * missing-key/non-string check on the already-fetched document. The landing
 * resolver (T023) owns the accessible-workspace-list membership check.
 */

import { getUserSettingsStrict, putUserSettings } from '../api';

/**
 * Extracts the stored last-opened workspace id from an already-fetched
 * settings document (rule 1). Returns the id only when the top-level value
 * is a string; a missing key, or a non-string value (number/object/array/
 * null), is "no usable record" — `null`, matching the shell's `| null`
 * convention. Pure: performs no fetch of its own.
 */
export function readLastOpenedWorkspaceId(
  settings: Record<string, unknown>
): string | null {
  const value = settings.lastOpenedWorkspaceId;

  return typeof value === 'string' ? value : null;
}

/**
 * Persists the last-opened workspace id via a STRICT read-merge-write (rule
 * 2, hardened by specs/007-user-settings/contracts/backend-usage.md § 003
 * writer hardening): GET the current document via `getUserSettingsStrict`
 * (shared with 007's `theme` read-merge-write — see `T017 — strict settings
 * read home` in specs/007-user-settings/decisions-log.md), which REJECTS on
 * a failed read instead of `getUserSettings`'s `{}`-normalization. On a
 * failed read the write is skipped entirely — the rejection propagates
 * unhandled to the caller's existing fire-and-forget `.catch`, so a
 * transient read failure can never merge-write onto a fabricated `{}` and
 * silently wipe sibling keys (007's `theme`, future 011 keys). On a
 * successful read, shallow-merge `{ lastOpenedWorkspaceId: id }` into a COPY
 * of it (the fetched document is never mutated), then PUT the whole merged
 * document — PUT replaces the document, so dropping other features' keys is
 * a defect.
 *
 * Fire-and-forget per rule 3: callers never await this to avoid blocking
 * navigation on the write; a failed `putUserSettings` (throws
 * `ShellApiError`) is left to the caller's fire-and-forget wrapper to log —
 * it naturally retries on the next activation and must never crash
 * navigation.
 */
export async function persistLastOpenedWorkspaceId(
  workspaceId: string
): Promise<void> {
  const current = await getUserSettingsStrict();
  const merged = { ...current, lastOpenedWorkspaceId: workspaceId };

  await putUserSettings(merged);
}
