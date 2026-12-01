export type { AuthEndpoint, AuthErrorProjection } from './api/errors';
export { mapAuthError, resolveErrorMessage } from './api/errors';
export * from './api/endpoints';
export type { AccessToken, ApiError, User } from './api/types';

export { requireSession, requireSignedOut } from './session/guards';
export {
  authFetch,
  buildSignInUrl,
  redirectToSignIn,
  SessionExpiredError,
  SIGN_IN_PATH,
  type RedirectToSignInOptions
} from './session/auth-fetch';
export {
  clearSession,
  establishSession,
  readStoredToken,
  session,
  type SessionStatus
} from './session/session.svelte';
export { isSafeReturnTo } from './validation/return-to';
