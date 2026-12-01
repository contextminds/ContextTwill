<script lang="ts">
  import { m } from '$lib/paraglide/messages';
</script>

<section class="offline-unavailable" aria-live="polite">
  <h2>{m.platform_offline_unavailable_title()}</h2>
  <p>{m.platform_offline_unavailable_body()}</p>
</section>

<style>
  .offline-unavailable {
    display: grid;
    gap: 0.5rem;
    border: 1px solid var(--color-border);
    border-radius: var(--radius-surface);
    background: var(--color-surface);
    box-shadow: var(--shadow-soft);
    padding: clamp(1rem, 4vw, 1.5rem);
  }

  .offline-unavailable h2,
  .offline-unavailable p {
    margin: 0;
  }

  .offline-unavailable h2 {
    font-size: 1.15rem;
  }

  .offline-unavailable p {
    color: var(--color-text-muted);
    line-height: 1.5;
  }
</style>
