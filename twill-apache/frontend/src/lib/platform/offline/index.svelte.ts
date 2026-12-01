import { browser } from '$app/environment';
import { apiCacheName } from '$lib/platform/sw/app-cache';
import { SERVED_FROM_HEADER } from '$lib/platform/sw/api-cache';

export type ResponseProvenance = 'live' | 'cache' | 'offline-fallback';

class ConnectivityState {
  online = $state(true);

  setOnline(value: boolean): void {
    this.online = value;
  }
}

export const connectivity = new ConnectivityState();

let initialized = false;

export function initConnectivity(): void {
  if (!browser || initialized) {
    return;
  }

  initialized = true;
  connectivity.setOnline(navigator.onLine);

  window.addEventListener('online', () => connectivity.setOnline(true));
  window.addEventListener('offline', () => connectivity.setOnline(false));
}

export function markFetchSucceeded(): void {
  connectivity.setOnline(true);
}

export function markFetchFailed(): void {
  connectivity.setOnline(false);
}

export function servedFrom(response: Response): ResponseProvenance {
  const marker = response.headers.get(SERVED_FROM_HEADER);

  if (marker === 'cache' || marker === 'offline-fallback') {
    return marker;
  }

  return 'live';
}

export function fetchedAt(response: Response): Date | null {
  if (servedFrom(response) !== 'cache') {
    return null;
  }

  const dateHeader = response.headers.get('date');

  if (!dateHeader) {
    return null;
  }

  const timestamp = Date.parse(dateHeader);
  // eslint-disable-next-line svelte/prefer-svelte-reactivity -- one-shot snapshot of a response header, returned and formatted (StalenessNotice), never mutated; not reactive state.
  return Number.isNaN(timestamp) ? null : new Date(timestamp);
}

export async function clearApiCache(
  cacheStorage: CacheStorage = caches
): Promise<void> {
  await cacheStorage.delete(apiCacheName);
}
