<script lang="ts">
  /**
   * Domain-neutral responsive detail surface. The consumer supplies state and content while this
   * component owns overlay geometry, motion, responsive semantics, Escape handling, and focus.
   * Its containing block must be positioned and span the feature region the panel should cover.
   */
  import { cubicOut } from 'svelte/easing';
  import type { Snippet } from 'svelte';

  let {
    open = true,
    ariaLabel,
    testId,
    onClose,
    returnFocusTo,
    focusKey,
    hostClass,
    panelClass,
    children
  }: {
    open?: boolean;
    ariaLabel: string;
    testId?: string;
    onClose: () => void;
    returnFocusTo?: HTMLElement | null;
    focusKey?: unknown;
    hostClass?: string;
    panelClass?: string;
    children: Snippet;
  } = $props();

  let panelEl: HTMLElement | undefined = $state();
  let reducedMotion = $state(false);
  let isNarrowViewport = $state(false);
  let lastFocusedKey: unknown = $state();

  const OVERLAY_SLIDE_MS = 280;

  function outroSlide(node: Element): {
    duration: number;
    easing?: (t: number) => number;
    css?: (t: number, u: number) => string;
  } {
    const view = node.ownerDocument.defaultView ?? window;
    const reduceMotion = view.matchMedia(
      '(prefers-reduced-motion: reduce)'
    ).matches;
    const narrow = view.matchMedia('(max-width: 56.25rem)').matches;

    if (reduceMotion || narrow) {
      return { duration: 0 };
    }

    return {
      duration: OVERLAY_SLIDE_MS,
      easing: cubicOut,
      css: (_t, u) => `transform: translateX(${u * 100}%)`
    };
  }

  $effect(() => {
    const motionQuery = window.matchMedia('(prefers-reduced-motion: reduce)');
    reducedMotion = motionQuery.matches;

    function handleMotionChange(event: MediaQueryListEvent): void {
      reducedMotion = event.matches;
    }

    motionQuery.addEventListener('change', handleMotionChange);
    return () => {
      motionQuery.removeEventListener('change', handleMotionChange);
    };
  });

  $effect(() => {
    const viewportQuery = window.matchMedia('(max-width: 56.25rem)');
    isNarrowViewport = viewportQuery.matches;

    function handleViewportChange(event: MediaQueryListEvent): void {
      isNarrowViewport = event.matches;
    }

    viewportQuery.addEventListener('change', handleViewportChange);
    return () => {
      viewportQuery.removeEventListener('change', handleViewportChange);
    };
  });

  $effect(() => {
    if (!open || !panelEl) {
      return;
    }

    const previouslyFocused =
      document.activeElement instanceof HTMLElement
        ? document.activeElement
        : null;
    const restorationTarget = returnFocusTo ?? previouslyFocused;
    panelEl.focus({ preventScroll: true });
    lastFocusedKey = focusKey;

    function handleKeydown(event: KeyboardEvent): void {
      if (event.key === 'Escape' && !event.defaultPrevented) {
        event.preventDefault();
        onClose();
      }
    }

    document.addEventListener('keydown', handleKeydown);

    return () => {
      document.removeEventListener('keydown', handleKeydown);
      const target = restorationTarget?.isConnected
        ? restorationTarget
        : previouslyFocused;
      if (target?.isConnected) {
        target.focus({ preventScroll: true });
      }
    };
  });

  $effect(() => {
    if (
      focusKey === undefined ||
      focusKey === lastFocusedKey ||
      !open ||
      !panelEl
    ) {
      return;
    }
    panelEl.focus({ preventScroll: true });
    lastFocusedKey = focusKey;
  });
</script>

{#if open}
  <div class={hostClass} class:slide-over-host={true} data-slide-over-host>
    <div
      bind:this={panelEl}
      class={panelClass}
      class:slide-over-panel={true}
      class:reduced-motion={reducedMotion}
      role={isNarrowViewport ? 'dialog' : 'complementary'}
      aria-modal={isNarrowViewport ? 'true' : undefined}
      aria-label={ariaLabel}
      data-testid={testId}
      tabindex="-1"
      out:outroSlide|global
    >
      {@render children()}
    </div>
  </div>
{/if}

<style>
  .slide-over-host {
    --slide-over-shadow-buffer: 2.5rem;
    position: absolute;
    inset-block: 0;
    inset-inline-end: 0;
    z-index: 10;
    width: calc(21.25rem + var(--slide-over-shadow-buffer));
    padding-inline-start: var(--slide-over-shadow-buffer);
    overflow: hidden;
    pointer-events: none;
  }

  .slide-over-panel {
    display: flex;
    flex-direction: column;
    width: 100%;
    height: 100%;
    overflow: hidden;
    pointer-events: auto;
    background: var(--color-surface);
    border-inline-start: 1px solid var(--color-border);
    box-shadow: var(--shadow-overlay-inline-start);
    transform: translateX(100%);
    animation: slide-over-enter 280ms cubic-bezier(0.33, 1, 0.68, 1) 16ms both;
    will-change: transform;
  }

  .slide-over-panel.reduced-motion {
    transform: none;
    animation: none;
  }

  @keyframes slide-over-enter {
    from {
      transform: translateX(100%);
    }

    to {
      transform: translateX(0);
    }
  }

  @media (max-width: 56.25rem) {
    .slide-over-host {
      display: contents;
    }

    .slide-over-panel {
      position: fixed;
      inset: 0;
      z-index: 41;
      width: auto;
      height: auto;
      border-inline-start: 0;
      box-shadow: none;
      transform: none;
      animation: none;
    }
  }

  @media (prefers-reduced-motion: reduce) {
    .slide-over-panel {
      transform: none;
      animation: none;
    }
  }
</style>
