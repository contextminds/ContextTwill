import type { PageLoad } from './$types';

export const load: PageLoad = ({ url }) => ({
  requestId: url.searchParams.get('request_id')
});
