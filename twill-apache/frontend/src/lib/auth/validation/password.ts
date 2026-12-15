export type PasswordRuleKey = 'length' | 'upper' | 'lower' | 'number';

export type PasswordValidation = {
  rules: Record<PasswordRuleKey, boolean>;
  valid: boolean;
};

const MIN_LENGTH = 12;
const MAX_LENGTH = 256;

/**
 * FR-016 client-side password strength gate (data-model.md § PasswordPolicy): the backend
 * only enforces 1–256 chars, so this rule is the SC-005 gate. Character classes are ASCII
 * per the spec's wording — non-ASCII letters count toward length only.
 */
export function validatePassword(password: string): PasswordValidation {
  const rules: Record<PasswordRuleKey, boolean> = {
    length: password.length >= MIN_LENGTH && password.length <= MAX_LENGTH,
    upper: /[A-Z]/.test(password),
    lower: /[a-z]/.test(password),
    number: /[0-9]/.test(password)
  };

  return { rules, valid: Object.values(rules).every(Boolean) };
}

export function isPasswordPairValid(
  password: string,
  confirmation: string
): boolean {
  return password === confirmation && validatePassword(password).valid;
}
