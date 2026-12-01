<script lang="ts">
  import { Eye, EyeSlash } from '$lib/components/icons';
  import { m } from '$lib/paraglide/messages';

  import AuthField from './AuthField.svelte';

  type Props = {
    label: string;
    value?: string;
    [key: string]: unknown;
  };

  let { label, value = $bindable(''), ...rest }: Props = $props();

  let visible = $state(false);
</script>

<AuthField {label} type={visible ? 'text' : 'password'} bind:value {...rest}>
  {#snippet suffix()}
    <button
      type="button"
      class="toggle-visibility"
      aria-label={visible
        ? m.auth_common_hide_password()
        : m.auth_common_show_password()}
      onclick={() => (visible = !visible)}
    >
      {#if visible}
        <EyeSlash size={16} />
      {:else}
        <Eye size={16} />
      {/if}
    </button>
  {/snippet}
</AuthField>

<style>
  .toggle-visibility {
    display: inline-flex;
    align-items: center;
    justify-content: center;
    min-height: 0;
    padding: 0;
    border: 0;
    background: transparent;
    color: var(--color-text-faint);
    cursor: pointer;
  }
</style>
