import { RUNTIME_CONFIG_URL } from './url';

const RUNTIME_CONFIG_TIMEOUT_MS = 15_000;
const RUNTIME_CONFIG_CACHE = 'twill-runtime-config';
const UNAVAILABLE_STATUSES = new Set([502, 503, 504]);

type RuntimeConfig = {
  protectedOperations: { signUp: boolean; workspaceCreation: boolean };
  backendEmailEnabled: boolean;
};

export async function fetchRuntimeConfig(): Promise<RuntimeConfig | null> {
  let payload: string;
  try {
    const response = await fetch(RUNTIME_CONFIG_URL, {
      cache: 'no-store',
      mode: 'same-origin',
      redirect: 'manual',
      signal: AbortSignal.timeout(RUNTIME_CONFIG_TIMEOUT_MS)
    });
    if (UNAVAILABLE_STATUSES.has(response.status)) return readCachedConfig();
    if (response.status !== 200 || response.redirected) return null;
    payload = await response.text();
  } catch {
    return readCachedConfig();
  }

  const config = parseRuntimeConfig(payload);
  if (config) await saveCachedConfig(config);
  return config;
}

async function readCachedConfig(): Promise<RuntimeConfig | null> {
  try {
    const response = await globalThis.caches?.match(RUNTIME_CONFIG_URL, {
      cacheName: RUNTIME_CONFIG_CACHE
    });
    return response ? parseRuntimeConfig(await response.text()) : null;
  } catch {
    return null;
  }
}

async function saveCachedConfig(config: RuntimeConfig): Promise<void> {
  try {
    const cache = await globalThis.caches?.open(RUNTIME_CONFIG_CACHE);
    await cache?.put(RUNTIME_CONFIG_URL, Response.json(config));
  } catch {
    // A validated network response is still usable when storage is unavailable.
  }
}

function parseRuntimeConfig(payload: string): RuntimeConfig | null {
  let body: unknown;
  try {
    body = JSON.parse(payload);
  } catch {
    return null;
  }

  if (
    typeof body !== 'object' ||
    body === null ||
    !('backendEmailEnabled' in body) ||
    typeof body.backendEmailEnabled !== 'boolean' ||
    !('protectedOperations' in body)
  ) {
    return null;
  }

  const protection = body.protectedOperations;
  if (
    typeof protection !== 'object' ||
    protection === null ||
    !('signUp' in protection) ||
    typeof protection.signUp !== 'boolean' ||
    !('workspaceCreation' in protection) ||
    typeof protection.workspaceCreation !== 'boolean'
  ) {
    return null;
  }

  return {
    protectedOperations: {
      signUp: protection.signUp,
      workspaceCreation: protection.workspaceCreation
    },
    backendEmailEnabled: body.backendEmailEnabled
  };
}
