<script lang="ts">
  import FormBanner from '$lib/components/auth/FormBanner.svelte';
  import { m } from '$lib/paraglide/messages';
  import { runtimeConfiguration } from '$lib/runtime-config';
</script>

{#if runtimeConfiguration.status === 'error'}
  <FormBanner message={m.runtime_config_error()} />
{:else if runtimeConfiguration.status !== 'ready'}
  <FormBanner variant="info" message={m.runtime_config_loading()} />
{/if}
