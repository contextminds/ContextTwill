import type { PageLoad } from './$types';

export const load: PageLoad = ({ params }) => ({
  title: 'shell_page_title_documents' as const,
  documentId: params.documentId
});
