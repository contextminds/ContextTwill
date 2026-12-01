import { AUTH_REQUEST_TIMEOUT_MS, authFetch } from '$lib/auth';

import { parseConsentRedirect, parseConsentRequest } from './parse';
import type { ConsentDecision, ConsentRequest, ConsentResult } from './types';

const CONSENT_PATH = '/scripts/oauth/consent.php';
const NO_AUTOMATIC_SESSION_EXPIRY = new Set<number>();

function requestOptions(signal: AbortSignal): RequestInit {
  return {
    mode: 'same-origin',
    credentials: 'same-origin',
    cache: 'no-store',
    signal: AbortSignal.any([
      signal,
      AbortSignal.timeout(AUTH_REQUEST_TIMEOUT_MS)
    ])
  };
}

export async function getConsentRequest(
  requestId: string,
  signal: AbortSignal
): Promise<ConsentResult<ConsentRequest>> {
  const query = new URLSearchParams({ request_id: requestId });
  const response = await fetch(`${CONSENT_PATH}?${query}`, {
    ...requestOptions(signal),
    headers: { Accept: 'application/json' }
  });

  return response.ok
    ? { ok: true, value: parseConsentRequest(await response.json()) }
    : { ok: false, status: response.status };
}

export async function sendConsentDecision(
  requestId: string,
  csrfToken: string,
  decision: ConsentDecision,
  signal: AbortSignal
): Promise<ConsentResult<string>> {
  const init: RequestInit = {
    ...requestOptions(signal),
    method: 'POST',
    headers: {
      Accept: 'application/json',
      'Content-Type': 'application/json'
    },
    body: JSON.stringify({
      request_id: requestId,
      csrf_token: csrfToken,
      ...decision
    })
  };

  // Approval handles session expiry in place. Decline uses the PHP browser binding alone.
  const response =
    decision.decision === 'approve'
      ? await authFetch(CONSENT_PATH, init, {
          sessionExpiryStatuses: NO_AUTOMATIC_SESSION_EXPIRY
        })
      : await fetch(CONSENT_PATH, init);

  return response.ok
    ? { ok: true, value: parseConsentRedirect(await response.json()) }
    : { ok: false, status: response.status };
}
