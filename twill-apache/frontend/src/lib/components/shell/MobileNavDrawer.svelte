<script lang="ts">
  import type { Snippet } from 'svelte';
  import { afterNavigate } from '$app/navigation';

  import FormBanner from '$lib/components/auth/FormBanner.svelte';
  import { CircleHalf, List, X } from '$lib/components/icons';
  import { m } from '$lib/paraglide/messages';
  import { preferences } from '$lib/platform/preferences/index.svelte';
  import { changeAppearance } from '$lib/user-settings';

  import ShellSidebar from './ShellSidebar.svelte';

  /**
   * Mobile chrome (design-notes.md §4, shown ≤900px via AppShell's
   * `mobileNav` snippet slot — T031 mounts this): the 52px mobile top bar
   * (hamburger + brand + spacer + compact theme toggle) AND the sliding nav
   * drawer it opens.
   *
   * Single-navigation-landmark rule (T026 coordination): ShellSidebar's root
   * <nav> is the ONLY nav landmark in the tree. This component does not wrap
   * it in a second one — the drawer body renders `<ShellSidebar
   * showBrand={false} .../>` directly, and the whole panel+overlay subtree
   * is removed from the DOM/a11y-tree via `{#if open}` when closed (not
   * display:none — a closed dialog should not exist for AT users, and this
   * also satisfies `getByRole('navigation')` finding nothing at all when the
   * drawer is shut, matching the desktop sidebar's display:none via
   * AppShell's own breakpoint CSS).
   *
   * C5: the drawer header shows the brand logo once; the embedded
   * ShellSidebar suppresses its own brand block via `showBrand={false}`.
   * C8: the theme toggle here drives the same `$lib/platform/preferences`
   * store as the desktop ThemeSwitch — never a per-callsite reimplementation.
   *
   * Persistence (007-user-settings, T024 ext; contracts/preferences-sync.md
   * rule 1 — single write path): this is a signed-in-only surface (mounted
   * only inside the `(app)` workspace shell), so the top-bar theme toggle
   * goes through `changeAppearance` — never the local `setTheme` setter
   * directly. The pipeline applies the value immediately (via 001's setter,
   * which is what `preferences.theme` reflects) and reverts it on a
   * persistence failure; on `{ ok: false }` a dismissible `role="alert"`
   * save-failure notice (`FormBanner`, same FR-012 copy as ShellSidebar's
   * footer toggles) appears beneath the top bar.
   */
  type Props = {
    workspaceId: string;
    currentPath: string;
    /** US2 slot, threaded through to the embedded ShellSidebar. */
    workspaceSwitcher?: Snippet;
    /** US2 slot, threaded through to the embedded ShellSidebar. */
    identity?: Snippet;
  };

  let { workspaceId, currentPath, workspaceSwitcher, identity }: Props =
    $props();

  let open = $state(false);
  let hamburgerEl: HTMLButtonElement | undefined = $state();
  let panelEl: HTMLDivElement | undefined = $state();

  function openDrawer(): void {
    open = true;
  }

  function closeDrawer(): void {
    open = false;
  }

  function handleOverlayClick(): void {
    closeDrawer();
  }

  /**
   * True after a `changeAppearance` call resolves `{ ok: false }` — drives
   * the top-bar save-failure notice. The pipeline has already reverted the
   * visible toggle state by the time this flips; dismissing the notice (or
   * a subsequent successful change) clears it.
   */
  let saveFailed = $state(false);

  async function handleToggleTheme(): Promise<void> {
    const result = await changeAppearance(
      preferences.theme === 'dark' ? 'light' : 'dark'
    );
    saveFailed = !result.ok;
  }

  // Closing on navigation covers every nav-entry click without ShellNav (a
  // pure, currentPath-driven component reused by the desktop sidebar) having
  // to know about the drawer that happens to wrap it.
  afterNavigate(() => {
    closeDrawer();
  });

  const focusableSelector =
    'a[href], button:not([disabled]), input:not([disabled]), select:not([disabled]), textarea:not([disabled]), [tabindex]:not([tabindex="-1"])';

  function handlePanelKeydown(event: KeyboardEvent): void {
    if (event.key === 'Escape') {
      event.preventDefault();
      closeDrawer();
      return;
    }

    if (event.key !== 'Tab' || !panelEl) {
      return;
    }

    const focusable = Array.from(
      panelEl.querySelectorAll<HTMLElement>(focusableSelector)
    );
    if (focusable.length === 0) {
      return;
    }

    const first = focusable[0];
    const last = focusable[focusable.length - 1];
    const active = document.activeElement;

    if (event.shiftKey && active === first) {
      event.preventDefault();
      last.focus();
    } else if (!event.shiftKey && active === last) {
      event.preventDefault();
      first.focus();
    }
  }

  // G6 dialog semantics: focus moves into the panel on open and restores to
  // the hamburger on close; body scroll is locked while open.
  $effect(() => {
    if (!open) {
      return;
    }

    const previousOverflow = document.body.style.overflow;
    document.body.style.overflow = 'hidden';
    panelEl?.focus();

    return () => {
      document.body.style.overflow = previousOverflow;
      hamburgerEl?.focus();
    };
  });
</script>

<div class="mobile-top-bar">
  <button
    type="button"
    class="icon-button"
    bind:this={hamburgerEl}
    aria-label={m.shell_drawer_open()}
    aria-haspopup="dialog"
    aria-expanded={open}
    onclick={openDrawer}
  >
    <List size="1.25rem" aria-hidden="true" />
  </button>

  <img class="logo logo-light" src="/brand/twill-logo-light.png" alt="Twill" />
  <img class="logo logo-dark" src="/brand/twill-logo-dark.png" alt="Twill" />

  <div class="spacer"></div>

  <button
    type="button"
    class="icon-button"
    aria-label={m.shell_theme_toggle()}
    onclick={handleToggleTheme}
  >
    <CircleHalf size="1.125rem" aria-hidden="true" />
  </button>
</div>

{#if saveFailed}
  <div class="notice-slot">
    <FormBanner
      variant="error"
      dismissible
      message={m.settings_save_failed_notice()}
      onDismiss={() => (saveFailed = false)}
    />
  </div>
{/if}

{#if open}
  <button
    type="button"
    class="overlay"
    aria-hidden="true"
    tabindex="-1"
    onclick={handleOverlayClick}
  ></button>

  <div
    class="drawer-panel"
    role="dialog"
    aria-modal="true"
    aria-label={m.shell_drawer_open()}
    tabindex="-1"
    bind:this={panelEl}
    onkeydown={handlePanelKeydown}
  >
    <div class="drawer-header">
      <img
        class="logo logo-light"
        src="/brand/twill-logo-light.png"
        alt="Twill"
      />
      <img
        class="logo logo-dark"
        src="/brand/twill-logo-dark.png"
        alt="Twill"
      />

      <button
        type="button"
        class="icon-button"
        aria-label={m.shell_drawer_close()}
        onclick={closeDrawer}
      >
        <X size="1.125rem" aria-hidden="true" />
      </button>
    </div>

    <div class="drawer-body">
      <ShellSidebar
        {workspaceId}
        {currentPath}
        showBrand={false}
        {workspaceSwitcher}
        {identity}
      />
    </div>
  </div>
{/if}

<style>
  .mobile-top-bar {
    display: flex;
    align-items: center;
    gap: 0.75rem;
    height: 3.25rem;
    padding: 0 1rem;
    background: var(--color-sidebar);
    border-block-end: 1px solid var(--color-border);
  }

  .spacer {
    flex: 1;
  }

  /* Save-failure notice (T024 ext): sits directly beneath the tight top bar,
     matching ShellSidebar's footer notice treatment. FormBanner's own
     margin-block-end is tuned for wider columns; here the surrounding
     padding is enough. */
  .notice-slot {
    padding: 0.5rem 1rem 0;
    background: var(--color-sidebar);
  }

  .notice-slot :global(.banner) {
    margin-block-end: 0;
  }

  .icon-button {
    display: inline-flex;
    flex-shrink: 0;
    align-items: center;
    justify-content: center;
    width: 2.25rem;
    height: 2.25rem;
    min-height: 0;
    padding: 0;
    border: 0;
    border-radius: var(--radius-control);
    background: transparent;
    color: var(--color-text-muted);
    cursor: pointer;
    transition: background-color 0.1s ease;
  }

  .icon-button:hover {
    background: var(--color-hover);
  }

  .logo {
    height: 1.25rem;
    width: auto;
  }

  /* Theme-swapped brand asset (same convention as ShellSidebar). */
  .logo-dark {
    display: none;
  }

  :global([data-theme='dark']) .mobile-top-bar .logo-light,
  :global([data-theme='dark']) .drawer-panel .logo-light {
    display: none;
  }

  :global([data-theme='dark']) .mobile-top-bar .logo-dark,
  :global([data-theme='dark']) .drawer-panel .logo-dark {
    display: block;
  }

  .overlay {
    position: fixed;
    inset: 0;
    z-index: 40;
    border: 0;
    padding: 0;
    background: var(--color-overlay);
    cursor: pointer;
  }

  .drawer-panel {
    position: fixed;
    inset-block: 0;
    inset-inline-start: 0;
    z-index: 41;
    display: flex;
    flex-direction: column;
    width: 16.25rem;
    background: var(--color-sidebar);
    border-inline-end: 1px solid var(--color-border);
  }

  .drawer-header {
    display: flex;
    flex-shrink: 0;
    align-items: center;
    gap: 0.5rem;
    height: 3.25rem;
    padding: 0 0.75rem 0 1rem;
    border-block-end: 1px solid var(--color-border);
  }

  .drawer-header .icon-button {
    margin-inline-start: auto;
  }

  .drawer-body {
    flex: 1;
    min-height: 0;
    overflow-y: auto;
  }

  /* Drawer nav rows size up to --touch-target (design-notes.md acceptance
     criteria), overriding ShellSidebar/ShellNav's desktop --control-dense
     density for this embedding only. */
  .drawer-body :global(.nav-item) {
    height: var(--touch-target);
  }
</style>
