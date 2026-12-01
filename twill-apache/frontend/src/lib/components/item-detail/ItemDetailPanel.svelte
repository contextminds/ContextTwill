<script lang="ts">
  import { untrack } from 'svelte';
  import SlideOverPanel from '$lib/components/common/SlideOverPanel.svelte';
  import { ItemDetailContext } from '$lib/item-detail';
  import { m } from '$lib/paraglide/messages';

  import ItemDetailView from './ItemDetailView.svelte';

  let {
    workspaceId,
    itemUri,
    onClose
  }: {
    workspaceId: string;
    itemUri: string;
    onClose: () => void;
  } = $props();

  const context = new ItemDetailContext({
    workspaceId: untrack(() => workspaceId)
  });

  $effect(() => {
    void context.mount(itemUri).catch(() => {
      // authFetch handles session expiry and the context surfaces other request failures.
    });
  });

  const currentItemUri = $derived(
    context.state.status === 'ready' ? context.state.item.uri : null
  );
</script>

<SlideOverPanel
  ariaLabel={m.item_detail_region_label()}
  testId="item-detail-panel"
  {onClose}
  focusKey={currentItemUri}
  hostClass="item-detail-clip"
  panelClass="item-detail-panel"
>
  <ItemDetailView {context} {onClose} />
</SlideOverPanel>
