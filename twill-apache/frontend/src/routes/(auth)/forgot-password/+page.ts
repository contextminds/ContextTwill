import { requireSignedOut } from '$lib/auth';

import type { PageLoad } from './$types';

export const load: PageLoad = async () => {
  await requireSignedOut();
};
