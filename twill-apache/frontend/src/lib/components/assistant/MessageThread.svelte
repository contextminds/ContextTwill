<script lang="ts">
  /**
   * MessageThread — the assistant conversation's scrolling message list (011-ai-assistant, US1,
   * T030; design-notes.md "Layout" — "Reading rail: maxWidth 680, centred"; contracts/
   * assistant-page.md "Anatomy" — "Only the thread scrolls"). Mounted by `AssistantPane.svelte`
   * (T029) as the conversation's entire scroll region; PRESENTATIONAL (props + callbacks only,
   * no store import — decisions-log.md "T017" seam #2): `AssistantContext` (T025) supplies
   * `messages`/`activity`/`openBlocksFor` from the outside.
   *
   * Renders one `UserMessage`/`AssistantMessage` per `messages` entry, in order, keyed by
   * `message.id` (never index-keyed, so reopening a different session reuses DOM nodes rather
   * than remounting every row). Each assistant entry's blocks are
   * `[...message.sealed, ...openBlocksFor(message.id)]` (decisions-log.md "T017" point 3, "T025"
   * open-tail seam); `openBlocksFor` defaults to `() => []`. `ActivityIndicator` renders
   * internally from the `activity` prop alone — `AssistantPane` does NOT mount it separately
   * (decisions-log.md "T025").
   *
   * AUTOSCROLL (`MessageThread.svelte.test.ts` header "AUTOSCROLL"): a `ResizeObserver` on the
   * reading rail — the element that actually grows as messages/streamed text accumulate; the
   * `.message-thread` scroll region's own box stays whatever size its layout gives it — re-pins
   * `scrollTop` to the bottom whenever that content grows (or shrinks) AND the member was
   * already at the bottom (`atBottom`, tracked from `scroll` events with a small pixel
   * tolerance for sub-pixel rounding). This is deliberately decoupled from Svelte's own
   * prop-level reactivity: a streaming assistant message grows by MUTATING an existing message
   * object in place (`context.svelte.ts`'s own `#writeStreamStateToMessage`), which need not
   * change the `messages` array's own identity, but always DOES change the rendered DOM's
   * actual size — a `ResizeObserver` observes that directly, covering both a brand-new message
   * arriving and an existing one growing character-by-character with the one mechanism. A
   * member who has scrolled away is never yanked back.
   *
   * Props (frozen seam — `MessageThread.svelte.test.ts`, T019/T030, extended by that file's own
   * "LATER ADDITION" section for `onRetry`; `onAnswer` is US2/T044's own additive-optional
   * extension, threaded to every `AssistantMessage` unchanged otherwise, mirroring `onCopy`/
   * `onRetry`): `{ messages: (UserMessage | AssistantMessage)[]; activity?: Activity | null;
   * onItemRef: (uri: string) => void; onCopy?: (text: string) => void; onRetry?: () => void;
   * onAnswer?: (values: string[]) => void; openBlocksFor?: (id: MessageId) => Block[] }`.
   */
  import type {
    Activity,
    AssistantMessage as AssistantMessageModel,
    MessageId,
    UserMessage as UserMessageModel
  } from '$lib/assistant';
  import type { Block } from '$lib/markdown';

  import ActivityIndicator from './ActivityIndicator.svelte';
  import AssistantMessage from './AssistantMessage.svelte';
  import UserMessage from './UserMessage.svelte';

  type Props = {
    messages: (UserMessageModel | AssistantMessageModel)[];
    activity?: Activity | null;
    onItemRef: (uri: string) => void;
    onCopy?: (text: string) => void;
    onRetry?: () => void;
    onAnswer?: (values: string[]) => void;
    openBlocksFor?: (id: MessageId) => Block[];
  };

  let {
    messages,
    activity = null,
    onItemRef,
    onCopy,
    onRetry,
    onAnswer,
    openBlocksFor = () => []
  }: Props = $props();

  /** Pixel tolerance for "is the scroll region at its bottom" — absorbs sub-pixel layout
   *  rounding; not pinned by any test (both fixtures either land exactly at the max scrollTop
   *  or far from it). */
  const AT_BOTTOM_TOLERANCE_PX = 4;

  let scrollRegion: HTMLDivElement | undefined = $state();
  let rail: HTMLDivElement | undefined = $state();
  let atBottom = $state(true);

  function isAtBottom(el: HTMLElement): boolean {
    return (
      el.scrollHeight - el.scrollTop - el.clientHeight <= AT_BOTTOM_TOLERANCE_PX
    );
  }

  function handleScroll(): void {
    if (!scrollRegion) return;
    atBottom = isAtBottom(scrollRegion);
  }

  // Re-pins scroll to the bottom whenever the rail's rendered size changes while the member was
  // already at the bottom — see the component header "AUTOSCROLL". `ResizeObserver` fires once
  // immediately on `observe()`, which also gives a freshly-mounted thread its natural
  // "start scrolled to the latest message" position.
  $effect(() => {
    if (!rail || !scrollRegion) return;

    const observer = new ResizeObserver(() => {
      if (atBottom && scrollRegion) {
        scrollRegion.scrollTop = scrollRegion.scrollHeight;
      }
    });
    observer.observe(rail);
    return () => observer.disconnect();
  });
</script>

<div
  class="message-thread"
  data-testid="message-thread"
  bind:this={scrollRegion}
  onscroll={handleScroll}
>
  <div
    class="message-thread-rail"
    data-testid="message-thread-rail"
    bind:this={rail}
  >
    {#each messages as message (message.id)}
      {#if message.kind === 'user'}
        <UserMessage {message} />
      {:else if message.kind === 'assistant'}
        <AssistantMessage
          {message}
          {onItemRef}
          {onCopy}
          {onRetry}
          {onAnswer}
          openBlocks={openBlocksFor(message.id)}
        />
      {/if}
    {/each}

    {#if activity}
      <div
        class="message-thread-activity"
        data-testid="message-thread-activity"
      >
        <ActivityIndicator {activity} />
      </div>
    {/if}
  </div>
</div>

<style>
  .message-thread {
    flex: 1;
    min-height: 0;
    overflow-y: auto;
  }

  .message-thread-rail {
    max-width: 42.5rem; /* 680px, design-notes.md "Layout" */
    margin: 0 auto;
    padding: 0 2rem; /* 0 32px, design-notes.md "Layout" */
  }

  .message-thread-activity {
    margin-top: 0.5rem;
  }
</style>
