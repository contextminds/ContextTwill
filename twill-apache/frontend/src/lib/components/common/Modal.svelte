<script lang="ts">
  import type { Snippet } from 'svelte';

  let {
    ariaLabelledby,
    returnFocusTo,
    onClose,
    testId,
    children
  }: {
    ariaLabelledby: string;
    returnFocusTo?: HTMLElement | null;
    onClose: () => void;
    testId?: string;
    children: Snippet;
  } = $props();

  let dialogEl: HTMLDivElement | undefined = $state();

  const focusableSelector =
    'a[href], button:not([disabled]), input:not([disabled]), select:not([disabled]), textarea:not([disabled]), [tabindex]:not([tabindex="-1"])';

  function portal(node: HTMLElement): { destroy: () => void } {
    document.body.appendChild(node);
    return {
      destroy: () => node.remove()
    };
  }

  function handleBackdropPointerDown(event: PointerEvent): void {
    if (event.target === event.currentTarget) {
      onClose();
    }
  }

  function handleKeydown(event: KeyboardEvent): void {
    if (event.key === 'Escape') {
      event.preventDefault();
      event.stopPropagation();
      onClose();
      return;
    }

    if (event.key !== 'Tab' || !dialogEl) {
      return;
    }

    const focusable = Array.from(
      dialogEl.querySelectorAll<HTMLElement>(focusableSelector)
    );
    if (focusable.length === 0) {
      event.preventDefault();
      dialogEl.focus();
      return;
    }

    const first = focusable[0];
    const last = focusable[focusable.length - 1];
    const active = document.activeElement;

    if (event.shiftKey && (active === first || active === dialogEl)) {
      event.preventDefault();
      last.focus();
    } else if (!event.shiftKey && active === last) {
      event.preventDefault();
      first.focus();
    }
  }

  $effect(() => {
    const previousOverflow = document.body.style.overflow;
    document.body.style.overflow = 'hidden';

    const initialFocus =
      dialogEl?.querySelector<HTMLElement>('[data-modal-initial-focus]') ??
      dialogEl?.querySelector<HTMLElement>(focusableSelector) ??
      dialogEl;
    initialFocus?.focus();

    return () => {
      document.body.style.overflow = previousOverflow;
      returnFocusTo?.focus();
    };
  });
</script>

<div
  use:portal
  class="modal-backdrop"
  role="presentation"
  onpointerdown={handleBackdropPointerDown}
>
  <div
    bind:this={dialogEl}
    class="modal-dialog"
    role="dialog"
    aria-modal="true"
    aria-labelledby={ariaLabelledby}
    data-testid={testId}
    tabindex="-1"
    onkeydown={handleKeydown}
  >
    {@render children()}
  </div>
</div>

<style>
  .modal-backdrop {
    position: fixed;
    inset: 0;
    z-index: 200;
    display: flex;
    align-items: center;
    justify-content: center;
    padding: 1rem;
    background: var(--color-overlay);
  }

  .modal-dialog {
    width: min(25rem, 100%);
    max-height: calc(100vh - 2rem);
    overflow: auto;
    border: 1px solid var(--color-border);
    border-radius: 0.75rem;
    background: var(--color-surface);
    box-shadow: var(--shadow-soft);
  }
</style>
