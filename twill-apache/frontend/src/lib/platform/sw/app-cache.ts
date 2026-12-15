import { RUNTIME_CONFIG_URL } from '../../runtime-config/url';

export const APP_CACHE_PREFIX = 'twill-app-';
export const APP_SHELL_FALLBACK = '/200.html';
export const APP_SHELL_ENTRY = '/';
export const apiCacheName = 'twill-api';

type ShellUrlInput = {
  base: string;
  build: readonly string[];
  files: readonly string[];
};

export function appCacheName(buildVersion: string): string {
  return `${APP_CACHE_PREFIX}${buildVersion}`;
}

/**
 * Every asset the `install` handler precaches, deduplicated and base-prefixed.
 *
 * `files` is `static/**` copied verbatim by the build, so it also carries any
 * DOTFILE dropped in `static/` — which is always server config, never a client
 * asset. Those are filtered out: precaching one is fatal, because
 * `cacheShellUrl` throws on a non-ok response and an `install` handler that
 * rejects leaves the worker permanently unactivated, i.e. no offline support at
 * all. `static/.htaccess` is the live example — Apache's stock
 * `<FilesMatch "^\.ht">` rule denies it (403) and `vite preview` 404s it.
 */
export function createAppShellUrls({
  base,
  build,
  files
}: ShellUrlInput): string[] {
  return [
    ...new Set([
      withBase(base, APP_SHELL_ENTRY),
      withBase(base, APP_SHELL_FALLBACK),
      ...build.map((url) => withBase(base, url)),
      ...files.filter(isServableAsset).map((url) => withBase(base, url))
    ])
  ].filter((url) => url !== withBase(base, RUNTIME_CONFIG_URL));
}

/** False for any path with a dot-prefixed segment (`/.htaccess`, `/.well-known/x`). */
function isServableAsset(path: string): boolean {
  return !path.split('/').some((segment) => segment.startsWith('.'));
}

export function isAppAssetRequest(
  request: Request,
  cachedUrls: ReadonlySet<string>
): boolean {
  if (request.method !== 'GET') {
    return false;
  }

  const url = new URL(request.url);
  return cachedUrls.has(url.pathname);
}

function withBase(base: string, path: string): string {
  const normalizedPath = path.startsWith('/') ? path : `/${path}`;

  if (!base || normalizedPath.startsWith(`${base}/`)) {
    return normalizedPath;
  }

  return `${base}${normalizedPath}`;
}
