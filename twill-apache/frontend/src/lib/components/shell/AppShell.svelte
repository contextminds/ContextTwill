<script lang="ts">
  import type { Snippet } from 'svelte';

  type Props = {
    /** Sidebar region content (ShellSidebar). Hidden at and below the sidebar breakpoint. */
    sidebar?: Snippet;
    /** Main-column header (TopBar). */
    topBar?: Snippet;
    /**
     * Mobile chrome seam: mobile top bar + nav drawer (T027 mounts them here).
     * Rendered only at and below the sidebar breakpoint.
     */
    mobileNav?: Snippet;
    /** Page content. The content region owns its own scroll. */
    children: Snippet;
  };

  let { sidebar, topBar, mobileNav, children }: Props = $props();
</script>

<div class="app-shell">
  {#if mobileNav}
    <div class="mobile-nav-region">{@render mobileNav()}</div>
  {/if}

  <div class="shell-body">
    {#if sidebar}
      <aside class="sidebar-region">{@render sidebar()}</aside>
    {/if}

    <div class="main-column">
      {#if topBar}
        {@render topBar()}
      {/if}

      <main id="content" class="content-region">
        {@render children()}
      </main>
    </div>
  </div>
</div>

<style>
  .app-shell {
    display: flex;
    flex-direction: column;
    width: 100%;
    height: 100vh;
    height: 100dvh;
    background: var(--color-bg);
    color: var(--color-text);
    font-family: var(--font-sans);
  }

  .mobile-nav-region {
    display: none;
    flex-shrink: 0;
  }

  .shell-body {
    display: flex;
    flex: 1;
    min-height: 0;
  }

  .sidebar-region {
    display: flex;
    flex-direction: column;
    width: 15rem;
    flex-shrink: 0;
    min-height: 0;
  }

  .main-column {
    display: flex;
    flex-direction: column;
    flex: 1;
    min-width: 0;
    min-height: 0;
  }

  .content-region {
    flex: 1;
    min-height: 0;
    overflow-y: auto;
  }

  /* Sidebar → drawer collapse at --breakpoint-sidebar (56.25rem / 900px).
     Media queries cannot read custom properties, so the token value is
     written literally here (see src/app.css). */
  @media (max-width: 56.25rem) {
    .sidebar-region {
      display: none;
    }

    .mobile-nav-region {
      display: block;
    }
  }
</style>
