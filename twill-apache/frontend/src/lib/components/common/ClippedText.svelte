<script lang="ts">
  type Props = {
    text: string;
    lines?: number;
    class?: string;
    [key: string]: unknown;
  };

  let { text, lines = 1, class: className, ...rest }: Props = $props();

  let element: HTMLSpanElement | undefined = $state();
  let clipped = $state(false);

  const lineCount = $derived(
    Number.isFinite(lines) ? Math.max(1, Math.floor(lines)) : 1
  );

  function measureClipping(): void {
    if (!element) {
      return;
    }

    clipped =
      element.scrollHeight > element.clientHeight ||
      element.scrollWidth > element.clientWidth;
  }

  $effect(() => {
    const measuredText = text;
    const measuredLineCount = lineCount;

    queueMicrotask(() => {
      if (text === measuredText && lineCount === measuredLineCount) {
        measureClipping();
      }
    });

    const observer =
      typeof ResizeObserver === 'undefined'
        ? null
        : new ResizeObserver(measureClipping);
    if (element) {
      observer?.observe(element);
    }

    return () => observer?.disconnect();
  });
</script>

<span
  {...rest}
  bind:this={element}
  class={className ? `clipped-text ${className}` : 'clipped-text'}
  style:--clipped-text-lines={lineCount}
  title={clipped ? text : undefined}>{text}</span
>

<style>
  .clipped-text {
    display: -webkit-box;
    overflow: hidden;
    min-width: 0;
    -webkit-box-orient: vertical;
    -webkit-line-clamp: var(--clipped-text-lines);
    line-clamp: var(--clipped-text-lines);
    text-overflow: ellipsis;
  }
</style>
