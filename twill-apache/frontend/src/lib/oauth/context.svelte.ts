import { clearSession, getCurrentUser, readStoredToken } from '$lib/auth';
import { SERVED_FROM_HEADER } from '$lib/platform/sw/api-cache';

import { getConsentRequest, sendConsentDecision } from './api';
import type { ConsentDecision, ConsentRequest } from './types';

type Phase =
  | 'loading'
  | 'load-failed'
  | 'checking-session'
  | 'session-unavailable'
  | 'sign-in'
  | 'consent'
  | 'ended'
  | 'redirecting';

type ConsentError =
  'load' | 'invalid' | 'expired' | 'session' | 'duration' | 'decision';

export class OAuthConsentState {
  phase = $state<Phase>('loading');
  request = $state.raw<ConsentRequest | null>(null);
  error = $state<ConsentError | null>(null);
  lifetime = $state(0);
  sessionExpired = $state(false);
  pendingDecision = $state<ConsentDecision['decision'] | null>(null);

  private readonly abort = new AbortController();
  private verifiedToken: string | null = null;

  constructor(private readonly requestId: string | null) {}

  dispose(): void {
    this.abort.abort();
  }

  async load(): Promise<void> {
    if (!this.requestId) {
      this.endRequest('invalid');
      return;
    }

    this.phase = 'loading';
    this.error = null;

    try {
      const result = await getConsentRequest(this.requestId, this.abort.signal);
      if (this.abort.signal.aborted) return;

      if (!result.ok) {
        if (result.status === 410) {
          this.endRequest('expired');
        } else if (
          result.status === 403 ||
          result.status === 404 ||
          result.status === 400
        ) {
          this.endRequest('invalid');
        } else {
          this.loadFailed();
        }
        return;
      }

      this.request = result.value;
      this.lifetime = result.value.defaultLifetime;
    } catch {
      if (!this.abort.signal.aborted) this.loadFailed();
      return;
    }

    await this.checkSession();
  }

  async checkSession(): Promise<void> {
    this.phase = 'checking-session';
    this.error = null;
    const token = readStoredToken(window.localStorage);

    if (!token) {
      this.phase = 'sign-in';
      return;
    }

    try {
      const response = await getCurrentUser(token, {
        fetchImpl: (input, init) => fetch(input, { ...init, cache: 'no-store' })
      });
      if (this.abort.signal.aborted) return;

      // A cached identity cannot confirm that an OAuth approval can use this bearer.
      if (
        token !== readStoredToken(window.localStorage) ||
        response.headers.has(SERVED_FROM_HEADER)
      ) {
        this.sessionUnavailable();
      } else if (response.ok) {
        this.signedIn(token);
      } else if (response.status === 401) {
        this.expireSession();
      } else {
        this.sessionUnavailable();
      }
    } catch {
      if (!this.abort.signal.aborted) this.sessionUnavailable();
    }
  }

  signedIn(token: string): void {
    this.verifiedToken = token;
    this.sessionExpired = false;
    this.phase = 'consent';
  }

  async decide(decision: ConsentDecision): Promise<void> {
    if (
      !this.requestId ||
      !this.request ||
      this.pendingDecision ||
      this.phase === 'redirecting'
    ) {
      return;
    }

    if (decision.decision === 'approve') {
      if (
        this.phase !== 'consent' ||
        !this.request.lifetimeOptions.includes(decision.lifetime_minutes)
      ) {
        return;
      }
      if (this.verifiedToken !== readStoredToken(window.localStorage)) {
        await this.checkSession();
        return;
      }
    }

    this.error = null;
    this.pendingDecision = decision.decision;

    try {
      const result = await sendConsentDecision(
        this.requestId,
        this.request.csrfToken,
        decision,
        this.abort.signal
      );
      if (this.abort.signal.aborted) return;

      if (result.ok) {
        window.location.assign(result.value);
        this.phase = 'redirecting';
      } else {
        await this.handleDecisionError(result.status, decision);
      }
    } catch {
      if (!this.abort.signal.aborted) this.error = 'decision';
    } finally {
      this.pendingDecision = null;
    }
  }

  private async handleDecisionError(
    status: number,
    decision: ConsentDecision
  ): Promise<void> {
    if (status === 403 || status === 404) {
      this.endRequest('invalid');
    } else if (status === 410) {
      this.endRequest('expired');
    } else if (status === 401 && decision.decision === 'approve') {
      if (this.verifiedToken === readStoredToken(window.localStorage)) {
        this.expireSession();
      } else {
        await this.checkSession();
      }
    } else if (status === 400 && decision.decision === 'approve') {
      this.error = 'duration';
    } else {
      this.error = 'decision';
    }
  }

  private expireSession(): void {
    clearSession();
    this.verifiedToken = null;
    this.sessionExpired = true;
    this.phase = 'sign-in';
  }

  private endRequest(error: 'invalid' | 'expired'): void {
    this.request = null;
    this.error = error;
    this.phase = 'ended';
  }

  private loadFailed(): void {
    this.error = 'load';
    this.phase = 'load-failed';
  }

  private sessionUnavailable(): void {
    this.error = 'session';
    this.phase = 'session-unavailable';
  }
}
