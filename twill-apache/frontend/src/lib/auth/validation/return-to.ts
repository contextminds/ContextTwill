/**
 * Same-origin path check for the `returnTo` query param (research.md D5): must be a single
 * leading slash (not `//`, which is protocol-relative) and carry no scheme/host.
 */
export function isSafeReturnTo(value: string | null): boolean {
  if (!value) {
    return false;
  }

  return value.startsWith('/') && !value.startsWith('//');
}
