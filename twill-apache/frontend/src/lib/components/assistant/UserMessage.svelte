<script lang="ts">
  /**
   * UserMessage — the member's own turn in the assistant conversation thread
   * (011-ai-assistant, US1, T030): a right-aligned bubble with any sent-attachment chips
   * stacked above it, right-justified (design-notes.md "Component anatomy" — "User message").
   * Rendered by `MessageThread.svelte` for every `messages` entry with `kind === 'user'`;
   * PRESENTATIONAL (props only, no store import — decisions-log.md "T017" seam #2).
   *
   * Props (frozen seam — `MessageThread.svelte.test.ts`, T019/T030): `{ message: UserMessage }`
   * — the whole message object, never spread fields.
   *
   * Attachment chips (FR-019) render `message.attachments` — already-uploaded
   * `SentAttachment[]`, never the pre-send `DraftAttachment` (a different shape
   * `DraftAttachment.svelte`, US3/T054, owns) — showing each entry's display `name`, in order;
   * absent entirely when there are none. This is the COMPLETE rendering, not a US1 stand-in:
   * `SentAttachment` (`$lib/assistant`'s `./types.ts`) carries only `{remoteFileName, name}` —
   * no size/type field survives the upload round trip for this component to show further
   * chrome from. Contrast `DraftAttachment.svelte`'s richer PRE-send chip (icon, size, remove),
   * which reads its icon/size straight off the local `File` object before upload ever discards
   * them.
   */
  import type { UserMessage } from '$lib/assistant';

  let { message }: { message: UserMessage } = $props();
</script>

<div
  class="user-message"
  data-testid="user-message"
  data-message-id={message.id}
>
  {#if message.attachments.length > 0}
    <div
      class="user-message-attachments"
      data-testid="user-message-attachments"
    >
      {#each message.attachments as attachment (attachment.remoteFileName)}
        <div
          class="user-message-attachment"
          data-testid="user-message-attachment"
        >
          {attachment.name}
        </div>
      {/each}
    </div>
  {/if}
  <div class="user-message-bubble" data-testid="user-message-bubble">
    {message.text}
  </div>
</div>

<style>
  .user-message {
    display: flex;
    flex-direction: column;
    align-items: flex-end; /* right-aligned, design-notes.md "Component anatomy" */
    margin-bottom: 1rem;
  }

  .user-message-attachments {
    display: flex;
    flex-direction: column;
    align-items: flex-end; /* "Attachments stack above it, right-justified" */
    gap: 0.375rem;
    margin-bottom: 0.375rem;
  }

  .user-message-attachment {
    /* Name only, by design (component header): `SentAttachment` carries no size/type field for
       this chip to show further chrome from — contrast `DraftAttachment.svelte`'s pre-send,
       File-backed icon/size chip. */
    padding: 0.375rem 0.625rem;
    border-radius: var(--radius-control);
    border: 1px solid var(--color-border);
    background: var(--color-surface);
    color: var(--color-text);
    font-size: 0.75rem;
  }

  .user-message-bubble {
    max-width: 72%;
    border-radius: 1rem 1rem 0.25rem 1rem; /* 16 16 4 16 — the 4px tail, bottom-right */
    padding: 0.5625rem 0.875rem; /* 9px 14px */
    /* tokens.md "The one prototype shortcut we decline to copy": a real surface token pair
       (never --color-hover, which the prototype double-duties as the bubble fill). */
    background: var(--color-surface-alt);
    border: 1px solid var(--color-border);
    color: var(--color-text);
    font-size: 0.84375rem; /* 13.5px */
    line-height: 1.6;
    white-space: pre-wrap; /* preserves Shift+Enter line breaks from the composer */
    overflow-wrap: break-word;
  }
</style>
