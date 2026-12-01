<script lang="ts">
  /**
   * NoteRow — one note's date, body, and source-document link (feature 006-item-detail-sidebar,
   * T033; design-notes.md "Note row"; contracts/item-detail-panel.md "Note row (FR-008, FR-010,
   * FR-011)"). Rendered once per note by `NotesSection.svelte`, which has already filtered
   * (`notes.ts`) and sorted (its own newest-first ordering) the list by the time a note reaches
   * here — this component has no visibility into either concern.
   *
   * DERIVATION (total — never throws, Constitution II):
   * - Date: `note.date` (`number | null`, already ms — converted once at the `parse.ts` boundary,
   *   D-002) -> `formatDateValue(note.date, locale)`; `null` (defensive — the wire value was
   *   missing/unparseable) -> the date node is genuinely ABSENT, never a placeholder. Always a
   *   real, precise instant — unlike a date-typed PROPERTY value, a note date is never imprecise.
   * - Body: `note.body` verbatim, in full — never clamped (design-notes "Not clamped: notes show
   *   in full").
   * - Source — two mutually exclusive forms (FR-010/FR-011):
   *   - `note.source !== null` -> an ENABLED `<button>` labeled by `note.source.name` (delta 1:
   *     the real link label is the document name only — no invented page/item meta line).
   *     Activating it calls `downloadSourceFile(source.graphId, source.fileName)`
   *     (`$lib/item-detail`, OP-3, D-008 — a same-origin request, never the absolute wire URL). ANY
   *     rejection is logged via `console.error`, and MOST are additionally a truthful,
   *     non-blocking, VISIBLE failure (Constitution II): `sourceError`, rendered at
   *     `[data-testid="note-source-error"]` — REVIEW FIX, mirrors `LibraryContext.editError`'s
   *     house pattern (`src/lib/library/context.svelte.ts`): a reactive, per-row error, cleared at
   *     the START of every activation attempt (so a SUBSEQUENT successful download removes a stale
   *     error) and never set on success. The message is `m.item_detail_source_error_forbidden()`
   *     for an `ItemDetailApiError` with `status === 403` (T053, FR-011/SC-003 — the document
   *     exists in metadata but this user is forbidden from it, a genuine per-document
   *     authorization outcome; `$lib/item-detail/api.ts`'s `downloadSourceFile` narrows
   *     `authFetch`'s session-expiry interception to `{401}` specifically so this reaches here
   *     instead of triggering an app-wide sign-in redirect), and the generic, retry-suggesting
   *     `m.item_detail_source_error()` for every OTHER `ItemDetailApiError` status (e.g. 404
   *     "missing") and any other rejection that is NEITHER an `ItemDetailApiError` NOR a
   *     `SessionExpiredError`. A `SessionExpiredError` (`$lib/auth`) — FIX 2026-07-19 (review),
   *     Constitution II — is the ONE rejection that sets NO message at all: a genuine 401 on THIS
   *     endpoint means `authFetch` has ALREADY started an in-flight redirect to sign-in before
   *     throwing, so this row, and the whole panel, is being TORN DOWN, not staying up for a retry
   *     — the generic "Try again" copy would be UNTRUTHFUL, since no such retry is actually being
   *     offered. It is still caught LOCALLY, never re-thrown (see {@link activateSource}'s own doc
   *     for why that departs from this codebase's usual "`SessionExpiredError` propagates
   *     unchanged" idiom) — it just leaves `sourceError` unset; the in-flight redirect itself is
   *     the only user-visible feedback for that one cause. The row and the rest of the panel stay
   *     fully usable throughout for every OTHER cause.
   *   - `note.source === null` -> a DISABLED, non-interactive control whose reason is exposed as
   *     VISIBLE TEXT, never only a `title` (FR-011/"Accessibility & i18n"). Our internal
   *     `SourceDocument | null` model carries no per-cause reason field (unlike the prototype's
   *     richer `inaccessibleReason`) — absent metadata and a pattern-guard failure both collapse
   *     to `source: null` upstream in `parse.ts` (`parseNoteSource`), so the reason text is the
   *     SAME generic, static `m.item_detail_source_unavailable_reason()` regardless of cause,
   *     styled as design's "reason" sub-line (there is no separate "title" line here, since we
   *     have no document name to show in this branch). A document that is genuinely
   *     missing/inaccessible is NOT one of those causes — `parse.ts` never probes whether a
   *     pattern-matching `srcDocument` actually exists (D-008: no `HEAD` pre-probe) — so that
   *     third cause (`contracts/item-detail-panel.md:185-187`) instead reaches the ENABLED branch
   *     above and is caught only at ACTIVATION time (T053). The note itself still renders in full
   *     either way — never a silent omission.
   *
   * Props:
   * - `note`: the note to render (`ItemNote`, `$lib/item-detail`).
   * - `locale`: the active interface locale, injected — drives `formatDateValue` (mirrors
   *   `PropertyValue`'s identical injected-locale convention; never read from Paraglide
   *   internally).
   */
  import { SessionExpiredError } from '$lib/auth';
  import { ArrowSquareOut, Lock } from '$lib/components/icons';
  import {
    downloadSourceFile,
    formatDateValue,
    ItemDetailApiError
  } from '$lib/item-detail';
  import type { ItemNote, SourceDocument } from '$lib/item-detail';
  import { m } from '$lib/paraglide/messages';

  let { note, locale }: { note: ItemNote; locale: string } = $props();

  const formattedDate = $derived(
    note.date === null ? null : formatDateValue(note.date, locale)
  );

  /** REVIEW FIX (Constitution II, "truthful, non-blocking failure — never a silent no-op") — the
   *  most recent source-activation's truthful failure message: `m.item_detail_source_error_forbidden()`
   *  for a confirmed `status === 403` (T053, FR-011/SC-003 — a permission-denied outcome is NOT a
   *  "try again" situation, so it gets its own honest copy rather than reusing the generic
   *  retry-suggesting message), `m.item_detail_source_error()` for every other rejection EXCEPT a
   *  `SessionExpiredError` (`$lib/auth`, FIX 2026-07-19 — see {@link activateSource}, which sets
   *  no message at all for that one case), or `null` when there is none to show. Mirrors
   *  `LibraryContext.editError`'s house pattern (`src/lib/library/context.svelte.ts`): cleared at
   *  the START of every {@link activateSource} attempt so a SUBSEQUENT successful activation
   *  removes a stale error; never set on success. */
  let sourceError = $state<string | null>(null);

  /** Activates a note's source-document link (FR-010): rebuilds no URL of its own — `source` was
   *  already resolved to a same-origin `{graphId, fileName}` pair by `parse.ts`/`source.ts`
   *  (D-008) — and requests it via `downloadSourceFile`. `preventDefault` guards against this
   *  handler ever being reused on a real anchor in the future; the current `<button type="button">`
   *  never navigates on its own. See the module header for the truthful-failure contract.
   *
   *  T053 (FR-011/SC-003), REFINED 2026-07-19 (review, Constitution II): a rejection sets a stated
   *  {@link sourceError} UNLESS it is a `SessionExpiredError` — an `ItemDetailApiError` with
   *  `status === 403` gets the forbidden-specific message (the document exists in metadata but
   *  this user is forbidden from it, a genuine per-document authorization outcome;
   *  `$lib/item-detail/api.ts`'s `downloadSourceFile` pins `authFetch`'s session-expiry
   *  interception to `{401}`, so a real 403 reaches here as a normal error instead of
   *  an app-wide sign-in redirect); every other `ItemDetailApiError` status (e.g. 404 "missing")
   *  or any other non-`SessionExpiredError` rejection gets the generic message. A
   *  `SessionExpiredError` (a genuine 401 on THIS endpoint) sets NO message: `authFetch` has
   *  ALREADY started an in-flight redirect to sign-in before throwing, so this row — and the whole
   *  panel — is being TORN DOWN, not staying up for a retry; offering the generic "Try again" copy
   *  would be UNTRUTHFUL, since there is no such retry actually on offer (Constitution II). Never
   *  re-thrown EITHER way: this handler is invoked fire-and-forget from `onclick`, with no
   *  awaiting caller to propagate a rejection to (unlike `context.svelte.ts`'s methods, so this
   *  deliberately does NOT mirror their "SessionExpiredError propagates unchanged" idiom — here it
   *  is swallowed locally regardless of cause, just silently for this one cause instead of with a
   *  message). */
  async function activateSource(
    source: SourceDocument,
    event: MouseEvent
  ): Promise<void> {
    event.preventDefault();
    sourceError = null;
    try {
      await downloadSourceFile(source.graphId, source.fileName);
    } catch (error) {
      console.error('Failed to download note source document', error);
      if (error instanceof SessionExpiredError) {
        // Real session expiry: `authFetch` has ALREADY begun redirecting to sign-in before this
        // rejection ever reached us, so the panel is mid-teardown, not awaiting a retry here.
        // Leave `sourceError` unset (already cleared above) rather than render the generic
        // "Try again" copy, which would be untruthful about a retry that isn't actually offered.
        return;
      }
      sourceError =
        error instanceof ItemDetailApiError && error.status === 403
          ? m.item_detail_source_error_forbidden()
          : m.item_detail_source_error();
    }
  }
</script>

<div class="note-row" data-testid="note-row">
  {#if formattedDate !== null}
    <span class="note-date" data-testid="note-date">{formattedDate}</span>
  {/if}

  <p class="note-body" data-testid="note-body">{note.body}</p>

  {#if note.source !== null}
    {@const source = note.source}
    <button
      type="button"
      class="note-source"
      data-testid="note-source"
      aria-label={m.item_detail_source_open({ name: source.name })}
      onclick={(event) => activateSource(source, event)}
    >
      <ArrowSquareOut size={12} aria-hidden="true" />
      <span class="note-source-title">{source.name}</span>
    </button>
    {#if sourceError !== null}
      <p class="note-source-error" data-testid="note-source-error" role="alert">
        {sourceError}
      </p>
    {/if}
  {:else}
    <div
      class="note-source-disabled"
      data-testid="note-source-disabled"
      aria-disabled="true"
    >
      <Lock size={12} aria-hidden="true" />
      <span class="note-source-reason"
        >{m.item_detail_source_unavailable_reason()}</span
      >
    </div>
  {/if}
</div>

<style>
  .note-row {
    display: flex;
    flex-direction: column;
    gap: 0.375rem; /* 6px — design-notes "NoteCard" internals gap */
    padding: 0.625rem 0.75rem; /* 10px 12px */
    border: 1px solid var(--color-border-soft);
    border-radius: var(--radius-surface); /* 7px */
    background: var(
      --color-bg
    ); /* recessed well vs the panel surface — tokens.md "Note on --color-bg inside the panel" */
  }

  .note-date {
    color: var(--color-text-faint);
    font-family: var(--font-mono);
    font-size: 0.625rem; /* 10px */
  }

  .note-body {
    margin: 0;
    color: var(--color-text-muted);
    font-size: 0.78125rem; /* 12.5px */
    line-height: 1.55;
    /* FIX 2026-07-21 (decisions-log.md "Note bodies preserve authored line breaks"): note bodies
       are verbatim backend text and real live data DOES carry newlines in them (probed against
       staging: multi-line bodies with blank-line-separated paragraphs and bullet lists). The
       initial `white-space: normal` collapsed every one of those into a single space, rendering
       an authored multi-paragraph note as one run-on block — a silent loss of authored structure
       (Constitution II). `pre-wrap`, not `pre`: newlines are honored, but long lines still WRAP
       at the panel's width. `overflow-wrap: break-word` below stays load-bearing alongside it —
       it is what keeps a long unbroken token (a URL, an id) from overflowing horizontally. */
    white-space: pre-wrap;
    overflow-wrap: break-word;
  }

  .note-source,
  .note-source-disabled {
    display: flex;
    align-items: center;
    gap: 0.5rem; /* 8px */
    padding: 0.4375rem 0.625rem; /* 7px 10px */
    border-radius: 0.375rem; /* 6px — local step down from --radius-surface, tokens.md "Radii" */
    font: inherit;
  }

  .note-source {
    border: 1px solid var(--color-border);
    background: none;
    color: var(--color-text);
    cursor: pointer;
    text-decoration: none;
  }

  .note-source:hover {
    background: var(--color-hover);
  }

  .note-source:focus-visible {
    outline: none;
    box-shadow: var(--focus-ring-accent);
  }

  .note-source :global(svg) {
    flex-shrink: 0;
    color: var(--color-text-faint);
  }

  .note-source-title {
    overflow-wrap: break-word;
    font-size: 0.71875rem; /* 11.5px — design-notes "source title" */
  }

  /* REVIEW FIX (Constitution II) — not covered by design-notes (added after prototype
     extraction); mirrors DocumentDetail.svelte's `.error-line` truthful-failure convention
     (same danger tokens/radius), scaled to this row's compact type scale. Flagged for
     visual-conformance sign-off. */
  .note-source-error {
    margin: 0;
    padding: 0.4375rem 0.625rem; /* 7px 10px */
    border: 1px solid var(--color-danger-line);
    border-radius: var(--radius-control);
    background: var(--color-danger-soft);
    color: var(--color-danger);
    font-size: 0.71875rem; /* 11.5px — matches .note-source-title */
    overflow-wrap: break-word;
  }

  .note-source-disabled {
    gap: 0.4375rem; /* 7px — design-notes "Disabled / inaccessible" gap */
    border: 1px solid var(--color-warning-line);
    background: var(--color-warning-soft);
    opacity: 0.85;
  }

  .note-source-disabled :global(svg) {
    flex-shrink: 0;
    color: var(--color-warning);
  }

  .note-source-reason {
    color: var(--color-warning);
    font-family: var(--font-mono);
    font-size: 0.625rem; /* 10px — design-notes "reason" sub-line size */
  }
</style>
