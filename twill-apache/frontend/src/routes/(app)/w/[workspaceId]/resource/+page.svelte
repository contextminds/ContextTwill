<script lang="ts">
  import { replaceState } from '$app/navigation';
  import { resolve } from '$app/paths';
  import { page } from '$app/state';
  import { untrack } from 'svelte';

  import ItemDetailView from '$lib/components/item-detail/ItemDetailView.svelte';
  import { ItemDetailContext } from '$lib/item-detail';
  import { m } from '$lib/paraglide/messages';

  import { readResourceUri } from './resource-uri';
  import type { PageData } from './$types';

  let { data }: { data: Pick<PageData, 'current'> } = $props();

  const workspaceId = $derived(data.current.workspace.id);
  const context = $derived(new ItemDetailContext({ workspaceId }));

  let mountedContext: ItemDetailContext | undefined;
  let resourceUri = $state<string | null>(null);
  let detailRegion: HTMLElement | undefined = $state();

  $effect(() => {
    const currentContext = context;
    // The router tracks full navigations. A shallow replacement can leave its URL
    // pointing at the origin, including when revisiting the entry with browser Forward.
    const routeSearch = page.url.search;
    const browserSearch = window.location.search;
    const uri = readResourceUri(
      browserSearch === routeSearch ? routeSearch : browserSearch
    );

    untrack(() => {
      if (mountedContext === currentContext && resourceUri === uri) return;

      mountedContext = currentContext;
      resourceUri = uri;

      if (uri) {
        void currentContext.mount(uri).catch(() => {
          // authFetch handles session expiry and the context surfaces other request failures.
        });
      }
    });
  });

  function showResourceInAddress(uri: string): void {
    const url = new URL(window.location.href);
    url.searchParams.set('uri', uri);
    const path = resolve(
      `/(app)/w/[workspaceId]/resource?${url.searchParams}${url.hash}`,
      { workspaceId }
    );

    resourceUri = uri;
    replaceState(path, page.state);
    detailRegion?.focus({ preventScroll: true });
  }
</script>

<section
  class="resource-detail"
  aria-label={m.item_detail_region_label()}
  tabindex="-1"
  bind:this={detailRegion}
>
  {#if resourceUri}
    <div class="resource-detail-box">
      <ItemDetailView {context} onNavigate={showResourceInAddress} />
    </div>
  {:else}
    <p class="missing-uri">{m.item_detail_missing_uri()}</p>
  {/if}
</section>

<style>
  .resource-detail {
    min-height: 100%;
    flex-direction: column;
    display: flex;
    background: var(--color-surface);
    align-items: center;
  }

  .resource-detail-box {
    flex: 1 0 auto;
    max-width: 50em;
    width: 100%;
    display: flex;
    flex-direction: column;
  }

  .missing-uri {
    margin: auto;
    padding: 1rem;
    text-align: center;
    color: var(--color-text-muted);
  }
</style>
