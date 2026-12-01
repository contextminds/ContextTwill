<script lang="ts">
  let { label }: { label: string } = $props();
</script>

<div class="divider" role="separator" aria-label={label}>
  <span class="line"></span>
  <span class="label">{label}</span>
  <span class="line"></span>
</div>

<style>
  .divider {
    display: flex;
    align-items: center;
    gap: 0.75rem;
    margin: 1.25rem 0;
  }

  .line {
    flex: 1;
    height: 1px;
    background: var(--color-border);
  }

  .label {
    font-family: var(--font-mono);
    font-size: 0.6875rem;
    font-weight: 600;
    letter-spacing: 0.08em;
    text-transform: uppercase;
    color: var(--color-text-faint);
  }
</style>
