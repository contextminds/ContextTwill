<script lang="ts">
  // Chrome icon "open source document" (feature 006-item-detail-sidebar, T033;
  // design-notes.md "Notes section" / "Component inventory") — vendored Phosphor
  // `ArrowSquareOut` (regular) per ATTRIBUTION.md. The panel's enabled note-source-link
  // affordance (`NoteRow.svelte`). A direct, UI-chrome import, never routed through the
  // config icon-token registry (`resolveIcon`) — mirrors `ArrowLeft`/`X`'s existing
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
    d="M224,104a8,8,0,0,1-16,0V59.32l-66.33,66.34a8,8,0,0,1-11.32-11.32L196.68,48H152a8,8,0,0,1,0-16h64a8,8,0,0,1,8,8Zm-40,24a8,8,0,0,0-8,8v72H48V80h72a8,8,0,0,0,0-16H48A16,16,0,0,0,32,80V208a16,16,0,0,0,16,16H176a16,16,0,0,0,16-16V136A8,8,0,0,0,184,128Z"
  />
</svg>
