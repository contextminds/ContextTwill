<script lang="ts">
  import { resolve } from '$app/paths';
  import type { Pathname } from '$app/types';

  type Props = {
    label: string;
    href?: Pathname;
    onclick?: () => void;
    [key: string]: unknown;
  };

  let { label, href, onclick, ...rest }: Props = $props();
</script>

{#if href}
  <a class="inline-link" href={resolve(href)} {...rest}>{label}</a>
{:else}
  <button type="button" class="inline-link" {onclick} {...rest}>{label}</button>
{/if}

<style>
  .inline-link {
    display: inline;
    min-height: 0;
    padding: 0;
    border: 0;
    background: none;
    font: inherit;
    font-weight: 500;
    color: var(--color-accent);
    text-decoration: underline;
    text-decoration-color: var(--color-accent-line);
    text-underline-offset: 3px;
    cursor: pointer;
  }
</style>
