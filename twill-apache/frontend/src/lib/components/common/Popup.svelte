<script lang="ts">
  import { flushSync, tick } from 'svelte';
  import type { Snippet } from 'svelte';

  let {
    anchor,
    open = $bindable(false),
    openOnClick = true,
    closeOnOutside = true,
    closeOnEscape = true,
    restoreFocusOnEscape = true,
    gap = 6,
    viewportMargin = 8,
    width = 'max-content',
    role,
    ariaLabel,
    testId,
    className,
    onOpen,
    onClose,
    children
  }: {
    anchor: HTMLElement | null | undefined;
    open?: boolean;
    openOnClick?: boolean;
    closeOnOutside?: boolean;
    closeOnEscape?: boolean;
    restoreFocusOnEscape?: boolean;
    gap?: number;
    viewportMargin?: number;
    width?: string;
    role?: string;
    ariaLabel?: string;
    testId?: string;
    className?: string;
    onOpen?: () => void;
    onClose?: () => void;
    children: Snippet;
  } = $props();

  let popupEl: HTMLDivElement | undefined = $state();
  let left = $state(-10_000);
  let top = $state(-10_000);
  let maxHeight = $state('none');
  let positioned = $state(false);
  let wasOpen = false;

  function portal(node: HTMLElement): { destroy: () => void } {
    document.body.appendChild(node);
    return {
      destroy: () => node.remove()
    };
  }

  async function positionPopup(): Promise<void> {
    await tick();
    if (!open || !anchor || !popupEl) {
      return;
    }

    const anchorRect = anchor.getBoundingClientRect();
    const popupRect = popupEl.getBoundingClientRect();
    const popupWidth = popupRect.width;
    const naturalHeight = popupEl.scrollHeight;
    const roomBelow =
      window.innerHeight - anchorRect.bottom - gap - viewportMargin;
    const roomAbove = anchorRect.top - gap - viewportMargin;
    const placeAbove = naturalHeight > roomBelow && roomAbove > roomBelow;
    const availableHeight = Math.max(0, placeAbove ? roomAbove : roomBelow);
    const renderedHeight = Math.min(naturalHeight, availableHeight);

    let nextLeft = anchorRect.left;
    if (nextLeft + popupWidth > window.innerWidth - viewportMargin) {
      nextLeft = anchorRect.right - popupWidth;
    }

    left = Math.min(
      Math.max(viewportMargin, nextLeft),
      Math.max(viewportMargin, window.innerWidth - viewportMargin - popupWidth)
    );
    top = placeAbove
      ? Math.max(viewportMargin, anchorRect.top - gap - renderedHeight)
      : anchorRect.bottom + gap;
    maxHeight = `${availableHeight}px`;
    positioned = true;
  }

  export function openPopup(): void {
    if (open) {
      return;
    }
    positioned = false;
    flushSync(() => {
      open = true;
    });
  }

  export function closePopup(restoreFocus = false): void {
    if (!open) {
      return;
    }
    flushSync(() => {
      open = false;
    });
    if (restoreFocus) {
      anchor?.focus();
    }
  }

  export function togglePopup(): void {
    if (open) {
      closePopup();
    } else {
      openPopup();
    }
  }

  $effect(() => {
    if (!anchor || !openOnClick) {
      return;
    }

    const anchorElement = anchor;
    const handleAnchorClick = (): void => togglePopup();
    anchorElement.addEventListener('click', handleAnchorClick);
    return () => anchorElement.removeEventListener('click', handleAnchorClick);
  });

  $effect(() => {
    if (open && !wasOpen) {
      wasOpen = true;
      onOpen?.();
    } else if (!open && wasOpen) {
      wasOpen = false;
      onClose?.();
    }
  });

  $effect(() => {
    if (!open) {
      return;
    }

    void positionPopup();

    const handlePointerDown = (event: PointerEvent): void => {
      if (!closeOnOutside) {
        return;
      }
      const target = event.target as Node | null;
      if (target && (popupEl?.contains(target) || anchor?.contains(target))) {
        return;
      }
      closePopup();
    };

    const handleKeydown = (event: KeyboardEvent): void => {
      if (!closeOnEscape || event.key !== 'Escape') {
        return;
      }
      event.preventDefault();
      event.stopPropagation();
      closePopup(restoreFocusOnEscape);
    };

    const reposition = (): void => {
      positioned = false;
      void positionPopup();
    };

    document.addEventListener('pointerdown', handlePointerDown);
    document.addEventListener('keydown', handleKeydown, true);
    window.addEventListener('resize', reposition);
    window.addEventListener('scroll', reposition, true);

    const resizeObserver =
      typeof ResizeObserver === 'undefined'
        ? null
        : new ResizeObserver(reposition);
    if (anchor) {
      resizeObserver?.observe(anchor);
    }
    if (popupEl) {
      resizeObserver?.observe(popupEl);
    }

    return () => {
      document.removeEventListener('pointerdown', handlePointerDown);
      document.removeEventListener('keydown', handleKeydown, true);
      window.removeEventListener('resize', reposition);
      window.removeEventListener('scroll', reposition, true);
      resizeObserver?.disconnect();
    };
  });
</script>

{#if open}
  <div
    use:portal
    bind:this={popupEl}
    class={`popup-surface ${className ?? ''}`}
    data-testid={testId}
    {role}
    aria-label={ariaLabel}
    style:left={`${left}px`}
    style:top={`${top}px`}
    style:width
    style:max-height={maxHeight}
    style:visibility={positioned ? 'visible' : 'hidden'}
  >
    {@render children()}
  </div>
{/if}

<style>
  .popup-surface {
    position: fixed;
    z-index: 9999;
    max-width: calc(100vw - 1rem);
    border: 1px solid var(--color-border);
    border-radius: 0.5625rem;
    background: var(--color-surface);
    box-shadow: 0 0.375rem 1.5rem rgb(0 0 0 / 14%);
    overflow: auto;
    overscroll-behavior: contain;
  }
</style>
