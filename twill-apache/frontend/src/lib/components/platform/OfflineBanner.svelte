<script lang="ts">
  import { m } from '$lib/paraglide/messages';

  let { online = true } = $props<{ online?: boolean }>();
</script>

{#if !online}
  <div class="offline-banner" role="status">
    <strong>{m.platform_offline_banner_title()}</strong>
    <span>{m.platform_offline_banner_body()}</span>
  </div>
{/if}

<style>
  .offline-banner {
    display: flex;
    align-items: center;
    justify-content: center;
    gap: 0.5rem;
    width: 100%;
    border-block-end: 1px solid
      color-mix(in srgb, var(--color-warning) 35%, var(--color-border));
    background: color-mix(
      in srgb,
      var(--color-warning) 12%,
      var(--color-surface)
    );
    color: var(--color-text);
    padding: 0.65rem var(--space-page);
    font-size: 0.95rem;
  }

  .offline-banner strong {
    font-weight: 800;
  }

  @media (max-width: 520px) {
    .offline-banner {
      align-items: flex-start;
      flex-direction: column;
    }
  }
</style>
