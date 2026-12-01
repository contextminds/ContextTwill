<script lang="ts">
  // Icon-registry token "circle" (feature 005 D-010) — the registry's built-in generic
  // fallback-of-last-resort. Phosphor-style glyph, house style (256 viewBox, currentColor,
  // `size` prop) per ATTRIBUTION.md: a plain ring outline (same substrate as `Info`/
  // `CheckCircle`/`XCircle`, without an inner glyph).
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
    d="M128,24A104,104,0,1,0,232,128,104.11,104.11,0,0,0,128,24Zm0,192a88,88,0,1,1,88-88A88.1,88.1,0,0,1,128,216Z"
  />
</svg>
