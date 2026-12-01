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
  isCacheExemptApiRequest,
  isSameOriginApiGet,
  markResponseServedFromCache
} from '$lib/platform/sw/api-cache';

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
    })
  );
});

worker.addEventListener('fetch', (event) => {
  const { request } = event;

  if (request.method !== 'GET') {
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

  try {
    const response = await fetch(request);

    if (canCacheApiResponse(response)) {
      await cache.put(request, response.clone());
    }

    return response;
  } catch {
    const cached = await cache.match(request);

    if (cached) {
      return markResponseServedFromCache(cached);
    }

    return createOfflineFallbackResponse();
  }
}

function withBase(path: string): string {
  if (!base) {
    return path;
  }

  return path.startsWith(base) ? path : `${base}${path}`;
}

export {};
