<script lang="ts">
  /**
   * ViewSwitcher — the dashboard's view-switcher strip (feature 005-knowledge-base-dashboard,
   * T023; design-notes.md "View switcher strip"; contracts/dashboard-page.md "View switcher").
   * Renders one pill tab per `cfg.views[]`, in DOCUMENT ORDER verbatim (no sorting/filtering of
   * its own), plus the ACTIVE view's own `description` below the tab row. Purely presentational
   * — takes no store, performs no fetch/navigation: `onSelect` is the caller's
   * (`Dashboard.svelte`) hook into `DashboardContext.setActiveView`.
   *
   * SCOPE BOUNDARY (this file's own CONTRACT-SETTING test, ViewSwitcher.svelte.test.ts):
   * `cfg.views` being EMPTY is the `noViews` STATE (D-007) — `Dashboard.svelte` renders
   * `DashboardState` INSTEAD of this component in that case; this component still degrades
   * gracefully (an empty tablist, never throws) as cheap defensive insurance only.
   * `role="tabpanel"` on the body below the switcher is `Dashboard.svelte`'s concern, not this
   * component's (only `tablist`/`tab` are pinned here) — every tab DOES get a stable
   * `id="view-tab-{view.id}"` so a future `aria-labelledby` on that tabpanel needs no change
   * here.
   *
   * Props:
   * - `cfg`: the active `ResolvedConfig` — `cfg.views` is the tab source, in document order.
   * - `activeViewId`: the `cfg.views[n].id` currently shown — drives `aria-selected` and which
   *   view's `description` renders below the tabs.
   * - `onSelect`: tab-click callback, called with the clicked tab's `view.id` — NEVER fetches or
   *   navigates itself (the caller's `DashboardContext.setActiveView` owns that, incl. no-op'ing
   *   a same-id re-click).
   */
  import { resolveText } from '$lib/config';
  import type { ResolvedConfig } from '$lib/config';
  import { currentLanguage } from '$lib/platform';

  let {
    cfg,
    activeViewId,
    onSelect
  }: {
    cfg: ResolvedConfig;
    activeViewId: string;
    onSelect: (viewId: string) => void;
  } = $props();

  /** The active view's own `description`, resolved for the active locale — `null` when the
   *  active view declares none, or when `activeViewId` doesn't resolve (defensive; the `cfg.views
   *  = []` degenerate case this component's own test pins). */
  const description = $derived.by((): string | null => {
    const activeView = cfg.viewsById.get(activeViewId);
    if (!activeView?.description) {
      return null;
    }
    return resolveText(
      activeView.description,
      currentLanguage(),
      cfg.defaultInterfaceLocale
    );
  });
</script>

<div class="view-switcher" data-testid="view-switcher" role="tablist">
  {#each cfg.views as view (view.id)}
    <button
      type="button"
      class="view-tab"
      data-testid={`view-tab-${view.id}`}
      id={`view-tab-${view.id}`}
      role="tab"
      aria-selected={view.id === activeViewId}
      onclick={() => onSelect(view.id)}
    >
      {resolveText(view.name, currentLanguage(), cfg.defaultInterfaceLocale)}
    </button>
  {/each}
</div>
{#if description !== null}
  <p class="view-switcher-description" data-testid="view-switcher-description">
    {description}
  </p>
{/if}

<style>
  .view-switcher {
    display: flex;
    flex-shrink: 0;
    align-items: center;
    gap: 0.25rem; /* 4px */
    padding: 0.75rem 1.125rem 0.625rem; /* 12px 18px 10px */
    overflow-x: auto;
    border-bottom: 1px solid var(--color-border);
  }

  .view-tab {
    flex-shrink: 0;
    padding: 0.375rem 0.75rem; /* 6px 12px */
    border: 1px solid transparent;
    border-radius: 0.375rem; /* 6px — local step down from --radius-control, tokens.md */
    background: transparent;
    color: var(--color-text-muted);
    font: inherit;
    font-size: 0.78125rem; /* 12.5px */
    font-weight: 500;
    white-space: nowrap;
    cursor: pointer;
  }

  .view-tab:hover {
    background: var(--color-hover);
  }

  .view-tab:focus-visible {
    outline: none;
    box-shadow: var(--focus-ring-accent);
  }

  .view-tab[aria-selected='true'] {
    background: var(--color-accent-soft);
    color: var(--color-accent);
    font-weight: 600;
  }

  .view-switcher-description {
    flex-shrink: 0;
    margin: 0;
    padding: 0.5rem 1.125rem 0; /* marginTop 8, echoes the strip's own inline padding */
    color: var(--color-text-faint);
    font-size: 0.75rem; /* 12px */
  }
</style>
