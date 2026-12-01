import type { ConsentRequest } from './types';

function isNonemptyText(value: unknown): value is string {
  return typeof value === 'string' && value.trim().length > 0;
}

function isLifetime(value: unknown): value is number {
  return typeof value === 'number' && Number.isSafeInteger(value) && value > 0;
}

export function parseConsentRequest(value: unknown): ConsentRequest {
  const body = value as Record<string, unknown> | null;
  const options: unknown = body?.lifetime_options_minutes;
  const defaultLifetime = body?.default_lifetime_minutes;

  if (
    !body ||
    !isNonemptyText(body.client_name) ||
    !isNonemptyText(body.client_redirect_host) ||
    !isNonemptyText(body.csrf_token) ||
    !Array.isArray(options) ||
    !options.every(isLifetime) ||
    !isLifetime(defaultLifetime) ||
    !options.includes(defaultLifetime)
  ) {
    throw new Error('Invalid OAuth consent response');
  }

  return {
    clientName: body.client_name,
    lifetimeOptions: [...new Set(options)],
    defaultLifetime,
    csrfToken: body.csrf_token
  };
}

export function parseConsentRedirect(value: unknown): string {
  const url = (value as { redirect_url?: unknown } | null)?.redirect_url;

  if (typeof url === 'string') {
    const { protocol } = new URL(url);
    if (protocol === 'https:' || protocol === 'http:') {
      return url;
    }
  }

  throw new Error('Invalid OAuth consent callback');
}
