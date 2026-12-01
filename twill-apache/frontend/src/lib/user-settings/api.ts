/**
 * Sanctioned caller for `POST /api/user` — the account updater for nick, locale and
 * password (feature 007-user-settings). Contract: `specs/007-user-settings/contracts/
 * backend-usage.md` § "POST /api/user — update account (nick / locale / password)".
 *
 * `updateUser` is the ONLY function in the app that calls this endpoint (single write
 * path — `specs/007-user-settings/contracts/preferences-sync.md` rule 1); callers
 * enforce the "one field per user action" discipline themselves — this module just
 * sends whatever fields it is given.
 */

import { authFetch } from '$lib/auth';

import { parseErrorBody } from './parse';

/**
 * Typed failure for `updateUser`. `status` and `code` (when the backend's `Error`
 * envelope parses) are for UI mapping; `message` carries the backend's raw text for
 * logging only — the UI shows localized catalog copy, never this string.
 */
export class UpdateUserError extends Error {
  readonly status: number;
  readonly code?: string;

  constructor(status: number, code?: string, message?: string) {
    super(message ?? `POST /api/user failed with status ${status}`);
    this.name = 'UpdateUserError';
    this.status = status;
    this.code = code;
  }
}

/**
 * `POST /api/user` — updates the signed-in account. Only the provided fields are
 * sent (`application/x-www-form-urlencoded`); omitted fields are left untouched by
 * the backend. There is no current-password field (spec Clarifications 2026-07-10).
 *
 * - `200` response is `NoData` (text/plain) — this never calls `.json()` on success,
 *   it just resolves `undefined`.
 * - Non-200 reads the body (`.json().catch(() => null)`), narrows it through the
 *   leaf `parseErrorBody`, and throws `UpdateUserError(status, code?, message?)`.
 * - `401` is handled by `authFetch`, which redirects to sign-in and throws
 *   `SessionExpiredError` before this function sees the response. A `403` remains a normal
 *   authorization failure and is surfaced as `UpdateUserError`.
 */
export async function updateUser(fields: {
  nick?: string;
  locale?: 'cs' | 'en';
  password?: string;
}): Promise<void> {
  const body = new URLSearchParams();

  if (fields.nick !== undefined) {
    body.set('nick', fields.nick);
  }

  if (fields.locale !== undefined) {
    body.set('locale', fields.locale);
  }

  if (fields.password !== undefined) {
    body.set('password', fields.password);
  }

  const response = await authFetch('/api/user', {
    method: 'POST',
    headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
    body
  });

  if (!response.ok) {
    const raw = await response.json().catch(() => null);
    const parsed = parseErrorBody(raw);

    throw new UpdateUserError(response.status, parsed?.code, parsed?.message);
  }
}
