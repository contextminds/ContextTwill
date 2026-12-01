<script lang="ts">
  /**
   * DashboardState — the five non-populated renderings for the workspace dashboard body
   * (feature 005-knowledge-base-dashboard, T022; extended by T036 for `noMatch`; design-notes.md
   * "State screens"; contracts/dashboard-page.md "States" table): `kbEmpty` (centered copy + an
   * accent upload call-to-action linking to the existing upload route), `noViews`
   * (admin-pointing copy — the workspace declares no dashboard views), `noMatch` (US2/FR-015 —
   * the SAME centered title+body shape as `kbEmpty`/`noViews`, but the body names the active
   * view's currently non-default filters as the cause), `error` (message + a retry control that
   * re-runs the same pipeline, D-013), and `truncation` (a non-blocking notice ONLY — D-012:
   * it coexists with a populated view rather than replacing the body, so it renders none of
   * the title/body/cta/retry shape the other four share).
   *
   * `Dashboard.svelte` (T023/T036) decides WHICH `kind` to mount, from the T018/T034 store's
   * state machine (data-model.md §4) — this component performs no state-machine logic and reads
   * no store itself; every string is catalog copy, and `workspaceId`/`onRetry`/`activeFilters`
   * are its only caller-supplied dynamic bits. Unlike `kbEmpty`/`noViews`/`error` (whole-dashboard
   * replacements), `Dashboard.svelte` mounts `noMatch` WITHIN the active view's body only — the
   * switcher and `ViewControls` stay mounted alongside it (contracts/dashboard-page.md States
   * table "per-view message") — that distinction belongs to `Dashboard.svelte`, not this
   * component, which renders identically regardless of what surrounds it.
   *
   * Props:
   * - `kind`: which state to render.
   * - `workspaceId`: required in practice only for `kind: 'kbEmpty'` — builds the upload CTA's
   *   `href="/w/{workspaceId}/upload"` (verbatim interpolation, matching every other
   *   `/w/{workspaceId}/...` route reference in this codebase); ignored for every other kind
   *   (optional, mirroring `EmptyState.svelte`'s/`ConfigErrorScreen.svelte`'s own established
   *   per-variant-optional prop convention).
   * - `onRetry`: required in practice only for `kind: 'error'`; invoked with no arguments when
   *   the retry control is activated; ignored for every other kind.
   * - `activeFilters`: required in practice only for `kind: 'noMatch'` — the active view's
   *   currently non-default filter labels, ALREADY resolved to plain display text by the caller
   *   (`Dashboard.svelte`, via `DashboardContext.activeFilters`); this component performs no
   *   further config lookup, only a comma-join for the body's interpolated `filters` param
   *   (defensively `?? []` for the "ignored for every other kind" case); ignored for every other
   *   kind.
   */
  import { UploadSimple, Warning } from '$lib/components/icons';
  import { m } from '$lib/paraglide/messages';

  let {
    kind,
    workspaceId,
    onRetry,
    activeFilters
  }: {
    kind: 'kbEmpty' | 'noViews' | 'error' | 'truncation' | 'noMatch';
    workspaceId?: string;
    onRetry?: () => void;
    activeFilters?: readonly string[];
  } = $props();

  const uploadHref = $derived(`/w/${workspaceId}/upload`);

  function handleRetry(): void {
    onRetry?.();
  }
</script>

<div class="dashboard-state" data-testid="dashboard-state" data-kind={kind}>
  {#if kind === 'kbEmpty'}
    <div class="state-content">
      <h2 class="state-title" data-testid="dashboard-state-title">
        {m.dashboard_empty_kb_title()}
      </h2>
      <p class="state-body" data-testid="dashboard-state-body">
        {m.dashboard_empty_kb_body()}
      </p>
      <!-- eslint-disable svelte/no-navigation-without-resolve -- href is a runtime pathname built from the given workspaceId (the existing upload route); resolve() can't type-check a fully dynamic path, and the app has no paths.base to prefix (svelte.config.js) — same precedent as ShellNav.svelte / UserIdentity.svelte. -->
      <a class="state-cta" data-testid="dashboard-state-cta" href={uploadHref}
        ><UploadSimple
          size={15}
          aria-hidden="true"
        />{m.dashboard_empty_kb_cta()}</a
      >
      <!-- eslint-enable svelte/no-navigation-without-resolve -->
    </div>
  {:else if kind === 'noViews'}
    <div class="state-content">
      <h2 class="state-title" data-testid="dashboard-state-title">
        {m.dashboard_no_views_title()}
      </h2>
      <p class="state-body" data-testid="dashboard-state-body">
        {m.dashboard_no_views_body()}
      </p>
    </div>
  {:else if kind === 'error'}
    <div class="state-content" role="alert">
      <span class="state-icon" aria-hidden="true"><Warning size={24} /></span>
      <h2 class="state-title" data-testid="dashboard-state-title">
        {m.dashboard_error_title()}
      </h2>
      <p class="state-body" data-testid="dashboard-state-body">
        {m.dashboard_error_body()}
      </p>
      <button
        type="button"
        class="state-retry"
        data-testid="dashboard-state-retry"
        onclick={handleRetry}>{m.dashboard_error_retry()}</button
      >
    </div>
  {:else if kind === 'truncation'}
    <p class="state-notice" data-testid="dashboard-state-notice" role="status">
      {m.dashboard_truncated_notice()}
    </p>
  {:else if kind === 'noMatch'}
    <div class="state-content">
      <h2 class="state-title" data-testid="dashboard-state-title">
        {m.dashboard_no_match_title()}
      </h2>
      <p class="state-body" data-testid="dashboard-state-body">
        {m.dashboard_no_match_body({
          filters: (activeFilters ?? []).join(', ')
        })}
      </p>
    </div>
  {/if}
</div>

<style>
  .dashboard-state {
    display: flex;
    flex: 1;
    flex-direction: column;
    min-height: 0;
  }

  .state-content {
    display: flex;
    flex-direction: column;
    align-items: center;
    max-width: 18.75rem; /* 300px — design-notes.md "State screens": centered, maxWidth 300 */
    margin: auto;
    padding: 3rem 1.5rem;
    gap: 0.75rem;
    text-align: center;
  }

  .state-icon {
    /* tokens.md: the error state uses --color-danger for its message accent only */
    display: inline-flex;
    color: var(--color-danger);
  }

  .state-title {
    margin: 0;
    color: var(--color-text);
    font-size: 0.875rem; /* 14px */
    font-weight: 600;
  }

  .state-body {
    margin: 0;
    color: var(--color-text-faint);
    font-size: 0.78125rem; /* 12.5px */
    line-height: 1.5;
  }

  .state-cta {
    display: inline-flex;
    align-items: center;
    gap: 0.375rem;
    padding: 0.5rem 0.875rem; /* 8px 14px — tokens.md call-to-action padding */
    border: 1px solid transparent;
    /* 6px — call-to-action radius, a local step down from --radius-control (tokens.md "Radii") */
    border-radius: 0.375rem;
    background: var(--color-accent);
    color: var(--color-accent-contrast);
    font-size: 0.8125rem; /* 13px */
    font-weight: 600;
    text-decoration: none;
    cursor: pointer;
  }

  .state-cta:hover {
    filter: brightness(1.05);
  }

  .state-cta:focus-visible {
    outline: none;
    box-shadow: var(--focus-ring-accent);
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

  .state-retry:hover {
    background: var(--color-accent-line);
  }

  .state-retry:focus-visible {
    outline: none;
    box-shadow: var(--focus-ring-accent);
  }

  .state-notice {
    box-sizing: border-box;
    width: 100%;
    margin: 0;
    padding: 0.625rem 1.125rem; /* 10px 18px */
    border-block-end: 1px solid var(--color-border);
    background: var(--color-surface-alt);
    color: var(--color-text-muted);
    font-size: 0.75rem; /* 12px */
  }
</style>
