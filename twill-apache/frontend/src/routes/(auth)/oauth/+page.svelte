<script lang="ts">
  import ConsentPage from '$lib/components/oauth/ConsentPage.svelte';
  import { m } from '$lib/paraglide/messages';

  let { data }: { data: { requestId: string | null } } = $props();
</script>

<svelte:head>
  <title>{m.oauth_heading()} · Twill</title>
</svelte:head>

{#key data.requestId}
  <ConsentPage requestId={data.requestId} />
{/key}
