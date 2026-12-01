import { requireSession } from '$lib/auth';

import type { LayoutLoad } from './$types';

export const load: LayoutLoad = ({ url }) => {
  requireSession(`${url.pathname}${url.search}`);
};
