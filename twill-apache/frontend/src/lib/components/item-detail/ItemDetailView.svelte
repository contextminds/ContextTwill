<script lang="ts">
  import { config } from '$lib/config';
  import { type ItemDetailContext, visibleNotes } from '$lib/item-detail';
  import { Warning } from '$lib/components/icons';
  import { currentLanguage } from '$lib/platform';
  import { m } from '$lib/paraglide/messages';

  import ItemDetailHeader from './ItemDetailHeader.svelte';
  import ItemDetailSummary from './ItemDetailSummary.svelte';
  import NotesSection from './NotesSection.svelte';
  import PropertyList from './PropertyList.svelte';
  import RelatedItems from './RelatedItems.svelte';

  let {
    context,
    onClose,
    onNavigate
  }: {
    context: ItemDetailContext;
    onClose?: () => void;
    onNavigate?: (uri: string) => void;
  } = $props();

  const panelState = $derived(context.state);
  const cfg = $derived(
    config.state.status === 'active' ? config.state.resolved : null
  );
  let body: HTMLDivElement | undefined = $state();

  function notifyNavigation(uri: string): void {
    if (!onNavigate) return;

    body?.scrollTo({ top: 0 });
    onNavigate(uri);
  }

  function selectRelated(uri: string): void {
    void context.select(uri).catch(() => {
      // authFetch handles session expiry and the context surfaces other request failures.
    });
    notifyNavigation(uri);
  }

  function goBack(): void {
    const targetUri = context.back();
    if (targetUri !== undefined) notifyNavigation(targetUri);
  }
</script>

{#if (panelState.status !== 'ready' || !cfg) && (onClose || context.canGoBack)}
  <ItemDetailHeader
    canGoBack={!onClose && context.canGoBack}
    onBack={goBack}
    {onClose}
  />
{/if}

{#if panelState.status === 'ready' && cfg}
  {@const item = panelState.item}
  <ItemDetailHeader
    {cfg}
    {item}
    canGoBack={context.canGoBack}
    onBack={goBack}
    {onClose}
  />
  <div class="panel-scroller" data-testid="item-detail-body" bind:this={body}>
    <ItemDetailSummary {cfg} {item} />
    <PropertyList {cfg} {item} />
    <NotesSection
      notes={visibleNotes(item.notes, cfg)}
      locale={currentLanguage()}
    />
    <RelatedItems
      state={context.related}
      {cfg}
      locale={currentLanguage()}
      onSelect={selectRelated}
      onFilterChange={(next) => context.setRelatedTypes(next)}
      onLoadMore={() => context.growRelated()}
      onFilterOpen={() => context.loadRelatedBaseline()}
    />
  </div>
{:else if panelState.status === 'unavailable'}
  <div class="state-area">
    <div class="state-content">
      <span class="state-icon" aria-hidden="true"><Warning size={28} /></span>
      <p class="state-body" data-testid="item-detail-unavailable">
        {m.item_detail_unavailable_message()}
      </p>
    </div>
  </div>
{:else if panelState.status === 'error'}
  {@const message = panelState.message}
  {@const retry = panelState.retry}
  <div class="state-area">
    <div class="state-content" role="alert">
      <span class="state-icon danger" aria-hidden="true"
        ><Warning size={28} /></span
      >
      <p class="state-body" data-testid="item-detail-error">{message}</p>
      <button
        type="button"
        class="state-retry"
        data-testid="item-detail-error-retry"
        onclick={retry}>{m.item_detail_error_retry()}</button
      >
    </div>
  </div>
{:else}
  <div
    class="skeleton-area"
    data-testid="item-detail-skeleton"
    aria-hidden="true"
  >
    <span class="skeleton-block skeleton-header"></span>
    <span class="skeleton-block skeleton-line"></span>
    <span class="skeleton-block skeleton-line short"></span>
    <span class="skeleton-block skeleton-line"></span>
  </div>
{/if}

<style>
  .panel-scroller {
    flex: 1;
    min-height: 0;
    overflow-y: auto;
    /* Deliberately NOT `display:flex` — a plain block-flow scroller, so each child's own
           margin-bottom supplies vertical rhythm (design-notes "Body scroller"). A flex column here
           would reproduce the prototype's own hairline-collapse defect on PropertyList's `.rows-box`
           (its `overflow:hidden` resolves `min-height:auto` to 0 inside a flex column — design-notes
           "Prototype defects and gaps"); the guard is simply never opting into flex for this
           scroller. */
    padding: 1rem 1rem 1.75rem; /* 16px 16px 28px */
  }

  .state-area {
    display: flex;
    flex: 1;
    min-height: 0;
    overflow-y: auto;
  }

  .state-content {
    display: flex;
    flex-direction: column;
    align-items: center;
    max-width: 16.25rem; /* 260px — design-notes "State screens" body maxWidth */
    margin: auto;
    padding: 2rem 1.5rem;
    gap: 0.625rem;
    text-align: center;
  }

  .state-icon {
    display: inline-flex;
    color: var(
      --color-text-faint
    ); /* design-notes "State screens": Warning --tw-text-faint */
  }

  .state-icon.danger {
    /* tokens.md: --color-danger is the panel's one real semantic-color surface beyond warning */
    color: var(--color-danger);
  }

  .state-body {
    margin: 0;
    color: var(--color-text-faint);
    font-size: 0.78125rem; /* 12.5px */
    line-height: 1.6;
  }

  .state-retry {
    padding: 0.5rem 1rem;
    border: 1px solid var(--color-accent-line);
    border-radius: var(--radius-control);
    background: var(--color-accent-soft);
    color: var(--color-accent);
    font: inherit;
    font-weight: 600;
    cursor: pointer;
  }

  .state-retry:focus-visible {
    outline: none;
    box-shadow: var(--focus-ring-accent);
  }

  .skeleton-area {
    display: flex;
    flex: 1;
    min-height: 0;
    flex-direction: column;
    gap: 0.625rem;
    padding: 0 0.875rem 1rem;
    overflow: hidden;
  }

  .skeleton-block {
    flex-shrink: 0;
    border-radius: var(--radius-surface);
    background: var(--color-surface-alt);
    animation: item-detail-skeleton-pulse 1.4s ease-in-out infinite;
  }

  .skeleton-header {
    width: 70%;
    height: 1.75rem;
  }

  .skeleton-line {
    width: 100%;
    height: 1.125rem;
  }

  .skeleton-line.short {
    width: 60%;
  }

  .skeleton-block:nth-child(2) {
    animation-delay: 0.15s;
  }

  .skeleton-block:nth-child(3) {
    animation-delay: 0.3s;
  }

  .skeleton-block:nth-child(4) {
    animation-delay: 0.45s;
  }

  @keyframes item-detail-skeleton-pulse {
    0%,
    100% {
      opacity: 0.6;
    }
    50% {
      opacity: 1;
    }
  }

  @media (prefers-reduced-motion: reduce) {
    .skeleton-block {
      animation: none;
    }
  }
</style>
