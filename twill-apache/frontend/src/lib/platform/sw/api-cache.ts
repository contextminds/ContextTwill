export const SERVED_FROM_HEADER = 'X-Twill-Served-From';
export const OFFLINE_FALLBACK_BODY = { error: 'unavailable_offline' } as const;

// Single-use auth GETs with backend side effects (research.md D9): a cached replay would
// fake a burned verification link's success, or fake a server-side sign-out, while offline.
const CACHE_EXEMPT_API_PATHS = ['/api/activate-account', '/api/logout'];

export function isSameOriginApiGet(request: Request, origin: string): boolean {
  if (request.method !== 'GET') {
    return false;
  }

  const url = new URL(request.url);
  return url.origin === origin && url.pathname.startsWith('/api/');
}

export function isCacheExemptApiRequest(request: Request): boolean {
  const url = new URL(request.url);
  return CACHE_EXEMPT_API_PATHS.includes(url.pathname);
}

export function canCacheApiResponse(response: Response): boolean {
  const cacheControl =
    response.headers.get('cache-control')?.toLowerCase() ?? '';
  return response.ok && !cacheControl.includes('no-store');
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
