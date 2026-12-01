<script lang="ts">
  let { heading, subtitle }: { heading: string; subtitle?: string } = $props();
</script>

<div class="form-heading">
  <h1>{heading}</h1>
  {#if subtitle}
    <p class="subtitle">{subtitle}</p>
  {/if}
</div>

<style>
  .form-heading {
    margin-block-end: 1.75rem;
  }

  h1 {
    margin: 0 0 0.375rem;
    font-size: 1.25rem;
    font-weight: 600;
    letter-spacing: -0.02em;
    color: var(--color-text);
  }

  .subtitle {
    margin: 0;
    font-size: 0.84375rem;
    line-height: 1.6;
    color: var(--color-text-faint);
  }
</style>
