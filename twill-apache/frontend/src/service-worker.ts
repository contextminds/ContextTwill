/// <reference lib="webworker" />

import { base, build, files, version } from '$service-worker';
import {
  APP_CACHE_PREFIX,
  APP_SHELL_FALLBACK,
  apiCacheName,
  appCacheName,
  createAppShellUrls,
  isAppAssetRequest
} from '$lib/platform/sw/app-cache';
import {
  canCacheApiResponse,
  createOfflineFallbackResponse,
  INVITATION_API_PATH,
  isCacheExemptApiRequest,
  isSameOriginApiGet,
  isTeamMembersApiRequest,
  markResponseServedFromCache,
  redactTeamMemberCodes
} from '$lib/platform/sw/api-cache';
import { RUNTIME_CONFIG_URL } from '$lib/runtime-config/url';

const worker = self as unknown as ServiceWorkerGlobalScope;
const cacheName = appCacheName(version);
const appShellUrls = createAppShellUrls({ base, build, files });
const appShellUrlSet = new Set(appShellUrls);

worker.addEventListener('install', (event) => {
  event.waitUntil(
    caches.open(cacheName).then(async (cache) => {
      await Promise.all(appShellUrls.map((url) => cacheShellUrl(cache, url)));
    })
  );
});

worker.addEventListener('activate', (event) => {
  event.waitUntil(
    caches.keys().then(async (cacheNames) => {
      await Promise.all(
        cacheNames
          .filter((existingName) => existingName.startsWith(APP_CACHE_PREFIX))
          .filter((existingName) => existingName !== cacheName)
          .map((existingName) => caches.delete(existingName))
      );
      if (cacheNames.includes(apiCacheName)) {
        await cleanInvitationCache();
      }
    })
  );
});

worker.addEventListener('fetch', (event) => {
  const { request } = event;

  if (request.method !== 'GET') {
    return;
  }

  const url = new URL(request.url);
  if (
    url.origin === worker.location.origin &&
    url.pathname === RUNTIME_CONFIG_URL
  ) {
    return;
  }

  if (request.mode === 'navigate') {
    event.respondWith(networkFirstNavigation(request));
    return;
  }

  if (isSameOriginApiGet(request, worker.location.origin)) {
    event.respondWith(networkFirstApi(request));
    return;
  }

  if (isAppAssetRequest(request, appShellUrlSet)) {
    event.respondWith(cacheFirst(request));
  }
});

async function cacheFirst(request: Request): Promise<Response> {
  const cache = await caches.open(cacheName);
  const cached = await cache.match(request);

  if (cached) {
    return cached;
  }

  return await fetch(request);
}

async function cacheShellUrl(cache: Cache, url: string): Promise<void> {
  const response = await fetch(url);

  if (!response.ok) {
    if (url.endsWith(APP_SHELL_FALLBACK)) {
      return;
    }

    throw new Error(`Failed to cache app shell URL: ${url}`);
  }

  await cache.put(url, response);
}

async function networkFirstNavigation(request: Request): Promise<Response> {
  try {
    return await fetch(request);
  } catch {
    const cache = await caches.open(cacheName);
    const fallback = await cache.match(withBase(APP_SHELL_FALLBACK));
    const entry = await cache.match(withBase('/'));

    return fallback ?? entry ?? Response.error();
  }
}

async function networkFirstApi(request: Request): Promise<Response> {
  if (isCacheExemptApiRequest(request)) {
    try {
      return await fetch(request);
    } catch {
      return createOfflineFallbackResponse();
    }
  }

  const cache = await caches.open(apiCacheName);
  const isTeamMembers = isTeamMembersApiRequest(request);

  try {
    const response = await fetch(request);

    if (canCacheApiResponse(response)) {
      const snapshot = isTeamMembers
        ? await redactTeamMemberCodes(response.clone())
        : response.clone();
      if (snapshot) {
        await cache.put(request, snapshot).catch(() => undefined);
      }
    }

    return response;
  } catch {
    const cached = await cache.match(request);
    const fallback =
      cached && isTeamMembers ? await redactTeamMemberCodes(cached) : cached;
    return fallback
      ? markResponseServedFromCache(fallback)
      : createOfflineFallbackResponse();
  }
}

async function cleanInvitationCache(): Promise<void> {
  const cache = await caches.open(apiCacheName);
  const requests = await cache.keys();
  await Promise.allSettled(
    requests.map(async (request) => {
      if (new URL(request.url).pathname === INVITATION_API_PATH) {
        await cache.delete(request);
      } else if (isTeamMembersApiRequest(request)) {
        const cached = await cache.match(request);
        if (!cached) return;
        const redacted = await redactTeamMemberCodes(cached);
        if (redacted) {
          await cache.put(request, redacted);
        } else {
          await cache.delete(request);
        }
      }
    })
  );
}

function withBase(path: string): string {
  if (!base) {
    return path;
  }

  return path.startsWith(base) ? path : `${base}${path}`;
}

export {};
