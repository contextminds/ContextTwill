<script lang="ts">
  import AdminPage from '$lib/components/admin/AdminPage.svelte';

  /**
   * Workspace & team administration route (008-workspace-team-admin, T029;
   * contracts/admin-page.md "Route & entry points"). Mounts `AdminPage`, which owns its own
   * `AdminContext` store (loaded from `shell.current.workspace.id`) and renders the
   * Workspace/Teams/Admins/Ownership section composition per the role matrix — only Teams
   * exists yet (US1); US2 (T037) and US3 (T048) extend the same component.
   *
   * Guard: this route's `+page.ts` load redirects any role that fails
   * `canOpenWorkspaceAdmin` (`owner|admin|editor`, research.md D-001) to `…/settings` before
   * this body ever mounts — this file adds no guard of its own. The shell TopBar
   * (`w/[workspaceId]/+layout.svelte`) already renders this route's page title
   * (`shell_page_title_workspace_settings`, from `+page.ts`'s title-key seam) as the sole
   * `<h1>` — this body must not duplicate it (same rule the T003-era placeholder it replaces
   * already followed); `AdminPage`'s own landmark uses the distinct `wsadmin_page_title`
   * message for its accessible name instead.
   */
</script>

<AdminPage />
