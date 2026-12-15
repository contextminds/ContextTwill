<script lang="ts">
  import { page } from '$app/state';
  import InvitationSignInForm from '$lib/components/auth/InvitationSignInForm.svelte';

  const email = $derived(page.url.searchParams.get('email')?.trim() ?? '');
  const code = $derived(page.url.searchParams.get('code')?.trim() ?? '');
</script>

<svelte:head>
  <meta name="referrer" content="no-referrer" />
</svelte:head>

{#key page.url.search}
  <InvitationSignInForm {email} {code} />
{/key}
