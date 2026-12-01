<script lang="ts">
  /**
   * EmptyState — reusable, token-styled placeholder for the document list
   * center pane when it has nothing to show (design-notes.md "Document
   * list" → "Empty vs no-match"; contracts/library-page.md). All three
   * variants share the same thin-icon + message layout:
   * - `empty-folder`: the open real folder has zero documents.
   * - `empty-all`: the workspace's whole document library has zero
   *   documents (the "All" special row with nothing under it). Not one of
   *   the prototype's two documented empty states, but the same generic
   *   "nothing here" shape, so it reuses the folder glyph.
   * - `no-match`: documents exist, but the active search/tag filters (US2)
   *   exclude all of them. A Clear-filters button renders only when the
   *   caller supplies `onClearFilters` — `DocumentList` (T029) passes it for
   *   this variant.
   *
   * Props:
   * - `variant`: which message/icon pair to render.
   * - `onClearFilters`: optional no-match action. Ignored for the other two
   *   variants.
   */
  import { m } from '$lib/paraglide/messages';
  import { Folder, MagnifyingGlass } from '$lib/components/icons';
  import ActionButton from '$lib/components/common/ActionButton.svelte';

  let {
    variant,
    onClearFilters
  }: {
    variant: 'empty-folder' | 'empty-all' | 'no-match';
    onClearFilters?: () => void;
  } = $props();

  const message = $derived.by(() => {
    switch (variant) {
      case 'empty-folder':
        return m.library_empty_folder();
      case 'empty-all':
        return m.library_empty_all();
      case 'no-match':
        return m.library_no_match();
    }
  });
</script>

<div class="empty-state">
  {#if variant === 'no-match'}
    <MagnifyingGlass class="icon" aria-hidden="true" />
  {:else}
    <Folder class="icon" aria-hidden="true" />
  {/if}

  <p class="message">{message}</p>

  {#if variant === 'no-match' && onClearFilters}
    <ActionButton data-testid="doc-list-no-match-clear" onclick={onClearFilters}
      >{m.library_search_clear()}</ActionButton
    >
  {/if}
</div>

<style>
  .empty-state {
    display: flex;
    flex: 1;
    flex-direction: column;
    align-items: center;
    justify-content: center;
    gap: 0.75rem;
    padding: 2rem 1.5rem;
    text-align: center;
  }

  .empty-state :global(.icon) {
    width: 2rem;
    height: 2rem;
    color: var(--color-text-faint);
  }

  .message {
    margin: 0;
    max-width: 22rem;
    color: var(--color-text-muted);
    font-size: 0.875rem;
    line-height: 1.5;
  }
</style>
