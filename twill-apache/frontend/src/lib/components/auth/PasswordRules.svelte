<script lang="ts">
  import { Check, X } from '$lib/components/icons';
  import { m } from '$lib/paraglide/messages';
  import {
    validatePassword,
    type PasswordRuleKey
  } from '$lib/auth/validation/password';

  let { password }: { password: string } = $props();

  const validation = $derived(validatePassword(password));

  const rows: Array<{ key: PasswordRuleKey; label: () => string }> = [
    { key: 'length', label: m.auth_password_rule_length },
    { key: 'upper', label: m.auth_password_rule_upper },
    { key: 'lower', label: m.auth_password_rule_lower },
    { key: 'number', label: m.auth_password_rule_number }
  ];
</script>

{#if password.length > 0}
  <div class="password-rules">
    {#each rows as row (row.key)}
      {@const met = validation.rules[row.key]}
      <div class="rule" class:met>
        {#if met}
          <Check size={11} />
        {:else}
          <X size={11} />
        {/if}
        <span>{row.label()}</span>
      </div>
    {/each}
  </div>
{/if}

<style>
  .password-rules {
    display: flex;
    flex-direction: column;
    gap: 0.3125rem;
    margin-block-end: 0.875rem;
    padding: 0.625rem 0.75rem;
    background: var(--color-surface-alt);
    border: 1px solid var(--color-border-soft);
    border-radius: var(--radius-control);
  }

  .rule {
    display: flex;
    align-items: center;
    gap: 0.375rem;
    font-size: 0.75rem;
    color: var(--color-text-faint);
  }

  .rule :global(svg) {
    flex: none;
    color: var(--color-border);
  }

  .rule.met {
    color: var(--color-text-muted);
  }

  .rule.met :global(svg) {
    color: var(--color-accent);
  }
</style>
