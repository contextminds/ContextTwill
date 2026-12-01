<script lang="ts">
  import { isPersonalSettingsActive, SHELL_MENU } from '$lib/shell';

  /**
   * Renders (a filtered slice of) the SHELL_MENU registry as workspace-scoped
   * links (T026, closes T018). Deliberately reads no `$app/state` — the
   * current path is supplied by the caller (ShellSidebar/MobileNavDrawer) so
   * this component stays a pure prop → markup mapping, easy to test and to
   * reuse in both the desktop sidebar and the mobile drawer (design-notes.md
   * §2.4/§4).
   *
   * Active-state semantics (contracts/shell-routes.md "Navigation semantics"):
   * the home entry (`/w/{id}`) is active by EXACT match; every other entry is
   * active by path-PREFIX match, so a deep page under a section
   * (`/w/{id}/documents/x/y`) keeps that section's nav item highlighted, and
   * `/w/{id}/settings/workspace` highlights the Settings entry. The Settings
   * entry's href now points straight at `/settings/workspace`, but its
   * active match still uses the broader `/w/{id}/settings` base, since the
   * bare `/settings` index remains a real fallback page (see
   * `$lib/shell/menu/index.ts`).
   *
   * FR-013 carve-out (007-user-settings Amendment A, Clarifications
   * 2026-07-11): `/w/{id}/settings/personal` is excluded from the Settings
   * entry's prefix match — that route is owned by the sidebar-footer profile
   * control (UserIdentity.svelte), which highlights itself instead, so at
   * most one nav affordance is ever active at a time.
   */
  type Props = {
    workspaceId: string;
    currentPath: string;
    /** Omitted = render every registry entry (used by tests / full-menu callers). */
    placement?: 'nav' | 'footer';
  };

  let { workspaceId, currentPath, placement }: Props = $props();

  const entries = $derived(
    placement
      ? SHELL_MENU.filter((entry) => entry.placement === placement)
      : SHELL_MENU
  );

  function isActive(
    href: string,
    isHome: boolean,
    isSettings: boolean
  ): boolean {
    if (isHome) return currentPath === href;
    if (isSettings) {
      // FR-013 (007-user-settings Amendment A): personal settings is owned
      // by the UserIdentity profile control, not by this Settings entry —
      // subtract it so the two nav affordances never both light up.
      if (isPersonalSettingsActive(currentPath, workspaceId)) return false;
      // The entry links straight to `/settings/workspace`, but the shared
      // `/settings` index is still a real page (the canOpenWorkspaceAdmin
      // redirect target) — match on that broader base so the entry stays
      // highlighted there too, not just on its own href.
      const settingsBase = `/w/${workspaceId}/settings`;
      return (
        currentPath === settingsBase ||
        currentPath.startsWith(`${settingsBase}/`)
      );
    }
    return currentPath === href || currentPath.startsWith(`${href}/`);
  }
</script>

<ul class="shell-nav">
  {#each entries as entry (entry.id)}
    {@const href = entry.route(workspaceId)}
    {@const active = isActive(
      href,
      entry.id === 'dashboard',
      entry.id === 'settings'
    )}
    <li>
      <!-- eslint-disable svelte/no-navigation-without-resolve -- href is a runtime pathname built by SHELL_MENU's route(workspaceId); resolve() can't type-check a fully dynamic path, and the app has no paths.base to prefix (svelte.config.js). -->
      <a
        {href}
        class="nav-item"
        class:active
        aria-current={active ? 'page' : undefined}
      >
        <span class="icon" aria-hidden="true"
          ><entry.icon size="1.0625rem" /></span
        >
        <span class="label">{entry.labelKey()}</span>
      </a>
      <!-- eslint-enable svelte/no-navigation-without-resolve -->
    </li>
  {/each}
</ul>

<style>
  .shell-nav {
    display: flex;
    flex-direction: column;
    gap: 0.0625rem;
    margin: 0;
    padding: 0;
    list-style: none;
  }

  .nav-item {
    display: flex;
    align-items: center;
    gap: 0.625rem;
    height: var(--control-dense);
    padding: 0 0.6875rem;
    border-radius: var(--radius-control);
    border-inline-start: 2px solid transparent;
    color: var(--color-text-muted);
    font-size: 0.8125rem;
    font-weight: 500;
    text-decoration: none;
    transition: background-color 0.1s ease;
  }

  .nav-item:hover {
    background: var(--color-hover);
  }

  .nav-item.active {
    border-inline-start-color: var(--color-accent);
    background: var(--color-active-bg);
    color: var(--color-accent);
    font-weight: 600;
  }

  .icon {
    display: inline-flex;
    flex: none;
    align-items: center;
    justify-content: center;
  }

  .label {
    overflow: hidden;
    white-space: nowrap;
    text-overflow: ellipsis;
  }
</style>
