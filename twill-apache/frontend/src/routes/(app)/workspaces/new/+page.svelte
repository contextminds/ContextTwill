<script lang="ts">
  import WorkspaceCreationForm from '$lib/components/workspace-creation/WorkspaceCreationForm.svelte';
  import { m } from '$lib/paraglide/messages';
</script>

<svelte:head>
  <title>{m.workspace_create_action()}</title>
</svelte:head>

<main id="content" class="workspace-creation">
  <WorkspaceCreationForm />
</main>

<style>
  .workspace-creation {
    padding-inline: 1rem;
  }
</style>
