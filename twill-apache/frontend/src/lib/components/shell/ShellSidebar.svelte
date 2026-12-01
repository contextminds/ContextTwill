<script lang="ts">
  import type { Snippet } from 'svelte';

  import FormBanner from '$lib/components/auth/FormBanner.svelte';
  import { CircleHalf } from '$lib/components/icons';
  import { m } from '$lib/paraglide/messages';
  import { preferences } from '$lib/platform/preferences/index.svelte';
  import { shell } from '$lib/shell';
  import { changeAppearance, changeLanguage } from '$lib/user-settings';

  import ShellNav from './ShellNav.svelte';
  import UserIdentity from './UserIdentity.svelte';
  import WorkspaceSwitcher from './WorkspaceSwitcher.svelte';

  /**
   * Desktop sidebar (design-notes.md §2): brand → WorkspaceSwitcher →
   * "WORKSPACE" section label → nav → footer (theme/language rows, Settings,
   * divider, UserIdentity). T040 mounts both directly off the shell store —
   * WorkspaceSwitcher takes `shell.current.workspace` as a prop (guarded:
   * only rendered while a workspace is active, matching UserIdentity's own
   * `shell.current` guard for the role subtitle); UserIdentity reads `shell`
   * itself and additionally takes this component's own `currentPath` prop
   * (007-user-settings Amendment A, T-A2, FR-013) so its profile-control
   * link can highlight itself as the active nav item on personal settings.
   * The `workspaceSwitcher`/`identity` snippet props survive as optional
   * OVERRIDES only so MobileNavDrawer's existing (currently always-undefined)
   * pass-through props keep type-checking without touching that file; nobody
   * supplies them today, so the direct render below is what actually appears
   * everywhere.
   *
   * Footer theme/language rows (design-notes.md §2.5, G3, C1; T033 fix):
   * presented as nav-item-styled buttons (matching ShellNav's row geometry,
   * not the platform ThemeSwitch/LanguageSwitch segmented-control widgets)
   * but reflecting the SAME `$lib/platform/preferences` store those platform
   * components read — one preferences mechanism, restyled presentation only
   * (never a forked theme/language state). Toggle-to-opposite semantics:
   * each button's visible label names the mode/language it switches TO,
   * flipping after the click (mirrors the prototype's "label flips"
   * behavior, design-notes.md §6).
   *
   * Persistence (007-user-settings, T024; contracts/preferences-sync.md
   * rule 1 — single write path): a click calls `changeAppearance`/
   * `changeLanguage` from `$lib/user-settings`, NOT the local
   * `setTheme`/`setLanguage` setters directly — that pipeline already
   * applies the value immediately (via 001's setters, which is what the
   * buttons' `preferences.theme`/`.language` reads reflect) and reverts it
   * on a persistence failure. On `{ ok: false }` this component reveals a
   * dismissible `role="alert"` save-failure notice (`FormBanner`,
   * `variant="error"` `dismissible`) in the footer — the same FR-012 copy
   * the settings page shows.
   *
   * `currentPath` is a plain string, not read from `$app/state`, so this
   * component (and the ShellNav it wraps) stays test-friendly and reusable
   * from MobileNavDrawer (T027), which embeds the same content.
   */
  type Props = {
    workspaceId: string;
    currentPath: string;
    /**
     * Suppresses the brand block (default true = rendered). MobileNavDrawer
     * (T027) sets this false when embedding ShellSidebar as the drawer body:
     * the drawer's own header already shows the logo once, and the
     * prototype's drawer-renders-brand-twice behavior is a documented bug
     * (design-notes.md C5) — never mirrored here.
     */
    showBrand?: boolean;
    /** Optional override for the WorkspaceSwitcher region; unused today. */
    workspaceSwitcher?: Snippet;
    /** Optional override for the identity row; unused today. */
    identity?: Snippet;
  };

  let {
    workspaceId,
    currentPath,
    showBrand = true,
    workspaceSwitcher,
    identity
  }: Props = $props();

  /**
   * True after a `changeAppearance`/`changeLanguage` call resolves
   * `{ ok: false }` — drives the footer's save-failure notice. The pipeline
   * has already reverted the visible toggle state by the time this flips;
   * dismissing the notice (or a subsequent successful change) clears it.
   */
  let saveFailed = $state(false);

  async function toggleTheme() {
    const result = await changeAppearance(
      preferences.theme === 'dark' ? 'light' : 'dark'
    );
    saveFailed = !result.ok;
  }

  async function toggleLanguage() {
    const result = await changeLanguage(
      preferences.language === 'cs' ? 'en' : 'cs'
    );
    saveFailed = !result.ok;
  }
</script>

<nav class="shell-sidebar">
  {#if showBrand}
    <div class="brand">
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
    </div>
  {/if}

  {#if workspaceSwitcher}
    <div class="switcher-slot">{@render workspaceSwitcher()}</div>
  {:else if shell.current}
    <div class="switcher-slot">
      <WorkspaceSwitcher workspace={shell.current.workspace} />
    </div>
  {/if}

  <p class="section-label">{m.shell_section_workspace()}</p>

  <div class="nav-area">
    <ShellNav {workspaceId} {currentPath} placement="nav" />
  </div>

  <div class="footer">
    <button
      type="button"
      class="nav-item footer-item"
      aria-pressed={preferences.theme === 'dark'}
      onclick={toggleTheme}
    >
      <span class="icon" aria-hidden="true"
        ><CircleHalf size="1.0625rem" /></span
      >
      <span class="label">
        {preferences.theme === 'dark'
          ? m.shell_theme_toggle_to_light()
          : m.shell_theme_toggle_to_dark()}
      </span>
    </button>

    <button
      type="button"
      class="nav-item footer-item"
      aria-pressed={preferences.language === 'cs'}
      onclick={toggleLanguage}
    >
      <span class="icon" aria-hidden="true"></span>
      <span class="label">
        {preferences.language === 'cs'
          ? m.shell_language_toggle_to_english()
          : m.shell_language_toggle_to_czech()}
      </span>
    </button>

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

    <ShellNav {workspaceId} {currentPath} placement="footer" />

    <div class="divider"></div>

    <div class="identity-slot">
      {#if identity}
        {@render identity()}
      {:else}
        <UserIdentity {currentPath} />
      {/if}
    </div>
  </div>
</nav>

<style>
  .shell-sidebar {
    display: flex;
    flex-direction: column;
    height: 100%;
    min-height: 0;
    padding: 1rem 0.75rem;
    background: var(--color-sidebar);
    border-inline-end: 1px solid var(--color-border);
    font-family: var(--font-sans);
    overflow: auto;
  }

  .brand {
    padding: 0.25rem 0.5rem 1rem;
  }

  .logo {
    height: 1.4375rem;
    width: auto;
  }

  /* Theme-swapped brand asset (same convention as EmptyStateNoWorkspace /
     the auth screens). */
  .logo-dark {
    display: none;
  }

  :global([data-theme='dark']) .shell-sidebar .logo-light {
    display: none;
  }

  :global([data-theme='dark']) .shell-sidebar .logo-dark {
    display: block;
  }

  .switcher-slot {
    margin-block-end: 0.25rem;
  }

  .section-label {
    margin: 0;
    padding: 1.25rem 0.625rem 0.5rem;
    font-family: var(--font-mono);
    font-size: 0.625rem;
    font-weight: 500;
    letter-spacing: 0.12em;
    text-transform: uppercase;
    color: var(--color-text-faint);
  }

  .nav-area {
    display: flex;
    flex-direction: column;
  }

  .footer {
    display: flex;
    flex-direction: column;
    gap: 0.125rem;
    margin-block-start: auto;
    padding-block-start: 0.5rem;
  }

  /* Footer theme/language rows (design-notes.md §2.5/G3, T033 fix): the
     `.nav-item` class name/geometry is intentionally the SAME as ShellNav's
     (control-dense height, radius-control, idle text-muted, hover wash) so
     the footer keeps the nav-item rhythm — Svelte scopes this rule to
     ShellSidebar, so there is no collision with ShellNav's own `.nav-item`,
     but MobileNavDrawer's `:global(.nav-item)` touch-target override (drawer
     embedding) still matches these buttons for free. `.footer-item` layers
     the <button>-specific resets a nav `<a>` doesn't need (border/background/
     font/cursor/text-align). */
  .nav-item {
    display: flex;
    align-items: center;
    gap: 0.625rem;
    height: var(--control-dense);
    padding: 0 0.6875rem;
    border-radius: var(--radius-control);
    color: var(--color-text-muted);
    font-size: 0.8125rem;
    font-weight: 500;
    transition: background-color 0.1s ease;
  }

  .nav-item:hover {
    background: var(--color-hover);
  }

  .footer-item {
    width: 100%;
    border: 0;
    background: transparent;
    font-family: inherit;
    text-align: start;
    cursor: pointer;
  }

  .icon {
    display: inline-flex;
    flex: none;
    width: 1.0625rem;
    align-items: center;
    justify-content: center;
  }

  .label {
    overflow: hidden;
    white-space: nowrap;
    text-overflow: ellipsis;
  }

  .divider {
    height: 1px;
    margin: 0.5rem 0.25rem;
    background: var(--color-border);
  }

  /* FormBanner's own `margin-block-end` is tuned for the settings page's
     wider column; in the narrow sidebar footer the surrounding `.footer`
     flex gap is enough, so this slot zeroes it out rather than doubling up. */
  .notice-slot :global(.banner) {
    margin-block-end: 0;
  }
</style>
