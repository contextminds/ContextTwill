import { m } from '$lib/paraglide/messages';

export type AuthEndpoint =
  | 'login'
  | 'user'
  | 'register'
  | 'activate-account'
  | 'login-with-invitation-code'
  | 'reset-password'
  | 'change-password'
  | 'logout';

export type AuthErrorProjection = {
  messageKey: string;
  retriable: boolean;
};

const NETWORK_ERROR: AuthErrorProjection = {
  messageKey: 'auth_error_network',
  retriable: true
};

/**
 * The request reached the server but no response arrived before the caller's bound
 * elapsed — distinct from {@link NETWORK_ERROR}, which means no connection to the server
 * was ever established. See {@link mapAuthTransportError}.
 */
const TIMEOUT_ERROR: AuthErrorProjection = {
  messageKey: 'auth_error_timeout',
  retriable: true
};

const STATUS_TABLE: Partial<
  Record<AuthEndpoint, Record<number, AuthErrorProjection>>
> = {
  login: {
    400: { messageKey: 'auth_error_invalid_credentials', retriable: false }
  },
  register: {
    400: { messageKey: 'auth_error_email_taken', retriable: false },
    403: { messageKey: 'auth_error_registration_denied', retriable: true }
  },
  'activate-account': {
    404: { messageKey: 'auth_error_link_invalid', retriable: false },
    400: { messageKey: 'auth_error_link_invalid', retriable: false }
  },
  'reset-password': {
    400: { messageKey: 'auth_error_reset_request_failed', retriable: false }
  },
  'change-password': {
    404: { messageKey: 'auth_error_link_invalid', retriable: false },
    400: { messageKey: 'auth_error_link_invalid', retriable: false }
  }
};

/**
 * Projects a backend (endpoint, status) pair to a localized, user-safe message.
 * Raw backend `Error.message` is never rendered (research.md D6); `code` is
 * only ever logged for supportability.
 */
export function mapAuthError(
  endpoint: AuthEndpoint,
  status: number | null,
  code?: string
): AuthErrorProjection {
  if (code) {
    console.error(`[auth] ${endpoint} error code: ${code}`);
  }

  if (status === null) {
    return NETWORK_ERROR;
  }

  return STATUS_TABLE[endpoint]?.[status] ?? NETWORK_ERROR;
}

/**
 * Projects a *caught transport-layer* error — i.e. a rejected fetch, never a parsed HTTP
 * response — to the same localized, user-safe projection shape as {@link mapAuthError}.
 * Use this in a `catch` block; use `mapAuthError(endpoint, null)` when a response was
 * received but could not be interpreted.
 *
 * `auth_error_timeout` and `auth_error_network` are deliberately two separate message
 * keys, not one, because they are not the same event from the user's point of view
 * (Constitution II — truthful, situation-appropriate copy): a `TimeoutError` means the
 * request reached the server and the server simply did not answer before the caller's
 * bound elapsed (e.g. `AUTH_REQUEST_TIMEOUT_MS` in `src/lib/auth/api/endpoints.ts`) —
 * telling the user "we can't reach the server" would misstate what happened. Every other
 * rejection (offline, DNS failure, connection refused, CORS, …) never got a response at
 * all, which is what `auth_error_network` actually describes.
 *
 * `AbortSignal.timeout()` — the mechanism used to enforce such a bound — throws a
 * `DOMException` whose `name` is `"TimeoutError"`, **not** `"AbortError"` (verified
 * empirically on Node 24; easy to assume otherwise since the class involved is
 * `AbortSignal`). Any other error shape (including a user/caller-initiated
 * `"AbortError"`) falls through to the network projection. Both projections are
 * `retriable: true` — either way, the caller's next move is simply "try again".
 */
export function mapAuthTransportError(
  endpoint: AuthEndpoint,
  error: unknown
): AuthErrorProjection {
  if (error instanceof DOMException && error.name === 'TimeoutError') {
    return TIMEOUT_ERROR;
  }

  return mapAuthError(endpoint, null);
}

type MessageCatalog = Record<
  string,
  (inputs?: Record<string, string>) => string
>;

/** Resolves a projection's `messageKey` to localized text via the cs/en catalog. */
export function resolveErrorMessage(projection: AuthErrorProjection): string {
  const messages = m as unknown as MessageCatalog;
  return (messages[projection.messageKey] ?? messages.auth_error_network)();
}
