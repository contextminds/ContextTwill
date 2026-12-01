<script lang="ts">
  import { page } from '$app/state';

  import GraphViewPage from '$lib/components/graph-view/GraphViewPage.svelte';

  import type { PageData } from './$types';

  /**
   * A document's extracted-graph page (openspec change `document-graph-visualizer`, D1).
   * Nested under the config-gated workspace layout, so the resolved configuration — including
   * `features.documentGraphView` — is already active by the time this renders. The TopBar
   * already shows the page title from this route's `+page.ts` title-seam key, so this body must
   * not duplicate it.
   *
   * `workspaceId` comes from the ancestor layout's load data (not the loosely-typed route
   * params), matching the sibling documents page; the document's id is the `documentId` route
   * param (shared with the sibling `[documentId]` source-file route, so SvelteKit sees one
   * parameter name at this level) — which is exactly what makes this address shareable in a
   * bug report. It is read into a local `graphId`, the name the graph feature uses for it.
   *
   * STALE-SELECTION HAZARD (carried-forward review finding): `GraphViewContext.load()` resets
   * only `state`/`documentName` — it never resets `selectedUri`/`showHidden`/`legendTypeId`/
   * `menu`/`popoverUri`/`selectionEpoch` (that store's own header claims a clean start on
   * re-entry, which is true only because of the guard below). SvelteKit reuses a component
   * across a same-route PARAM change by default, so without a guard, following a link from one
   * document's graph straight to another's (`documentId` changes, this `+page.svelte` instance
   * does not) would keep the SAME `GraphViewPage` mount and therefore the SAME
   * `GraphViewContext` — reopening the item-detail panel on `selectedUri`, an item from the
   * PREVIOUS document, over the new one's canvas. Keying the mount on `graphId` forces Svelte to
   * destroy the old `GraphViewPage` (and everything it owns, including its `GraphViewContext`
   * and the `ItemDetailPanel` that stale `selectedUri` would otherwise reopen) and construct a
   * genuinely fresh one whenever the route's document changes — the ONLY change this route makes
   * to satisfy that hazard; `GraphViewPage.svelte`/`context.svelte.ts` are untouched.
   */
  let { data }: { data: Pick<PageData, 'current'> } = $props();

  const workspaceId = $derived(data.current.workspace.id);
  const graphId = $derived(page.params.documentId ?? '');
</script>

{#key graphId}
  <GraphViewPage {workspaceId} {graphId} />
{/key}
