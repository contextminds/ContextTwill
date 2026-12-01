<script lang="ts">
  import { m } from '$lib/paraglide/messages';
  import { getLocale } from '$lib/paraglide/runtime';

  let { fetchedAt = null } = $props<{ fetchedAt?: Date | null }>();

  const formatted = $derived(
    fetchedAt
      ? new Intl.DateTimeFormat(getLocale(), {
          dateStyle: 'medium',
          timeStyle: 'short'
        }).format(fetchedAt)
      : null
  );
</script>

<aside class="staleness-notice" aria-live="polite">
  <strong>{m.platform_stale_notice_title()}</strong>
  <span>
    {formatted
      ? m.platform_stale_notice_with_date({ date: formatted })
      : m.platform_stale_notice_body()}
  </span>
</aside>

<style>
  .staleness-notice {
    display: grid;
    gap: 0.25rem;
    border: 1px solid
      color-mix(in srgb, var(--color-warning) 38%, var(--color-border));
    border-radius: var(--radius-surface);
    background: color-mix(
      in srgb,
      var(--color-warning) 10%,
      var(--color-surface)
    );
    color: var(--color-text);
    padding: 0.85rem 1rem;
    line-height: 1.45;
  }

  .staleness-notice strong {
    font-weight: 800;
  }
</style>
