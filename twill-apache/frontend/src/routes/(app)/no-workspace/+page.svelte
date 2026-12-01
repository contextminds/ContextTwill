<script lang="ts">
  import EmptyStateNoWorkspace from '$lib/components/shell/EmptyStateNoWorkspace.svelte';
</script>

<!--
  `id="content"` here (not on the shared EmptyStateNoWorkspace component) is the
  skip-link target (src/routes/+layout.svelte) — a content landmark, not chrome,
  so FR-003's chrome-less requirement (no sidebar/nav/header) still holds.
-->
<main id="content">
  <EmptyStateNoWorkspace />
</main>
