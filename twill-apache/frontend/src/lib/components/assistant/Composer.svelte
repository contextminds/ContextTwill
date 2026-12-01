<script lang="ts">
  /**
   * Composer — the assistant conversation's message-input control (011-ai-assistant, US1,
   * T032). Authoritative contract: `Composer.svelte.test.ts` (T020) — this component matches
   * its pinned prop/DOM contract EXACTLY. Deliberately **one** component
   * (design-notes.md "Prototype scaffolding NOT to port": the prototype keeps two
   * independently maintained copies — docked and empty-state — with duplicated inline styles):
   * `AssistantPane.svelte` docks it (T029); `EmptyChat.svelte` (US3, T053) reuses this same
   * component inline rather than re-implementing a second copy.
   *
   * PRESENTATIONAL ONLY (decisions-log.md "T017" seam #2): the pinned US1 prop surface is
   * `{ value?, disabled, streaming, onSend, onStop }` — no store import. The turn state
   * machine (`context.svelte.ts`, T025) decides WHAT `disabled`/`streaming` mean for a given
   * turn; this component only renders those two booleans faithfully. US3/T055 additively
   * extends this surface with `drafts`/`onAttachFiles`/`onRemoveDraft` (see "ATTACH CONTROL" /
   * "DRAFT CHIPS ROW" below) — all three optional, so every one of `Composer.svelte.test.ts`'s
   * 13 US1 tests (which never pass them) exercises an unchanged component.
   *
   * SINGLE ENABLEMENT PREDICATE (design-notes.md "Known prototype defect" — the reason this
   * task is scoped as ONE rule, not two divergent conditions): the prototype's send button
   * computed its functional `disabled` from text-or-attachments but its *visual* grey/
   * `cursor:default` state from text alone, so an attachment-only draft looked disabled while
   * actually being clickable. `canSend = !disabled && value.trim().length > 0` is the ONLY
   * predicate in this component; it drives ONLY the send control's native `disabled`
   * attribute, and every visual rule below keys off that SAME attribute via the CSS
   * `:disabled` pseudo-class — function and appearance can never diverge again.
   *
   * KEYBOARD (spec.md FR-006a; design-notes.md "Composer" — "Enter sends, Shift+Enter
   * newlines"): bare Enter ALWAYS `preventDefault()`s (a chat composer's Enter never inserts a
   * literal newline) and additionally sends + clears the draft when `canSend`; Shift+Enter is
   * left entirely to the browser's native textarea behavior (no `preventDefault`, no send).
   * "Clears the composer on send" is this task's own choice among the two the test file's
   * header leaves open ("clears or leaves value per your design"). An in-progress IME
   * composition (`event.isComposing`) also skips the send path — a defensive addition beyond
   * the pinned contract (synthetic `KeyboardEvent`s in tests never set it, so this cannot
   * regress any pinned assertion) that stops a bare Enter confirming a CJK candidate from
   * prematurely sending.
   *
   * SEND / STOP SWAP (design-notes.md delta 2, "No stop control exists in the prototype"):
   * `streaming` ALONE swaps the send control for a stop control in the identical 32×32 circle
   * slot, independent of `disabled`. The stop control is carved out of the disablement cascade
   * entirely — it never carries a `disabled` attribute at all, satisfying "stop stays
   * operable" (FR-006a: the member can always cancel).
   *
   * AUTOSIZE: no textarea in this repo auto-grows yet (surveyed `DocumentDetail.svelte`'s
   * `.textarea`, a plain fixed `resize: vertical` field), so this is the first. Implemented as
   * a plain `scrollHeight`-based JS autosize — reset height to `auto`, re-measure, clamp to the
   * 140px cap (design-notes.md "Composer" / tokens.md "textarea cap 140") — inside an
   * `$effect` keyed on `value`, the same "measure the real DOM node after a reactive update"
   * idiom `MessageThread.svelte`'s own autoscroll `$effect` already uses in this feature. NOT
   * `field-sizing: content`: real support is Chromium-only at authoring time (this repo's
   * browser-project tests run Chromium via Playwright and would not catch a Firefox/Safari
   * regression), and this is a real cross-browser PWA, not a Chromium-only surface.
   *
   * ICONS (task dispatch: "check if any existing textarea in the repo autosizes and mirror" /
   * "house allows in-component svg for chrome glyphs? check precedents"):
   * `src/lib/components/icons/registry.ts` resolves CONFIGURATION-driven tokens only
   * (`itemType.icon`, `presentation.fallback.icon` — Constitution I); a fixed chrome glyph like
   * "send" is not a customization token. The precedent is `src/lib/components/library/`
   * (`DocumentRow.svelte`, `FolderManageBar.svelte`, `DocumentList.svelte`, …): every one of
   * those hand-authors small inline `<svg viewBox="0 0 16 16">` glyphs directly in the
   * component rather than registering them. Send and stop mirror that — two small ORIGINAL
   * (not reproductions of any vendored icon set's path data) filled shapes, `fill=
   * "currentColor"`, sized inside the 32×32 circle, `aria-hidden="true"` (the wrapping
   * `<button>`'s own `aria-label` carries the accessible name, mirroring `DocumentRow.svelte`'s
   * `view`/`kebab` buttons).
   *
   * ATTACH CONTROL (US3, T055 — this task; supersedes the US1-era "deliberately omitted" note
   * this paragraph used to carry): a `composer-attach` icon-button plus a visually-hidden
   * `composer-attach-input` file input, both disabled exactly like the textarea/send (the single
   * `disabled` prop — no second predicate invented). `aria-label`/the input's associated label
   * both call `m.assistant_attach()` directly (the key landed in T057; the earlier self-upgrading
   * `typeof m.assistant_attach === 'function'` guard this paragraph used to describe was removed
   * once it did, review fix-loop). The glyph reuses the EXISTING `Paperclip`
   * icon component (`$lib/components/icons`, added by feature 005 for the icon-registry
   * "paperclip" token) rather than hand-authoring a second paperclip shape at a different
   * viewBox — the same "reuse an existing chrome glyph over duplicating one" call
   * `EmptyChat.svelte`'s `Sparkle` and `DraftAttachment.svelte`'s `File`/`Warning`/`X` already
   * make; a deliberate departure from this file's own earlier "per Composer's existing
   * inline-svg precedent" phrasing, flagged here for reviewer visibility. `accept` mirrors
   * `$lib/assistant`'s `ACCEPTED_EXTENSIONS` as a UX hint only — the authoritative gate is
   * `validateAttachment`, run by the caller (`context.svelte.ts`) via `onAttachFiles`, never by
   * this component (D-019/FR-019/FR-020). Selecting files resets the input's own value (mirrors
   * `Dropzone.svelte`'s `handleChange`, so re-picking an identical file still fires a future
   * `change`) and calls `onAttachFiles` with the raw `File[]`, browser order, unvalidated,
   * unstaged — this component decides nothing about acceptance.
   *
   * DRAFT CHIPS ROW (US3, T055): `drafts` renders as a `composer-drafts` row above the
   * textarea/controls row — absent entirely when empty, no reserved empty space — one
   * `DraftAttachment` (`./DraftAttachment.svelte`, T054) per entry. `onRemove` closes over that
   * entry's own array INDEX: data-model.md §3's `DraftAttachment` carries no id, and
   * `context.svelte.ts`'s `removeDraft(index)` is index-addressed by the same necessity.
   *
   * ADDITIVE-OPTIONAL, NO PAIRED RED TEST (mirrors decisions-log.md "T024 — api.ts surface"):
   * `drafts`/`onAttachFiles`/`onRemoveDraft` default to `[]`/absent/absent. `EmptyChat.svelte`
   * (US3, T053) does not yet forward these three to its own hosted `Composer` instance — T056's
   * own scope — so its attach button still opens a native picker (the control itself is
   * unconditional) but selecting a file there is a silent no-op (`onAttachFiles?.(...)`) until
   * T056 wires it; a known, temporary gap, not a defect in either file.
   *
   * SEND/STOP COLOR — implementer's choice, not pinned by any artifact (flagged for reviewer):
   * both read as accent-filled circles (`--color-accent` bg / `--color-accent-contrast` glyph)
   * whenever they are the ACTIONABLE control in that slot — send when `canSend`, stop always
   * (FR-006a: stop is never inert) — and the send control alone falls back to a bordered,
   * neutral circle (`--color-border` ring, `--color-surface` fill, `--color-text-faint` glyph)
   * under `:disabled`, per tokens.md's colour-mapping row "inactive send button" →
   * `--color-border` and design-notes.md "send button 32×32 circle, accent when active".
   *
   * DOM CONTRACT / ACCESSIBLE NAMES: root `[data-testid="composer"]`; textarea
   * `[data-testid="composer-textarea"]` with `placeholder`/`aria-label` both
   * `m.assistant_composer_placeholder()` (mirrors `DocumentList.svelte`'s search input, which
   * reuses the same string for both attributes); send `[data-testid="composer-send"]` (present
   * iff NOT streaming) `aria-label={m.assistant_send()}`; stop `[data-testid="composer-stop"]`
   * (present iff streaming) `aria-label={m.assistant_stop()}`, never disabled. US3/T055 adds:
   * drafts row `[data-testid="composer-drafts"]` (present iff `drafts.length > 0`); attach
   * button `[data-testid="composer-attach"]`, `aria-label={m.assistant_attach()}`; hidden input
   * `[data-testid="composer-attach-input"]`, `type="file" multiple accept={ACCEPTED_EXTENSIONS}`.
   */
  import { m } from '$lib/paraglide/messages';
  import { ACCEPTED_EXTENSIONS } from '$lib/assistant';
  import type { DraftAttachment as DraftAttachmentModel } from '$lib/assistant';
  import { Paperclip } from '$lib/components/icons';

  import DraftAttachment from './DraftAttachment.svelte';

  /** design-notes.md "Component anatomy" -> "Composer" / tokens.md "Radii and spacing" —
   *  "textarea cap 140". Local to this component; no other module needs it. */
  const MAX_TEXTAREA_HEIGHT_PX = 140;

  type Props = {
    value?: string;
    disabled: boolean;
    streaming: boolean;
    onSend: (text: string) => void;
    onStop: () => void;
    /** US3/T055, additive-optional — header "DRAFT CHIPS ROW". Pre-send attachments to render
     *  above the textarea; `[]` renders no row at all. */
    drafts?: readonly DraftAttachmentModel[];
    /** US3/T055, additive-optional — header "ATTACH CONTROL". Called with every newly selected
     *  file, unvalidated, in browser order; absent means the picker still opens but selecting a
     *  file is a no-op. */
    onAttachFiles?: (files: File[]) => void;
    /** US3/T055, additive-optional — header "DRAFT CHIPS ROW". Called with the array index of
     *  the draft whose remove control was activated. */
    onRemoveDraft?: (index: number) => void;
  };

  let {
    value = $bindable(''),
    disabled,
    streaming,
    onSend,
    onStop,
    drafts = [],
    onAttachFiles,
    onRemoveDraft
  }: Props = $props();

  let textareaEl: HTMLTextAreaElement | undefined = $state();
  let attachInputEl: HTMLInputElement | undefined = $state();

  /** THE single enablement predicate (component header "SINGLE ENABLEMENT PREDICATE") — the
   *  only place function and visuals may key off "can this draft be sent right now". */
  const canSend = $derived(!disabled && value.trim().length > 0);

  /** Resets height before re-measuring so the field can SHRINK back down (e.g. after a send
   *  clears it, or a member deletes text) — `scrollHeight` alone only ever grows once
   *  expanded, the classic autosize footgun. Clamped to the 140px cap.
   *
   *  T081 (Phase 8 Convergence — fixed a real phantom-scrollbar bug): this component's
   *  stylesheet now rests at `overflow-y: hidden`, and this function is the ONLY place that
   *  ever flips it to `auto` — and only once `naturalHeight` (the unclamped content height)
   *  has genuinely reached the 140px cap. The previous approach (`overflow-y: auto`
   *  unconditionally, relying on `scrollHeight <= clientHeight` staying true below the cap)
   *  broke against IBM Plex Sans's fractional 13.5px/1.5 line box: browsers round
   *  `scrollHeight` to an integer, and that rounding can land a hair under the box's true
   *  fractional content height, so an otherwise-empty single-row field measured as
   *  "overflowing by a sub-pixel" and Chromium painted a scrollbar with nothing to scroll.
   *  Comparing `naturalHeight` directly against the 140px cap sidesteps that: at the resting
   *  size `naturalHeight` (~30) is nowhere near 140 regardless of which way a sub-pixel
   *  remainder rounds, so `overflow-y` can never flip to `auto` there.
   *
   *  Order matters and is deliberate:
   *    1. Force `overflow-y: hidden` FIRST, before measuring. A visible vertical scrollbar
   *       occupies inline width in some browsers/OSes (classic, non-overlay scrollbars),
   *       which narrows the content box and can itself change how text wraps — and therefore
   *       `scrollHeight` — while measuring one is still showing from a prior render. Hidden
   *       first keeps every measurement stable regardless of the field's prior state.
   *    2. Reset `height` to `auto` and read `scrollHeight` as `naturalHeight` — the box's
   *       full, unclamped content height.
   *    3. Apply the clamped height (`min(naturalHeight, cap)`) — unchanged from before.
   *    4. ONLY THEN decide `overflow-y`: `auto` iff `naturalHeight` exceeds the cap, else stay
   *       `hidden`. Deciding after the height is applied (not before) means the decision is
   *       never affected by the very inline style it is about to set.
   *
   *  `currentValue` makes the effect below's read of `value` a genuine dependency (not a
   *  discarded expression) and defensively guards against `el.value` and the reactive `value`
   *  disagreeing across some future refactor — `bind:value` already syncs them in the pinned
   *  contract as it stands today. */
  function autosize(el: HTMLTextAreaElement, currentValue: string): void {
    if (el.value !== currentValue) el.value = currentValue;
    el.style.overflowY = 'hidden';
    el.style.height = 'auto';
    const naturalHeight = el.scrollHeight;
    el.style.height = `${Math.min(naturalHeight, MAX_TEXTAREA_HEIGHT_PX)}px`;
    el.style.overflowY =
      naturalHeight > MAX_TEXTAREA_HEIGHT_PX ? 'auto' : 'hidden';
  }

  // Re-measures on every value change: typing, the programmatic clear-on-send below, and any
  // externally bound draft (AssistantPane.svelte's `bind:value={draftText}`). Mirrors
  // MessageThread.svelte's own "measure the real DOM node inside an $effect" idiom.
  $effect(() => {
    if (textareaEl) autosize(textareaEl, value);
  });

  /** Sends the trimmed draft and clears it — shared by the Enter path and a direct click on
   *  the send control, so there is exactly one send codepath (component header "SINGLE
   *  ENABLEMENT PREDICATE"). No-ops silently when `!canSend` (the send control's native
   *  `disabled` attribute already covers a real click; the guard also covers the synthetic
   *  dispatched-keydown-on-a-disabled-textarea case a browser would otherwise never allow). */
  function trySend(): void {
    if (!canSend) return;
    onSend(value.trim());
    value = '';
  }

  function handleKeydown(event: KeyboardEvent): void {
    if (event.key !== 'Enter' || event.shiftKey || event.isComposing) return;
    event.preventDefault();
    trySend();
  }

  /** Opens the native file picker via the hidden `composer-attach-input` (mirrors
   *  `Dropzone.svelte`'s `openPicker`/`fileInputEl.click()` precedent — header "ATTACH
   *  CONTROL"). The `composer-attach` button that calls this is disabled exactly when the
   *  hidden input is, so there is no user-reachable path where only one of the two is. */
  function openAttachPicker(): void {
    attachInputEl?.click();
  }

  /** Reports every newly selected file to `onAttachFiles`, in browser-provided order, then
   *  resets the input's own value so re-picking the SAME file(s) still fires a future `change`
   *  event (mirrors `Dropzone.svelte`'s `handleChange`). Validates and stages nothing itself —
   *  that is `onAttachFiles`'s (in practice, `context.svelte.ts`'s `addFiles`) job. */
  function handleAttachChange(event: Event): void {
    const input = event.currentTarget as HTMLInputElement;
    const files = input.files ? Array.from(input.files) : [];
    input.value = '';
    if (files.length > 0) onAttachFiles?.(files);
  }
</script>

<div class="composer" data-testid="composer">
  {#if drafts.length > 0}
    <div class="composer-drafts" data-testid="composer-drafts">
      {#each drafts as draft, index (draft.file)}
        <DraftAttachment
          attachment={draft}
          onRemove={() => onRemoveDraft?.(index)}
        />
      {/each}
    </div>
  {/if}

  <div class="composer-input-row">
    <textarea
      bind:this={textareaEl}
      bind:value
      class="composer-textarea"
      data-testid="composer-textarea"
      rows="1"
      placeholder={m.assistant_composer_placeholder()}
      aria-label={m.assistant_composer_placeholder()}
      {disabled}
      onkeydown={handleKeydown}
    ></textarea>

    <label class="sr-only">
      {m.assistant_attach()}
      <input
        bind:this={attachInputEl}
        type="file"
        multiple
        accept={ACCEPTED_EXTENSIONS.join(',')}
        data-testid="composer-attach-input"
        tabindex="-1"
        {disabled}
        onchange={handleAttachChange}
      />
    </label>
    <button
      type="button"
      class="composer-attach"
      data-testid="composer-attach"
      aria-label={m.assistant_attach()}
      {disabled}
      onclick={openAttachPicker}
    >
      <Paperclip size={16} aria-hidden="true" />
    </button>

    {#if streaming}
      <button
        type="button"
        class="composer-control composer-stop"
        data-testid="composer-stop"
        aria-label={m.assistant_stop()}
        onclick={() => onStop()}
      >
        <svg viewBox="0 0 16 16" fill="currentColor" aria-hidden="true">
          <rect x="4.5" y="4.5" width="7" height="7" rx="1.5" />
        </svg>
      </button>
    {:else}
      <button
        type="button"
        class="composer-control composer-send"
        data-testid="composer-send"
        aria-label={m.assistant_send()}
        disabled={!canSend}
        onclick={trySend}
      >
        <svg viewBox="0 0 16 16" fill="currentColor" aria-hidden="true">
          <path d="M3 2.5 13.5 8 3 13.5 5 8Z" />
        </svg>
      </button>
    {/if}
  </div>
</div>

<style>
  .composer {
    display: flex;
    flex-direction: column; /* US3/T055: room for an optional .composer-drafts row above the
      input row — a single child (the common, no-draft case) renders identically to the prior
      single-row layout, since `gap` only applies BETWEEN children. */
    gap: 0.5rem;
    padding: 0.625rem 0.625rem 0.625rem 1rem; /* 10 10 10 16, design-notes.md "Composer" */
    border: 1px solid var(--color-border);
    border-radius: 0.875rem; /* 14px — local literal, deliberate (tokens.md "Radii and spacing") */
    background: var(
      --color-surface
    ); /* tokens.md "--color-surface field on --color-bg dock" */
    box-shadow: 0 1px 4px rgba(0, 0, 0, 0.06); /* tokens.md "Elevation": sanctioned local one-off */
  }

  .composer:focus-within {
    box-shadow: var(--focus-ring-accent);
  }

  /* US3/T055 — pre-send attachment chips, one <DraftAttachment> per draft (no captured
     screenshot pins this row's own layout; see that component's own header). */
  .composer-drafts {
    display: flex;
    flex-wrap: wrap;
    gap: 0.375rem;
  }

  /* The former single-row `.composer` layout, now the input row alone — byte-identical
     properties, just moved down one level (component header "PRESENTATIONAL ONLY"). */
  .composer-input-row {
    display: flex;
    align-items: flex-end; /* design-notes.md "Composer": alignItems: flex-end */
    gap: 0.5rem;
  }

  .composer-textarea {
    flex: 1;
    min-width: 0;
    max-height: 8.75rem; /* 140px cap = MAX_TEXTAREA_HEIGHT_PX, design-notes.md "Composer" / tokens.md */
    /* T081: resting state is HIDDEN, never `auto` — `autosize()` above is the only code that
       flips this to `auto`, and only once content has genuinely reached the 140px cap. A field
       that never overflows can never paint a phantom scrollbar. */
    overflow-y: hidden;
    margin: 0;
    padding: 0.3125rem 0;
    border: 0;
    outline: none;
    resize: none;
    background: transparent;
    color: var(--color-text);
    font: inherit;
    font-size: 0.84375rem; /* 13.5px — unpinned; matches the sent user-bubble register */
    line-height: 1.5;

    /* T081 — this repo's first scrollbar treatment; no prior convention existed to follow
       (noted in decisions-log.md). Firefox: `scrollbar-width: thin` + `scrollbar-color` (thumb,
       track), both built from existing data-theme tokens so it reads correctly in light and
       dark without a single hardcoded color. Chromium/WebKit: the `::-webkit-scrollbar*`
       pseudo-elements below mirror the same two colors. Scoped to this component only — not
       promoted to app.css. */
    scrollbar-width: thin;
    scrollbar-color: var(--color-border) transparent;
  }

  .composer-textarea::-webkit-scrollbar {
    width: 0.375rem; /* 6px — slim, mirrors `scrollbar-width: thin` */
  }

  .composer-textarea::-webkit-scrollbar-track {
    background: transparent;
  }

  .composer-textarea::-webkit-scrollbar-thumb {
    background: var(--color-border);
    border-radius: var(--radius-control);
  }

  .composer-textarea::-webkit-scrollbar-thumb:hover {
    background: var(--color-text-faint);
  }

  .composer-textarea::placeholder {
    color: var(--color-text-faint);
  }

  .composer-textarea:disabled {
    cursor: default;
  }

  /* US3/T055 — attach trigger. Transparent chrome (no visible fill/border at rest), mirroring
     DocumentRow.svelte's `.view-button`/`.kebab-button` icon-button convention rather than
     Composer's OWN send/stop `::before`-decoupled circle: that fix existed specifically because
     a FILLED circle stretched into a visible ellipse under the app-wide 44px tap-target floor
     (see the comment below); a transparent icon button has no visible shape to distort, so the
     simpler, more common house pattern applies here instead (flagged for T058's visual pass). */
  .composer-attach {
    display: inline-flex;
    flex-shrink: 0;
    align-items: center;
    justify-content: center;
    width: 2rem; /* 32px, design-notes.md "Composer" — "Attach button 32×32 radius 6" */
    height: 2rem;
    padding: 0;
    border: none;
    border-radius: var(
      --radius-control
    ); /* tokens.md "Radii and spacing": 6/7 -> --radius-control */
    background: transparent;
    color: var(--color-text-muted);
    cursor: pointer;
  }

  .composer-attach:hover:not(:disabled) {
    background: var(--color-hover);
    color: var(--color-text);
  }

  .composer-attach:focus-visible {
    outline: none;
    box-shadow: var(--focus-ring-accent);
  }

  .composer-attach:disabled {
    color: var(--color-text-faint);
    cursor: default;
  }

  /* T037 visual-conformance fix: the app-wide a11y tap-target floor (`button { min-height:
     var(--touch-target) }` = 44px, src/app.css) always wins over this element's own 32px
     `height` — min-height is a floor, never a ceiling — stretching the rendered box to 32x44;
     border-radius:50% on THAT box drew an ellipse, not the designed 32x32 circle. Fix: the
     <button> itself stays a floor-compliant, otherwise invisible hit area (background/border
     moved off it); the real 32x32 circle is an absolutely positioned `::before` layer, sized
     2rem square and centered inside the taller box via top/left 50% + translate, fully
     decoupled from whatever height the floor imposes. `border-radius: 50%` STAYS on the button
     itself too — not for any visible fill (it has none) but so the `:focus-visible` ring below
     traces a rounded/elliptical outline around the real 32x44 tap target instead of a
     sharp-cornered rectangle around what reads as a circular control (judged: the ring may
     track the larger hit area, not just the glyph — the task's other offered option). */
  .composer-control {
    display: inline-flex;
    position: relative;
    isolation: isolate; /* scopes the svg's z-index below to this button, nothing outside it */
    flex-shrink: 0;
    align-items: center;
    justify-content: center;
    width: 2rem; /* 32px, design-notes.md "Composer" */
    height: 2rem; /* the a11y floor overrides the RENDERED height to 44px; kept to record intent */
    padding: 0;
    border: none;
    border-radius: 50%; /* shapes the :focus-visible ring only, see comment above */
    background: transparent;
    color: var(--color-accent-contrast);
    cursor: pointer;
  }

  /* The designed 32x32 filled circle. Send (enabled) and stop both render this accent look;
     `.composer-send:disabled::before` below is the only override. */
  .composer-control::before {
    content: '';
    position: absolute;
    top: 50%;
    left: 50%;
    z-index: 0;
    width: 2rem;
    height: 2rem;
    transform: translate(-50%, -50%);
    border: 1px solid var(--color-accent);
    border-radius: 50%; /* tokens.md "Radii and spacing": send button = 50% */
    background: var(--color-accent);
  }

  .composer-control svg {
    position: relative;
    z-index: 1; /* stays above the ::before circle */
    width: 0.875rem;
    height: 0.875rem;
  }

  .composer-control:not(:disabled):hover {
    /* House convention for accent-filled primary buttons, e.g. FolderManageBar.svelte /
       TeamsSection.svelte's own ".primary-button:not(:disabled):hover". `filter` rasterizes the
       whole element as one layer, so it still brightens the ::before circle and glyph together. */
    filter: brightness(1.05);
  }

  .composer-control:focus-visible {
    outline: none;
    box-shadow: var(--focus-ring-accent);
  }

  .composer-send:disabled {
    color: var(--color-text-faint);
    cursor: default; /* design-notes.md "Known prototype defect" names this exact inactive look */
  }

  .composer-send:disabled::before {
    border-color: var(--color-border);
    background: var(--color-surface);
  }
</style>
