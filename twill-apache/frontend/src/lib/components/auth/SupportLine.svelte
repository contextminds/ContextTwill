<script lang="ts">
  import { PUBLIC_SUPPORT_CONTACT } from '$env/static/public';
  import { m } from '$lib/paraglide/messages';

  const isEmail = PUBLIC_SUPPORT_CONTACT.includes('@');
</script>

<p class="support-line">
  {m.auth_support_need_help()}
  {#if isEmail}
    <a href={`mailto:${PUBLIC_SUPPORT_CONTACT}`}>{PUBLIC_SUPPORT_CONTACT}</a>
  {:else}
    {PUBLIC_SUPPORT_CONTACT}
  {/if}
</p>

<style>
  .support-line {
    margin: 1.5rem 0 0;
    text-align: center;
    font-size: 0.75rem;
    line-height: 1.6;
    color: var(--color-text-faint);
  }

  .support-line a {
    font-weight: 500;
    color: var(--color-text-muted);
    text-decoration: underline;
    text-decoration-color: var(--color-border);
    text-underline-offset: 3px;
  }
</style>
