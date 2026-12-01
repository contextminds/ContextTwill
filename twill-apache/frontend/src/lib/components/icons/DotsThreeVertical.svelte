<script lang="ts">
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
    d="M128,112a16,16,0,1,0,16,16A16,16,0,0,0,128,112Zm0-64a16,16,0,1,0,16,16A16,16,0,0,0,128,48Zm0,128a16,16,0,1,0,16,16A16,16,0,0,0,128,176Z"
  />
</svg>
