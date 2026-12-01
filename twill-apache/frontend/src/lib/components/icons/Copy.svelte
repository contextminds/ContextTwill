<script lang="ts">
  // Chrome icon "copy this answer" (feature 011-ai-assistant, T080; AssistantMessage.svelte's
  // copy action, FR-018) — vendored Phosphor `Copy` (regular) per ATTRIBUTION.md. Sits in the
  // right-aligned action row beside the copy label, `aria-hidden` so the button's accessible
  // name stays the `assistant_copy` text. A direct, UI-chrome import, never routed through the
  // config icon-token registry (`resolveIcon`) — mirrors `ArrowSquareOut`/`Lock`'s existing
  // precedent.
  let {
    size = '1em',
    ...rest
  }: { size?: number | string; [key: string]: unknown } = $props();
</script>

<svg
  xmlns="http://www.w3.org/2000/svg"
  viewBox="0 0 256 256"
  fill="currentColor"
  width={size}
  height={size}
  {...rest}
>
  <path
    d="M216,32H88a8,8,0,0,0-8,8V80H40a8,8,0,0,0-8,8V216a8,8,0,0,0,8,8H168a8,8,0,0,0,8-8V176h40a8,8,0,0,0,8-8V40A8,8,0,0,0,216,32ZM160,208H48V96H160Zm48-48H176V88a8,8,0,0,0-8-8H96V48H208Z"
  />
</svg>
