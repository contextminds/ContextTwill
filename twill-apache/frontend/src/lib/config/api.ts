/**
 * Fetches the active workspace's raw settings document — the ONE backend endpoint this feature
 * touches (spec FR-002a; contracts/backend-usage.md "GET /api/workspace/{workspaceId}/settings").
 * Read-only: no PUT, no conditional GET / ETag handling (that surface belongs to feature 008,
 * which alone writes `kbLanguage.default` — see backend-usage.md "Explicit non-usage").
 *
 * Not a leaf module (research.md D-001, AGENTS.md "Leaf-module rule"): it imports `$lib/auth`
 * (`authFetch`, the 003 idiom) so the request rides feature 001's network-first service-worker
 * API cache, and `$lib/platform` (`servedFrom`/`fetchedAt`) to read the cache-provenance the SW
 * attaches. The raw 200 body is handed back as `unknown` — it only crosses into typed territory
 * through `parse.ts` (the leaf normalization boundary), never here.
 */

import { authFetch } from '$lib/auth';
import { fetchedAt, servedFrom } from '$lib/platform';

/**
 * Outcome of {@link fetchWorkspaceSettings} (contracts/backend-usage.md). `ok: false` covers
 * every retrieval failure this function distinguishes from an invalid CONFIGURATION (FR-002a) —
 * a 403, any other non-200 status, a network error, or a response body that fails to parse as
 * JSON — collapsed to one shape because the config store (T017) treats all of them identically:
 * fall back to a cached copy if one exists, else `unavailable`. `ok: true` carries the raw,
 * not-yet-validated body (`unknown` — see `parse.ts`) plus its cache provenance.
 */
export type WorkspaceSettingsResult =
  | {
      ok: true;
      body: unknown;
      provenance: 'live' | 'cache';
      fetchedAt: Date | null;
    }
  | { ok: false };

/**
 * `GET /api/workspace/{workspaceId}/settings` (contracts/backend-usage.md) via the app's
 * authenticated fetch. `workspaceId` is the `name`-form id — the same one
 * `shell.current.workspace.id` carries (003 seam). Calls `authFetch` with
 * `{ sessionExpiryStatuses: new Set([401]) }`, explicitly matching `authFetch`'s default:
 * a 403 here never clears the session or navigates away.
 *
 * The request init also carries `cache: 'no-store'` (008's T055, Phase 7 Convergence): this
 * endpoint answers with `ETag` + `Last-Modified` but NO `Cache-Control`, so absent this directive
 * the browser applies RFC 9111 §4.2.2 heuristic freshness — and a same-URL PUT does NOT
 * invalidate that cached entry against this backend (measured live against staging). This
 * function is BOTH the settings display read AND, via decisions-log.md D-013, the function
 * feature 008's `saveContentLanguage` reuses for its post-save refetch — so a stale cached GET
 * here silently undoes a just-confirmed save (the content-language selector snapping back to its
 * pre-save value, FR-003). This bypasses only the browser's HTTP cache; the network-first
 * service-worker Cache Storage fallback (below) is unaffected — do not remove this as redundant.
 *
 * - `200` → `{ ok: true, body, provenance, fetchedAt }`. `body` is the parsed JSON, still
 *   `unknown` at this boundary. `provenance` is `'live'` only when {@link servedFrom} reports
 *   `'live'`; every other marker (`'cache'`, `'offline-fallback'`) collapses to `'cache'` — the
 *   store only needs to know "trust this" vs. "show the staleness notice", not which SW path
 *   produced it. `fetchedAt` is whatever {@link fetchedAt} reads off the response (non-null only
 *   for a `'cache'`-marked response carrying a `date` header).
 * - `401` → handled entirely by `authFetch` itself (session clear + sign-in redirect, then it
 *   throws `SessionExpiredError`, caught below); this function never sees the response — the
 *   page is already being left by the time it would return `{ ok: false }`.
 * - `403` → NOT session expiry here (contracts/backend-usage.md 403 row): `authFetch` returns
 *   the response untouched, `response.ok`
 *   is `false`, and this resolves `{ ok: false }` — a retrieval failure only. The session,
 *   chrome, and current route all stay intact.
 * - Any other non-200 status → `{ ok: false }` via the same `!response.ok` path.
 * - A network error (`authFetch`/`fetchImpl` rejecting) or a response body that fails to parse
 *   as JSON → caught below, logged, and returned as `{ ok: false }`.
 *
 * This function never throws — FR-002a's retrieval-failure path is a return value, not an
 * exception — and `{ ok: false }` is NOT a configuration error (that classification is
 * `parse.ts`/`validate.ts`'s job, downstream of a successful `ok: true` fetch).
 *
 * No PUT, no ETag / conditional GET (backend-usage.md "Explicit non-usage" — feature 008's
 * surface, not this one's).
 */
export async function fetchWorkspaceSettings(
  workspaceId: string
): Promise<WorkspaceSettingsResult> {
  try {
    const response = await authFetch(
      `/api/workspace/${encodeURIComponent(workspaceId)}/settings`,
      { cache: 'no-store' },
      { sessionExpiryStatuses: new Set([401]) }
    );

    if (!response.ok) {
      return { ok: false };
    }

    const body = (await response.json()) as unknown;

    return {
      ok: true,
      body,
      provenance: servedFrom(response) === 'live' ? 'live' : 'cache',
      fetchedAt: fetchedAt(response)
    };
  } catch (error) {
    console.error('Failed to fetch workspace settings', error);
    return { ok: false };
  }
}
