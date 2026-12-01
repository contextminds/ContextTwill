<script lang="ts">
  /**
   * ActivityIndicator — the transient "the assistant is working" row shown while a turn streams
   * (feature 011-ai-assistant, T031). Authoritative contract:
   * `ActivityIndicator.svelte.test.ts` (T020) — this component matches its pinned prop/DOM
   * contract exactly.
   *
   * PRESENTATIONAL ONLY (decisions-log.md "T017" seam #2): the entire prop surface is
   * `{ activity: Activity | null }` — no store import. `context.svelte.ts` (T025) owns deciding
   * WHEN a turn has an `Activity` at all; `MessageThread.svelte` (T030) mounts this component
   * straight off that store slice (decisions-log.md "T025" wiring note) — `AssistantPane.svelte`
   * never imports it directly.
   *
   * LABEL RULE (research.md D-002/D-003, decisions-log.md "T018–T021" — the one piece of logic
   * this component owns): `activity?.detail ?? m.assistant_thinking()`. `state` never drives the
   * label, only `detail` does — `activity === null` (no status/toolData line has arrived yet) and
   * `activity.detail === undefined` (a state has arrived but no human string with it, e.g. a bare
   * `{state: 'thinking'}`) render the SAME generic default; the component never waits for a
   * `thinking` line that may never come. Once `detail` is present it renders VERBATIM
   * (`toolData.context` strings such as `"6 items found."`) — never summarized, wrapped, or
   * re-localized (a detail string is backend data, not a catalog key).
   *
   * ACCESSIBILITY (design-notes.md "Accessibility notes beyond the prototype"): the root is a
   * polite live region (`role="status"`, implicit `aria-live="polite"` per the ARIA spec) so a
   * screen-reader user learns the turn is working without focus ever moving — the same posture
   * `StatusChip.svelte` (010-document-upload-ingestion) already uses for an identical reason. The
   * dots are purely decorative (the label text is the only informative content) and are marked
   * `aria-hidden`, mirroring `Dashboard.svelte`'s own skeleton-block convention.
   *
   * STYLE (design-notes.md "Component anatomy" → "Activity indicator"; tokens.md "Colour mapping"
   * lists "indicator dots" under `--color-text-faint`, which this component also uses for the
   * label text to keep the dots and their caption one visual register): three 5px dots, a 1.2s
   * staggered pulse with 0.2s per-dot offsets — the keyframe shape (opacity dip at 0%/100%, full
   * at 50%) and the `prefers-reduced-motion` cutoff mirror the codebase's existing pulse
   * convention (`Dashboard.svelte`'s `dashboard-skeleton-pulse`,
   * `RelatedItems.svelte`'s `related-items-skeleton-pulse`, `StatusChip.svelte`'s spin — no
   * pulse/spin animation in this repo ships without one). Label size is the implementer's call
   * within design-notes.md's pinned 12–12.5px range; 12.5px matches this feature's own
   * `MarkdownTable.svelte` "rich content" register rather than the composer disclaimer's smaller
   * 10.5px, since this text carries real informational content once a turn is under way, not
   * boilerplate.
   */
  import type { Activity } from '$lib/assistant';
  import { m } from '$lib/paraglide/messages';

  let { activity }: { activity: Activity | null } = $props();

  const label = $derived(activity?.detail ?? m.assistant_thinking());
</script>

<div class="activity-indicator" data-testid="activity-indicator" role="status">
  <span class="dots" data-testid="activity-indicator-dots" aria-hidden="true">
    <span class="dot"></span>
    <span class="dot"></span>
    <span class="dot"></span>
  </span>
  <span class="label" data-testid="activity-indicator-label">{label}</span>
</div>

<style>
  .activity-indicator {
    display: inline-flex;
    align-items: center;
    gap: 0.5rem; /* 8px, local literal — the gap between the dot cluster and the label */
  }

  .dots {
    display: inline-flex;
    align-items: center;
    gap: 0.1875rem; /* 3px, local literal between the 5px dots */
  }

  .dot {
    width: 0.3125rem; /* 5px, design-notes.md "Component anatomy" -> "Activity indicator" */
    height: 0.3125rem;
    border-radius: 50%;
    background: var(--color-text-faint);
    animation: activity-indicator-pulse 1.2s ease-in-out infinite;
  }

  /* design-notes.md: "staggered pulse (1.2s, 0.2s offsets)" — the first dot runs unshifted. */
  .dot:nth-child(2) {
    animation-delay: 0.2s;
  }

  .dot:nth-child(3) {
    animation-delay: 0.4s;
  }

  @keyframes activity-indicator-pulse {
    0%,
    100% {
      opacity: 0.6;
    }
    50% {
      opacity: 1;
    }
  }

  .label {
    /* tokens.md pairs "indicator dots" with this same token */
    color: var(--color-text-faint);
    font-size: 0.78125rem; /* 12.5px — see header comment "STYLE" for the range/choice */
    line-height: 1.4;
  }

  @media (prefers-reduced-motion: reduce) {
    .dot {
      animation: none;
    }
  }
</style>
