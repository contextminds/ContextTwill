<script lang="ts">
  /**
   * TagChip — a single, domain-agnostic tag pill.
   *
   * Renders `label` verbatim with IDENTICAL styling for every tag value.
   * Constitution Principle I / research.md D-007: unlike the Figma prototype
   * (which maps specific tag labels to fixed colors via a `TAG_META` table),
   * this app has no tag→color map anywhere — a tag is just a string the
   * backend returns, and any value gets the same neutral pill (see
   * design/tokens.md "Tags — deliberately NOT tokenized per-value"). If the
   * backend ever starts supplying explicit tag colors, this component would
   * be the place to consume them — none are on the current contract.
   *
   * Props:
   * - `label`: the tag value to display, shown as-is (no casing/translation
   *   applied — tag vocabularies are workspace data, not app strings).
   */
  let { label }: { label: string } = $props();
</script>

<span class="tag-chip">{label}</span>

<style>
  .tag-chip {
    display: inline-flex;
    align-items: center;
    max-width: 100%;
    padding: 0.125rem 0.5rem;
    overflow: hidden;
    border: 1px solid var(--color-border);
    border-radius: 99px;
    background: var(--color-surface-alt);
    color: var(--color-text-muted);
    font-family: var(--font-mono);
    font-size: 0.6875rem;
    line-height: 1.4;
    white-space: nowrap;
    text-overflow: ellipsis;
  }
</style>
