import { storageKeys } from '$lib/platform/preferences/index.svelte';

export type SessionStatus = 'unknown' | 'signed-out' | 'signed-in';

class AuthSessionState {
  status = $state<SessionStatus>('unknown');
}

export const session = new AuthSessionState();

export function statusFromToken(token: string | null): SessionStatus {
  return token ? 'signed-in' : 'signed-out';
}

export function readStoredToken(
  storage: Pick<Storage, 'getItem'>
): string | null {
  return storage.getItem(storageKeys.authToken);
}

export function establishSession(
  token: string,
  storage: Pick<Storage, 'setItem'> = window.localStorage
): void {
  storage.setItem(storageKeys.authToken, token);
  session.status = 'signed-in';
}

export function clearSession(
  storage: Pick<Storage, 'removeItem'> = window.localStorage
): void {
  storage.removeItem(storageKeys.authToken);
  session.status = 'signed-out';
}

export function handleStorageEvent(
  event: Pick<StorageEvent, 'key' | 'newValue'>
): void {
  if (event.key !== storageKeys.authToken) {
    return;
  }

  session.status = statusFromToken(event.newValue);
}

let initialized = false;

export function initSession(): void {
  if (typeof window === 'undefined' || initialized) {
    return;
  }

  initialized = true;
  session.status = statusFromToken(readStoredToken(window.localStorage));
  window.addEventListener('storage', handleStorageEvent);
}
