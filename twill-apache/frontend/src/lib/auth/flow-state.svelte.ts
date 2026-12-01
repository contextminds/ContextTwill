/**
 * Resend outcome for the two check-email screens (registration verification and
 * password-reset), shared by both flows below. `'failed'` (tasks.md T066, Constitution
 * II) is load-bearing and distinct from `'sent'`: a resend whose response was not `ok`,
 * or whose fetch rejected, must settle here — never into `'sent'` — because `'sent'`
 * drives the "link resent" confirmation and reporting it for a send that did not happen
 * is exactly the falsehood Constitution II forbids. Callers own the branch (`.ok` check
 * / catch) that picks between `'sent'` and `'failed'`; there is no implicit default.
 */
export type ResendState = 'idle' | 'sending' | 'sent' | 'failed';

export type RegistrationFlow = {
  email: string;
  password: string;
  nick?: string;
  resendState: ResendState;
};

class RegistrationFlowState {
  current = $state<RegistrationFlow | null>(null);
}

/**
 * In-memory only (research.md D10) — a page refresh, direct visit, or cross-device open
 * legitimately loses this; the check-email screens degrade gracefully when it's absent.
 */
export const registrationFlow = new RegistrationFlowState();

export function setRegistrationFlow(data: {
  email: string;
  password: string;
  nick?: string;
}): void {
  registrationFlow.current = { ...data, resendState: 'idle' };
}

export function setRegistrationResendState(state: ResendState): void {
  if (registrationFlow.current) {
    registrationFlow.current.resendState = state;
  }
}

export function clearRegistrationFlow(): void {
  registrationFlow.current = null;
}

export type RecoveryFlow = {
  email: string;
  resendState: ResendState;
};

class RecoveryFlowState {
  current = $state<RecoveryFlow | null>(null);
}

/** Same in-memory-only pattern as {@link registrationFlow} (research.md D10). */
export const recoveryFlow = new RecoveryFlowState();

export function setRecoveryFlow(data: { email: string }): void {
  recoveryFlow.current = { ...data, resendState: 'idle' };
}

export function setRecoveryResendState(state: ResendState): void {
  if (recoveryFlow.current) {
    recoveryFlow.current.resendState = state;
  }
}

export function clearRecoveryFlow(): void {
  recoveryFlow.current = null;
}
