<script lang="ts">
  import SettingsArea from '$lib/components/shell/SettingsArea.svelte';

  /**
   * Settings area (FR-011/012, T051): the TopBar already renders the page
   * title as the sole `<h1>` — this body renders only the settings entry
   * list (personal for everyone; workspace for owner/admin/editor, gated
   * inside SettingsArea via `canOpenWorkspaceAdmin` — 008 FR-001/FR-009,
   * research.md D-001, decisions-log.md D-015, superseding this feature's
   * original `canManageWorkspace`-only FR-012 for the Editor case). Feature
   * 007 owns the personal settings page contents themselves, not this entry
   * list.
   */
</script>

<SettingsArea />
