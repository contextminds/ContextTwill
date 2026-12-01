<script lang="ts">
  import WorkspaceLayout from '../+layout.svelte';
  import ResourcePage from './+page.svelte';
  import type { LayoutData } from '../$types';
  import type { PageData } from './$types';

  let { data }: { data: Pick<PageData, 'current'> } = $props();

  const layoutData: LayoutData = $derived({
    current: data.current,
    user: {
      id: data.current.workspace.owner,
      email: 'owner@twill.test',
      nick: 'Test Owner',
      locale: null
    },
    workspaces: [data.current.workspace]
  });
</script>

<WorkspaceLayout data={layoutData}>
  <ResourcePage {data} />
</WorkspaceLayout>
