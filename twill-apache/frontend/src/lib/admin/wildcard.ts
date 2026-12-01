/**
 * Client-side syntax gate for the workspace administration add-member field
 * (research.md D-008; data-model.md "Validation rules", row "Member add value";
 * contracts/admin-page.md § Teams "Client-side syntax errors render on the form").
 *
 * LEAF MODULE — zero imports (mirrors `./types.ts`): must be importable from the standalone
 * `tests/live/vitest.config.ts`, which has no SvelteKit runtime and cannot resolve
 * `$lib`/`$app`. Pure functions only.
 */

/** Literal prefix that marks a whole-domain wildcard entry (research.md D-008). */
const WILDCARD_PREFIX = '*@';

/**
 * Backend `Email` schema's `maxLength` (`twill-test/contracts/openapi.yaml` `components.schemas.Email`:
 * `minLength: 1, maxLength: 160, format: email`) — the authority for the plain-email length
 * cap (research.md D-008; data-model.md "Validation rules").
 */
const EMAIL_MAX_LENGTH = 160;

/** Discriminated result of {@link validateMemberInput}. */
export type MemberInputValidation =
  | { valid: true }
  | { valid: false; code: 'invalid-email-or-wildcard' | 'too-long' };

/**
 * True iff `value` starts with the literal wildcard prefix `*@` (research.md D-008;
 * data-model.md "Internal model", `AdminTeamMember.isWildcard` — a display-only derivation
 * applied to already-valid member emails). Does not validate the rest of `value`; a string
 * that merely contains a later `*` (e.g. `a*@b.com`) is NOT a wildcard by this rule — only a
 * leading `*@` counts.
 */
export function isWildcard(value: string): boolean {
  return value.startsWith(WILDCARD_PREFIX);
}

/**
 * Validates the workspace administration add-member field before submit (research.md D-008;
 * data-model.md "Validation rules", row "Member add value"). Accepts either:
 * - a plausible email — `local@domain` shape (single `@`, non-empty non-whitespace local and
 *   domain parts, neither containing the reserved `*` character), at most
 *   {@link EMAIL_MAX_LENGTH} characters (the backend `Email.maxLength`); or
 * - a whole-domain wildcard — the literal `*@` prefix followed by a non-empty, space-free
 *   domain (research.md D-008: "`*@domainname` — literal `*@` prefix + non-empty domain").
 *
 * Returns a discriminated result — never throws, never touches i18n or Paraglide. The caller
 * maps `code` to a localized message: `'invalid-email-or-wildcard'` →
 * `m.wsadmin_error_invalid_email_or_wildcard()`, `'too-long'` → `m.wsadmin_error_name_too_long()`
 * (messages/en.json; messages/cs.json). There are exactly these two codes because there are
 * exactly two `wsadmin_error_*` message keys for this field.
 *
 * The length cap applies only to the plain-email branch: a wildcard's shape requirement is
 * solely "non-empty, space-free domain" (research.md D-008 / data-model.md do not impose a
 * length bound on the wildcard branch).
 */
export function validateMemberInput(value: string): MemberInputValidation {
  if (isWildcard(value)) {
    const domain = value.slice(WILDCARD_PREFIX.length);
    if (domain.length === 0 || /\s/.test(domain)) {
      return { valid: false, code: 'invalid-email-or-wildcard' };
    }
    return { valid: true };
  }

  if (!isPlausibleEmailShape(value)) {
    return { valid: false, code: 'invalid-email-or-wildcard' };
  }

  if (value.length > EMAIL_MAX_LENGTH) {
    return { valid: false, code: 'too-long' };
  }

  return { valid: true };
}

/**
 * True iff `value` is a plausible target for the workspace administration "add admin" /
 * "transfer ownership" single-user email fields (data-model.md "Validation rules", row
 * "Transfer / admin-add target": "plausible email (existence is decided by the backend →
 * FR-006)" — Source: `Email`). Unlike {@link validateMemberInput} (the Team member add field),
 * this predicate NEVER accepts a `*@domain` wildcard shape: both the admin-add and
 * transfer-ownership fields target exactly one existing user, never a whole-domain rule
 * (research.md D-008 contrast) — a wildcard value already fails {@link isPlausibleEmailShape}'s
 * own `*`-excluding character class, so no separate `isWildcard` check is needed here.
 *
 * PROMOTED (not new logic): reuses the same `local@domain` shape check
 * ({@link isPlausibleEmailShape}) and the backend `Email.maxLength` bound
 * ({@link EMAIL_MAX_LENGTH}) `validateMemberInput` already applies on its own plain-email
 * branch, exposed here as its own exported predicate so `AdminsSection`/`OwnershipSection`
 * (T046/T047) can run the identical client-side syntax gate on their single-target email
 * inputs without duplicating the regex/length logic.
 *
 * Returns a plain boolean, never a coded result like {@link MemberInputValidation}: there is
 * exactly one failure mode these callers need to distinguish (empty/malformed/wildcard/
 * too-long all render the SAME local `wsadmin_error_invalid_email` message), unlike the
 * Team-member field's two distinct message keys.
 */
export function isPlausibleEmail(value: string): boolean {
  return isPlausibleEmailShape(value) && value.length <= EMAIL_MAX_LENGTH;
}

/**
 * `local@domain` shape check: exactly one `@`, with non-empty local and domain parts that
 * contain no whitespace and no `*` (the wildcard-prefix character is reserved — a local part
 * starting with `*` without the exact `*@` prefix, e.g. `**@x`, is not a plausible email).
 */
function isPlausibleEmailShape(value: string): boolean {
  return /^[^\s@*]+@[^\s@*]+$/.test(value);
}
