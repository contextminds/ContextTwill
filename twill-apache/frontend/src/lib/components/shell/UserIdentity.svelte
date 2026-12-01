<script lang="ts">
  import { SignOut } from '$lib/components/icons';
  import { m } from '$lib/paraglide/messages';
  import {
    isPersonalSettingsActive,
    personalSettingsRoute,
    roleLabel,
    shell,
    signOut
  } from '$lib/shell';

  /**
   * Sidebar-footer identity row (design-notes.md §2 item 5, C2, FR-008/010).
   * Reads the shell store directly (no props, matching the sibling
   * EmptyStateNoWorkspace convention) — mounts inside ShellSidebar's
   * identity slot, alongside WorkspaceSwitcher, off the same store.
   *
   * Display name = `shell.user?.nick || shell.user?.email` (FR-008 fallback);
   * the two-letter avatar monogram derives from whichever string wins that
   * fallback. Role subtitle = `roleLabel(shell.current.role)` in its own
   * mono-styled node, distinct from the name line (C2: no invented free-text
   * title glued on) — omitted entirely when there is no active workspace
   * (`shell.current` null), which in practice only happens outside the
   * active shell (defensive guard, not a designed empty-state variant).
   *
   * 007-user-settings (T013, research.md D-001 entry point (b)): the
   * monogram + name/role block is itself a navigation affordance — a plain
   * `<a href="/w/{workspaceId}/settings/personal">` (same dynamic-route
   * convention as SettingsArea/ShellNav) wrapping the avatar and text block.
   * No explicit `aria-label`: the avatar stays `aria-hidden="true"`
   * (decorative monogram) so the link's accessible name derives from its
   * visible text content alone — name + role, e.g. "Alice Owner". This
   * keeps the name non-empty AND, critically, distinct from SettingsArea's
   * "Personal settings"/"Workspace settings" rows: an earlier version used
   * `aria-label={m.shell_page_title_personal_settings()}` here, which
   * collided with SettingsArea's identically-labelled row and broke
   * `getByRole('link', { name: 'Personal settings' })` strict-mode lookups
   * (e2e/shell-identity-role.e2e.ts). The Sign-out `<button>` remains a
   * separate, sibling control — signOut() behavior is unchanged.
   *
   * 007-user-settings Amendment A (T-A2, Clarifications 2026-07-11, FR-013):
   * the identity link is itself a selectable nav item. The optional
   * `currentPath` prop — threaded in from ShellSidebar the same way it feeds
   * ShellNav, i.e. a plain string rather than reading `$app/state`, to stay
   * test-friendly and reusable from MobileNavDrawer — drives an `active`
   * state (aria-current="page" + `.active` styling, matching ShellNav's
   * `.nav-item.active` treatment) whenever it points at (or under) this
   * workspace's personal-settings route. Defaults to `''`, which never
   * matches, so every pre-existing no-prop render/test stays inactive.
   */

  type Props = {
    /** Current pathname; defaults to `''` (no active state). */
    currentPath?: string;
  };

  let { currentPath = '' }: Props = $props();

  const displayName = $derived(shell.user?.nick || shell.user?.email || '');
  const roleText = $derived(
    shell.current ? roleLabel(shell.current.role) : null
  );
  const initials = $derived(computeInitials(displayName));
  const active = $derived(
    !!shell.current &&
      isPersonalSettingsActive(currentPath, shell.current.workspace.id)
  );

  function computeInitials(source: string): string {
    const trimmed = source.trim();
    if (!trimmed) return '';
    return trimmed.slice(0, 2).toUpperCase();
  }

  // Fire-and-forget: signOut() clears the session and navigates away
  // (Promise<never> on success — nothing to await here; a rejection only
  // happens if the local teardown itself throws, which is out of this
  // component's scope to surface). Same pattern as EmptyStateNoWorkspace.
  function handleSignOut() {
    void signOut();
  }
</script>

<div class="user-identity">
  {#if shell.current}
    {@const workspaceId = shell.current.workspace.id}
    <!-- eslint-disable svelte/no-navigation-without-resolve -- href is a runtime pathname built from the active workspace id (shell.current.workspace.id); resolve() can't type-check a fully dynamic path, and the app has no paths.base to prefix (svelte.config.js) — same precedent as ShellNav.svelte / SettingsArea.svelte. -->
    <a
      href={personalSettingsRoute(workspaceId)}
      class="identity-link"
      class:active
      aria-current={active ? 'page' : undefined}
    >
      <div class="avatar" aria-hidden="true">{initials}</div>

      <div class="text-block">
        <span class="name">{displayName}</span>
        {#if roleText}
          <span class="role">{roleText}</span>
        {/if}
      </div>
    </a>
    <!-- eslint-enable svelte/no-navigation-without-resolve -->
  {:else}
    <div class="avatar" aria-hidden="true">{initials}</div>

    <div class="text-block">
      <span class="name">{displayName}</span>
    </div>
  {/if}

  <button
    type="button"
    class="sign-out"
    aria-label={m.shell_sign_out()}
    onclick={handleSignOut}
  >
    <SignOut size="1rem" aria-hidden="true" />
  </button>
</div>

<style>
  .user-identity {
    display: flex;
    align-items: center;
    gap: 0.625rem;
    padding: 0.3125rem 0.375rem;
  }

  .identity-link {
    display: flex;
    min-width: 0;
    flex: 1;
    align-items: center;
    gap: 0.625rem;
    border-radius: var(--radius-control);
    color: inherit;
    text-decoration: none;
    transition: background-color 0.1s ease;
  }

  .identity-link:hover {
    background: var(--color-hover);
  }

  /* Selected-state treatment (007-user-settings Amendment A, FR-013):
     matches the Figma Make prototype's profile-block selected state
     (App.tsx) — a background wash only, no accent inline-start rail and no
     name recoloring. Deliberately unlike ShellNav's `.nav-item.active`,
     which does get the rail; the profile block is a different, simpler
     selected treatment in the prototype. */
  .identity-link.active {
    background: var(--color-active-bg);
  }

  .avatar {
    display: flex;
    flex: none;
    width: 1.875rem;
    height: 1.875rem;
    align-items: center;
    justify-content: center;
    border: 1px solid var(--color-border);
    border-radius: var(--radius-control);
    background: var(--color-surface);
    color: var(--color-accent);
    font-size: 0.6875rem;
    font-weight: 700;
  }

  .text-block {
    display: flex;
    min-width: 0;
    flex: 1;
    flex-direction: column;
  }

  .name {
    overflow: hidden;
    color: var(--color-text);
    font-size: 0.78rem;
    font-weight: 600;
    text-overflow: ellipsis;
    white-space: nowrap;
  }

  .role {
    overflow: hidden;
    color: var(--color-text-faint);
    font-family: var(--font-mono);
    font-size: 0.625rem;
    text-overflow: ellipsis;
    white-space: nowrap;
  }

  .sign-out {
    display: inline-flex;
    flex: none;
    align-items: center;
    justify-content: center;
    width: 1.75rem;
    height: 1.75rem;
    min-height: 0;
    padding: 0;
    border: 0;
    border-radius: var(--radius-control);
    background: transparent;
    color: var(--color-text-faint);
    cursor: pointer;
    transition: color 0.1s ease;
  }

  .sign-out:hover {
    color: var(--color-text-muted);
  }
</style>
