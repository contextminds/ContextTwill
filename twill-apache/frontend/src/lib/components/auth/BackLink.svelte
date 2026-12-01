<script lang="ts">
  import { resolve } from '$app/paths';
  import type { Pathname } from '$app/types';
  import { ArrowLeft } from '$lib/components/icons';

  let { href, label }: { href: Pathname; label: string } = $props();
</script>

<a class="back-link" href={resolve(href)}>
  <ArrowLeft size={13} />
  <span>{label}</span>
</a>

<style>
  .back-link {
    display: inline-flex;
    align-items: center;
    gap: 0.3125rem;
    margin-block-end: 1.5rem;
    font-size: 0.78125rem;
    font-weight: 700;
    color: var(--color-text-faint);
    text-decoration: none;
  }

  .back-link:hover {
    color: var(--color-text-muted);
  }
</style>
