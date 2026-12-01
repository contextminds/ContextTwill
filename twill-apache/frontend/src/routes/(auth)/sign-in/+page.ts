import { isSafeReturnTo, requireSignedOut } from '$lib/auth';

import type { PageLoad } from './$types';

export const load: PageLoad = async ({ url }) => {
  await requireSignedOut();

  const reason = url.searchParams.get('reason');
  const returnToParam = url.searchParams.get('returnTo');

  return {
    reason: reason === 'expired' ? ('expired' as const) : null,
    returnTo: isSafeReturnTo(returnToParam) ? returnToParam : null
  };
};
