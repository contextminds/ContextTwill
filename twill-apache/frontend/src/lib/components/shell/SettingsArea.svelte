<script lang="ts">
  import { m } from '$lib/paraglide/messages';
  import { canOpenWorkspaceAdmin, shell } from '$lib/shell';

  /**
   * Settings area body for `/w/[workspaceId]/settings` (FR-011, SC-005,
   * design-notes.md G5 — token-derived rows, no prototype visual).
   *
   * Reads the `shell` store directly (no props, matching the sibling
   * UserIdentity/WorkspaceSwitcher-flyout convention): renders two link rows
   * styled like the shell's nav rows (`--control-dense` height, hover/active
   * tokens).
   *
   * - Personal settings: always shown (frames feature 007, not yet built).
   *   Links to `/w/{workspaceId}/settings/personal` — a placeholder target
   *   007 will create; this component only frames the entry point.
   * - Workspace settings: shown ONLY when
   *   `canOpenWorkspaceAdmin(shell.current.role)` (008 FR-001/FR-009,
   *   research.md D-001, decisions-log.md D-015 — supersedes 003's original
   *   FR-012 for the Editor case; single gating source — never a hand-rolled
   *   role check). Admits `owner`, `admin`, AND `editor`; the label
   *   (`shell_settings_workspace`) is role-invariant. Links to
   *   `/w/{workspaceId}/settings/workspace`, guarded again in that route's
   *   own load (defense in depth, contracts/shell-routes.md). In-page
   *   owner/admin-only content on that route stays gated by
   *   `canManageWorkspace`, unrelated to this entry's visibility.
   *
   * `shell.current` is defensively guarded null (in practice only reachable
   * outside the active shell, same caveat as UserIdentity's role line).
   */
</script>

{#if shell.current}
  {@const workspaceId = shell.current.workspace.id}
  <ul class="settings-area">
    <li>
      <!-- eslint-disable-next-line svelte/no-navigation-without-resolve -- href is a runtime pathname built from the active workspace id (shell.current.workspace.id); resolve() can't type-check a fully dynamic path, and the app has no paths.base to prefix (svelte.config.js) — same precedent as ShellNav.svelte. -->
      <a href="/w/{workspaceId}/settings/personal" class="settings-row">
        <span class="label">{m.shell_settings_personal()}</span>
      </a>
    </li>
    {#if canOpenWorkspaceAdmin(shell.current.role)}
      <li>
        <!-- eslint-disable-next-line svelte/no-navigation-without-resolve -- see the personal-settings link above. -->
        <a href="/w/{workspaceId}/settings/workspace" class="settings-row">
          <span class="label">{m.shell_settings_workspace()}</span>
        </a>
      </li>
    {/if}
  </ul>
{/if}

<style>
  .settings-area {
    display: flex;
    flex-direction: column;
    gap: 0.375rem;
    max-width: 24rem;
    margin: 0;
    padding: 0;
    list-style: none;
  }

  .settings-row {
    display: flex;
    align-items: center;
    height: var(--control-dense);
    padding: 0 0.875rem;
    border: 1px solid var(--color-border);
    border-radius: var(--radius-control);
    background: var(--color-surface);
    color: var(--color-text);
    font-size: 0.8125rem;
    font-weight: 500;
    text-decoration: none;
    transition: background-color 0.1s ease;
  }

  .settings-row:hover {
    background: var(--color-hover);
  }

  .label {
    overflow: hidden;
    white-space: nowrap;
    text-overflow: ellipsis;
  }
</style>
