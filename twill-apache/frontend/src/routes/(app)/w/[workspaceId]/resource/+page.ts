import type { PageLoad } from './$types';

export const load: PageLoad = () => {
  return { title: 'shell_page_title_resource' as const };
};
