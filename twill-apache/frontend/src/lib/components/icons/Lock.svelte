<script lang="ts">
  // Chrome icon "source unavailable / access restricted" (feature 006-item-detail-sidebar,
  // T033; design-notes.md "Notes section" / "Component inventory") — vendored Phosphor
  // `Lock` (regular) per ATTRIBUTION.md. The panel's disabled note-source-link affordance
  // (`NoteRow.svelte`, FR-011). A direct, UI-chrome import, never routed through the config
  // icon-token registry (`resolveIcon`) — mirrors `ArrowLeft`/`X`'s existing precedent.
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
    d="M208,80H176V56a48,48,0,0,0-96,0V80H48A16,16,0,0,0,32,96V208a16,16,0,0,0,16,16H208a16,16,0,0,0,16-16V96A16,16,0,0,0,208,80ZM96,56a32,32,0,0,1,64,0V80H96ZM208,208H48V96H208V208Zm-68-56a12,12,0,1,1-12-12A12,12,0,0,1,140,152Z"
  />
</svg>
