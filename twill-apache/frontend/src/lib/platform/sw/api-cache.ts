export const SERVED_FROM_HEADER = 'X-Twill-Served-From';
export const OFFLINE_FALLBACK_BODY = { error: 'unavailable_offline' } as const;
export const INVITATION_API_PATH = '/api/login-with-invitation-code';

// These auth requests require a live response. Invitation URLs also carry a credential.
const CACHE_EXEMPT_API_PATHS = [
  '/api/activate-account',
  INVITATION_API_PATH,
  '/api/logout'
];

export function isSameOriginApiGet(request: Request, origin: string): boolean {
  if (request.method !== 'GET') {
    return false;
  }

  const url = new URL(request.url);
  return url.origin === origin && url.pathname.startsWith('/api/');
}

export function isCacheExemptApiRequest(request: Request): boolean {
  const url = new URL(request.url);
  return (
    CACHE_EXEMPT_API_PATHS.includes(url.pathname) ||
    (url.pathname === '/api/user' && request.cache === 'no-store')
  );
}

export function canCacheApiResponse(response: Response): boolean {
  const cacheControl =
    response.headers.get('cache-control')?.toLowerCase() ?? '';
  return response.ok && !cacheControl.includes('no-store');
}

export function isTeamMembersApiRequest(request: Request): boolean {
  const { pathname } = new URL(request.url);
  return /^\/api\/workspace\/[^/]+\/teams\/[^/]+\/members$/.test(pathname);
}

export async function redactTeamMemberCodes(
  response: Response
): Promise<Response | null> {
  const entries: unknown = await response.json().catch(() => null);
  if (!Array.isArray(entries)) return null;

  const members = entries.map((entry: unknown) => {
    if (
      typeof entry !== 'object' ||
      entry === null ||
      !('firstLoginCode' in entry)
    ) {
      return entry;
    }

    const member = { ...entry };
    Reflect.deleteProperty(member, 'firstLoginCode');
    return member;
  });
  const headers = new Headers(response.headers);
  headers.delete('content-encoding');
  headers.delete('content-length');
  headers.delete('etag');

  return new Response(JSON.stringify(members), {
    status: response.status,
    statusText: response.statusText,
    headers
  });
}

export function markResponseServedFromCache(response: Response): Response {
  const headers = new Headers(response.headers);
  headers.set(SERVED_FROM_HEADER, 'cache');

  return new Response(response.body, {
    status: response.status,
    statusText: response.statusText,
    headers
  });
}

export function createOfflineFallbackResponse(): Response {
  return new Response(JSON.stringify(OFFLINE_FALLBACK_BODY), {
    status: 503,
    statusText: 'Service Unavailable',
    headers: {
      'content-type': 'application/json',
      [SERVED_FROM_HEADER]: 'offline-fallback'
    }
  });
}
