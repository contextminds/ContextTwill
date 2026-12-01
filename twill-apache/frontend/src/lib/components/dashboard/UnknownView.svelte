<script lang="ts">
  /**
   * UnknownView — the generic fallback body for a view whose configured `type` this app version
   * does not recognize (feature 005-knowledge-base-dashboard, T021; contracts/dashboard-page.md
   * "Unknown", FR-017; design-notes.md delta 8 "Fallback view body" — no prototype analog, new
   * design following the state-screen typographic pattern). `Dashboard.svelte` (T023) decides
   * WHEN to mount this component, via `viewKind(view) === 'unknown'`; this component performs no
   * kind check itself.
   *
   * Renders the view's own name/description, an explanatory note that is ALWAYS present
   * (`dashboard_unknown_view_note`), and the view's items as a plain ordered name+type list —
   * NEVER an error, NEVER a blank body, even for zero items (SC-007).
   *
   * Props:
   * - `cfg`: the active `ResolvedConfig`.
   * - `view`: the (unrecognized-kind) resolved view — supplies name/description.
   * - `items`: the view's items to list, CALLER order preserved verbatim (neither sorted nor
   *   deduped here).
   */
  import { resolveText } from '$lib/config';
  import type { ResolvedConfig, ResolvedView } from '$lib/config';
  import type { DashboardItem } from '$lib/dashboard';
  import { currentLanguage } from '$lib/platform';
  import { m } from '$lib/paraglide/messages';

  let {
    cfg,
    view,
    items
  }: {
    cfg: ResolvedConfig;
    view: ResolvedView;
    items: readonly DashboardItem[];
  } = $props();

  const viewName = $derived(
    resolveText(view.name, currentLanguage(), cfg.defaultInterfaceLocale)
  );

  const viewDescription = $derived(
    view.description
      ? resolveText(
          view.description,
          currentLanguage(),
          cfg.defaultInterfaceLocale
        )
      : null
  );

  /** An item's resolved type label: the declared item type's own singular display name,
   *  resolved for the active locale; an undeclared itemTypeId (defensive; e.g. an item whose
   *  type this config doesn't cover) echoes the raw id verbatim (Constitution I/II "never
   *  fabricate", mirrors `itemTypePresentation`'s own raw-id-echo convention). */
  function itemTypeLabel(item: DashboardItem): string {
    const itemTypeId = item.itemTypeIds[0];
    const itemType = cfg.itemTypesById.get(itemTypeId);
    return itemType
      ? resolveText(
          itemType.displayNameSingular,
          currentLanguage(),
          cfg.defaultInterfaceLocale
        )
      : itemTypeId;
  }
</script>

<div class="unknown-view" data-testid="unknown-view">
  <h2 class="unknown-view-name" data-testid="unknown-view-name">{viewName}</h2>
  {#if viewDescription}
    <p class="unknown-view-description" data-testid="unknown-view-description">
      {viewDescription}
    </p>
  {/if}
  <p class="unknown-view-note" data-testid="unknown-view-note">
    {m.dashboard_unknown_view_note()}
  </p>
  <ol class="unknown-view-items" data-testid="unknown-view-items">
    {#each items as item (item.uri)}
      <li class="unknown-view-item" data-testid="unknown-view-item">
        <span class="item-name" data-testid="unknown-view-item-name"
          >{item.name}</span
        >
        <span class="item-type" data-testid="unknown-view-item-type"
          >{itemTypeLabel(item)}</span
        >
      </li>
    {/each}
  </ol>
</div>

<style>
  .unknown-view {
    display: flex;
    flex: 1;
    flex-direction: column;
    gap: 0.75rem;
    max-width: 26rem;
    min-height: 0;
    padding: 1.125rem; /* 18px — dashboard body inner padding, echoes kanban/table scale */
    overflow: auto;
  }

  .unknown-view-name {
    margin: 0;
    color: var(--color-text);
    font-size: 0.875rem; /* 14px — state-screen title scale */
    font-weight: 600;
  }

  .unknown-view-description {
    margin: 0;
    color: var(--color-text-muted);
    font-size: 0.78125rem; /* 12.5px — state-screen body scale */
  }

  .unknown-view-note {
    margin: 0;
    color: var(--color-text-faint);
    font-size: 0.78125rem; /* 12.5px — state-screen body scale */
  }

  .unknown-view-items {
    display: flex;
    flex-direction: column;
    gap: 0.5rem;
    margin: 0;
    padding: 0;
    list-style: none;
  }

  .unknown-view-item {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 0.75rem;
    padding: 0.5rem 0.75rem;
    border: 1px solid var(--color-border);
    border-radius: var(--radius-surface);
    background: var(--color-surface);
  }

  .item-name {
    overflow: hidden;
    color: var(--color-text);
    font-size: 0.8125rem; /* 13px — card-name scale */
    font-weight: 500;
    text-overflow: ellipsis;
    white-space: nowrap;
  }

  .item-type {
    flex-shrink: 0;
    color: var(--color-text-faint);
    font-size: 0.71875rem; /* 11.5px */
  }
</style>
