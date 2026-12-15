<script lang="ts">
  import PasswordField from '$lib/components/auth/PasswordField.svelte';
  import PasswordRules from '$lib/components/auth/PasswordRules.svelte';

  let {
    password = $bindable(''),
    confirmation = $bindable(''),
    passwordLabel,
    confirmationLabel,
    mismatchMessage
  }: {
    password?: string;
    confirmation?: string;
    passwordLabel: string;
    confirmationLabel: string;
    mismatchMessage: string;
  } = $props();

  const mismatch = $derived(
    confirmation.length > 0 && confirmation !== password
  );
</script>

<PasswordField
  label={passwordLabel}
  autocomplete="new-password"
  bind:value={password}
/>
<PasswordRules {password} />
<PasswordField
  label={confirmationLabel}
  autocomplete="new-password"
  error={mismatch ? mismatchMessage : undefined}
  bind:value={confirmation}
/>
