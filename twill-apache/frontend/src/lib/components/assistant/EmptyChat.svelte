<script lang="ts">
  /**
   * EmptyChat — the assistant page's empty-conversation state (011-ai-assistant, US3, T053).
   * Authoritative contract: `EmptyChat.svelte.test.ts` (T048) — this component matches its
   * pinned prop/DOM contract EXACTLY. `AssistantPane.svelte` (US3, T056) decides WHEN to mount
   * this in place of the thread + docked composer (`context.messages.length === 0`, design-
   * notes.md "Empty state" — "the docked composer is hidden while empty"); this component
   * performs no such decision itself.
   *
   * PRESENTATIONAL ONLY (decisions-log.md "T017" seam #2, extended to US3 by this task's own
   * dispatch text): props + callbacks only, no store import. `tasks`/`defaultLocale` are the
   * caller-resolved `ResolvedConfig.assistantTasks` / `.defaultInterfaceLocale` slice (research.md
   * D-016 — read-only, never re-fetches or re-parses `customization.json`); the active locale is
   * read INTERNALLY via `currentLanguage()` (`$lib/platform`), mirroring `ValueChip.svelte`'s/
   * `PropertyList.svelte`'s identical convention, never a prop.
   *
   * ONE Composer, not the prototype's second inline copy (design-notes.md "Prototype scaffolding
   * NOT to port"; `Composer.svelte`'s own header names this file as its reuse site): the trailing
   * eight props (`value`/`disabled`/`streaming`/`onSend`/`onStop`/`drafts`/`onAttachFiles`/
   * `onRemoveDraft`) are the hosted `Composer`'s OWN prop surface, forwarded verbatim —
   * `AssistantPane` (T056) computes them once for its docked instance and passes the identical
   * values here when this component is mounted instead.
   *
   * DRAFT PROPS — ADDITIVE EXTENSION (T056, over T048's own pinned contract): `drafts`/
   * `onAttachFiles`/`onRemoveDraft` are NOT part of `EmptyChat.svelte.test.ts`'s (T048) pinned prop
   * surface (that file's own "PINNED API DECISIONS" section lists exactly `tasks`/`defaultLocale`/
   * `onPromptSelect`/`value`/`disabled`/`streaming`/`onSend`/`onStop` — verified by reading it
   * directly rather than assumed) — added here as OPTIONAL, mirroring `Composer.svelte`'s own
   * identical `drafts?`/`onAttachFiles?`/`onRemoveDraft?` additive-optional surface, so every one
   * of T048's existing tests (which never pass them) exercises an unchanged component: `drafts`
   * defaults to `[]` (no row renders, `Composer.svelte`'s own contract), `onAttachFiles`/
   * `onRemoveDraft` default to absent (the attach picker still opens; selecting/removing a file is
   * a silent no-op via the hosted `Composer`'s own `?.()` guard). `AssistantPane` forwards
   * `context.draftAttachments`/`addFiles`/`removeDraft` here exactly as it already does for the
   * docked `Composer`, so a draft attached while the chat is still empty survives the swap to the
   * docked composer the moment the first message sends.
   *
   * TESTID RECONCILIATION (T056): `e2e/assistant.e2e.ts`'s US3 block (T049, authored before this
   * file existed) independently proposed `[data-testid="assistant-empty"]` for this component's
   * root and `[data-testid="assistant-prompt-chips"]` for the chip-cloud wrapper — DIFFERENT names
   * than this file's own T048-pinned `empty-chat`/`empty-chat-prompt-<id>` contract, and that
   * pinned contract cannot be renamed to match without breaking `EmptyChat.svelte.test.ts` (its own
   * header explicitly states "No wrapper/container testid is pinned" for the chip cloud, but DOES
   * pin `empty-chat` as the root — verified directly, not assumed). Reconciled WITHOUT touching
   * either test file: `AssistantPane.svelte` (T056) wraps this component's mount in a
   * `data-testid="assistant-empty"` host div (its own header "EMPTY/DOCKED SWAP"); this file adds
   * `data-testid="assistant-prompt-chips"` to its existing `.empty-chat-prompts` wrapper below —
   * purely ADDITIVE, alongside the unchanged `empty-chat`/`empty-chat-prompt-<id>` testids T048
   * already pins, so both test files' independently-authored contracts hold simultaneously.
   *
   * TWO INDEPENDENT SEND PATHS (decisions-log.md "US3 pre-ruling"; FR-011): activating a prompt
   * chip calls `onPromptSelect(resolveText(task.prompt, ...))` — the one-click "start the
   * conversation now" path — and NEVER `onSend`, which stays the hosted Composer's own ordinary
   * manual-send path for a member-typed message. This component does not itself decide what
   * "send a turn" means downstream; `AssistantPane`'s `onPromptSelect={(prompt) =>
   * context.send(prompt)}` wiring (T056) does. The prototype's prefill-only chips ("neither
   * sends", design-notes.md "Component anatomy") are deliberately NOT followed — the spec's US3
   * Independent Test requires one action to start the conversation.
   *
   * `tasks: []` renders zero chips but the tile/heading/subtitle/composer still render — an empty
   * `aiTasks[]` is valid configuration, never an error (D-016).
   *
   * ICON: reuses the existing `Sparkle` icon component (`$lib/components/icons`) — the SAME
   * glyph the shell nav already renders for the Assistant entry (`$lib/shell/menu`) — rather than
   * hand-authoring a second sparkle shape or routing through `resolveIcon`'s customization-token
   * registry (which resolves CONFIGURATION-driven icon tokens only, Constitution I; this is fixed
   * chrome, not a customization token — mirrors `Composer.svelte`'s send/stop glyphs and
   * `DashboardState.svelte`'s `Warning`/`UploadSimple` usage, all imported directly).
   *
   * STYLE (design-notes.md "Empty state" + tokens.md "Radii and spacing"/"Colour mapping"): a
   * 44×44 `--radius-tile` accent-soft tile (`--color-accent-soft` fill, `--color-accent-line`
   * border); heading 16px/600 `--color-text`; subtitle max 380px, centered, `--color-text-muted`;
   * chip cloud max 480px, centered, wrapping; pill chips (radius 999px local literal — tokens.md
   * "the suggestion-pill idiom", never a token) bordered `--color-border` on `--color-surface`,
   * hover flips border+text to `--color-accent` (design-notes.md "Predefined prompts"); the
   * hosted composer capped at 560px. The disclaimer line beneath the hosted composer (reusing the
   * existing `m.assistant_disclaimer()` key — US1/T034, no new key added here) is not itself part
   * of the pinned DOM contract but matches `desktop-assistant-empty-light.png` exactly, mirroring
   * `AssistantPane.svelte`'s own docked-composer disclaimer 1:1 ("a second inline copy of the
   * composer", design-notes.md, read literally to include its supporting furniture).
   *
   * Message keys `m.assistant_empty_heading()`/`m.assistant_empty_subtitle()` landed in T057
   * (US3) and are called directly below — no missing-catalog-entry gap remains.
   */
  import { resolveText } from '$lib/config';
  import type { ResolvedAssistantTask } from '$lib/config';
  import { Sparkle } from '$lib/components/icons';
  import { m } from '$lib/paraglide/messages';
  import { currentLanguage } from '$lib/platform';
  import type { DraftAttachment as DraftAttachmentModel } from '$lib/assistant';

  import Composer from './Composer.svelte';

  type Props = {
    tasks: readonly ResolvedAssistantTask[];
    defaultLocale: string;
    onPromptSelect: (prompt: string) => void;
    value?: string;
    disabled: boolean;
    streaming: boolean;
    onSend: (text: string) => void;
    onStop: () => void;
    /** T056, additive-optional over T048's pinned surface — component header "DRAFT PROPS".
     *  Forwarded verbatim to the hosted `Composer`'s own identically-named, identically-optional
     *  prop. */
    drafts?: readonly DraftAttachmentModel[];
    /** T056, additive-optional — component header "DRAFT PROPS". */
    onAttachFiles?: (files: File[]) => void;
    /** T056, additive-optional — component header "DRAFT PROPS". */
    onRemoveDraft?: (index: number) => void;
  };

  let {
    tasks,
    defaultLocale,
    onPromptSelect,
    value = $bindable(''),
    disabled,
    streaming,
    onSend,
    onStop,
    drafts = [],
    onAttachFiles,
    onRemoveDraft
  }: Props = $props();

  /** Sends the RESOLVED prompt text (never the label, never the raw `LocalizedText`) — the one
   *  activation this component performs on the caller's behalf (component header "TWO
   *  INDEPENDENT SEND PATHS"). */
  function selectPrompt(task: ResolvedAssistantTask): void {
    onPromptSelect(resolveText(task.prompt, currentLanguage(), defaultLocale));
  }
</script>

<div class="empty-chat" data-testid="empty-chat">
  <div class="empty-chat-tile" data-testid="empty-chat-tile">
    <Sparkle size={20} aria-hidden="true" />
  </div>

  <h2 class="empty-chat-heading" data-testid="empty-chat-heading">
    {m.assistant_empty_heading()}
  </h2>
  <p class="empty-chat-subtitle" data-testid="empty-chat-subtitle">
    {m.assistant_empty_subtitle()}
  </p>

  {#if tasks.length > 0}
    <div class="empty-chat-prompts" data-testid="assistant-prompt-chips">
      {#each tasks as task (task.id)}
        <button
          type="button"
          class="empty-chat-prompt"
          data-testid={`empty-chat-prompt-${task.id}`}
          onclick={() => selectPrompt(task)}
        >
          {resolveText(task.label, currentLanguage(), defaultLocale)}
        </button>
      {/each}
    </div>
  {/if}

  <div class="empty-chat-composer">
    <Composer
      bind:value
      {disabled}
      {streaming}
      {onSend}
      {onStop}
      {drafts}
      {onAttachFiles}
      {onRemoveDraft}
    />
    <p class="empty-chat-disclaimer">{m.assistant_disclaimer()}</p>
  </div>
</div>

<style>
  .empty-chat {
    display: flex;
    flex: 1;
    flex-direction: column;
    align-items: center;
    justify-content: center;
    min-height: 0;
    padding: 2rem;
    gap: 1rem;
    text-align: center;
  }

  .empty-chat-tile {
    display: flex;
    flex-shrink: 0;
    align-items: center;
    justify-content: center;
    width: 2.75rem; /* 44px, design-notes.md "Empty state" */
    height: 2.75rem;
    border: 1px solid var(--color-accent-line);
    border-radius: var(--radius-tile);
    background: var(--color-accent-soft);
    color: var(--color-accent);
  }

  .empty-chat-heading {
    margin: 0;
    color: var(--color-text);
    font-size: 1rem; /* 16px, design-notes.md "Empty state" */
    font-weight: 600;
  }

  .empty-chat-subtitle {
    max-width: 23.75rem; /* 380px, design-notes.md "Empty state" */
    margin: 0;
    color: var(--color-text-muted);
    font-size: 0.8125rem; /* unpinned; matches the screen's body-prose register */
    line-height: 1.5;
  }

  .empty-chat-prompts {
    display: flex;
    flex-wrap: wrap;
    justify-content: center;
    width: 100%;
    max-width: 30rem; /* 480px, tokens.md "chip cloud 480" */
    gap: 0.5rem;
  }

  .empty-chat-prompt {
    border: 1px solid var(--color-border);
    border-radius: 999px; /* local literal pill idiom, tokens.md "Radii and spacing" */
    padding: 0.4375rem 0.875rem; /* 7px 14px, design-notes.md "Predefined prompts" */
    background: var(--color-surface);
    color: var(--color-text);
    font: inherit;
    font-size: 0.8125rem; /* unpinned; matches the composer's own text register */
    font-weight: 500;
    cursor: pointer;
  }

  .empty-chat-prompt:hover {
    border-color: var(--color-accent);
    color: var(--color-accent);
  }

  .empty-chat-prompt:focus-visible {
    outline: none;
    box-shadow: var(--focus-ring-accent);
  }

  .empty-chat-composer {
    width: 100%;
    max-width: 35rem; /* 560px, tokens.md "empty-state composer 560" */
    margin: 0 auto;
  }

  .empty-chat-disclaimer {
    margin: 0.375rem 0 0;
    color: var(--color-text-faint);
    font-size: 0.65625rem; /* 10.5px, mirrors AssistantPane.svelte's own composer-disclaimer */
    line-height: 1.4;
    text-align: center;
  }
</style>
