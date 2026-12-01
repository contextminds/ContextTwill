<script lang="ts">
  import Dashboard from '$lib/components/dashboard/Dashboard.svelte';
  import { config } from '$lib/config';

  /**
   * Workspace home route (005-knowledge-base-dashboard, T024;
   * contracts/dashboard-page.md "Route & mounting"). Mounts `Dashboard` bare — no props — it
   * reads `shell.current.workspace.id` and the active `ResolvedConfig` (`$lib/config`) itself,
   * mirroring the `settings/workspace` route's bare `<AdminPage />` convention
   * (`$lib/components/admin/AdminPage.svelte`).
   *
   * Guard: the ancestor `w/[workspaceId]/+layout.svelte` config gate already mounts this
   * route's children only while `config.state.status === 'active'`; this file narrows the
   * same check again defensively, per the contract ("the page still narrows `config.state`
   * itself and renders nothing config-driven outside `active` — no mixed-workspace frames")
   * — a config transition mid-render (e.g. a workspace switch settling into a non-active
   * status) can never leave a stale `Dashboard` mounted for one reactive tick. A non-active
   * config renders nothing here; the ancestor layout owns the actual error/loading UI for
   * that case. `+page.ts`'s `shell_page_title_dashboard` title seam is untouched — the TopBar
   * owns the sole `<h1>`.
   */
</script>

{#if config.state.status === 'active'}
  <Dashboard />
{/if}
