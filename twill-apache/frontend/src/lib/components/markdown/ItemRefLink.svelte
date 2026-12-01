<script lang="ts">
  /**
   * ItemRefLink — the inline control an `itemRef` markdown token (`$lib/markdown`) renders as
   * (feature 011-ai-assistant, T028; MarkdownView.svelte.test.ts is the contract this must
   * satisfy).
   *
   * Renders as a real `<button type="button">`, NEVER an `<a>` (research.md D-009, D-011;
   * design-notes.md delta 5 "the outcome is composed by the client"). `uri` is a
   * `http://rknown.com/…` href the MODEL authored into its own answer text — untrusted content.
   * Letting it through as a plain anchor `href` would make that text a navigable link (and
   * `rknown.com` is an internal URI namespace, not a reachable host, so following it would send
   * the member off the app). A button has no navigation target at all: activating it only calls
   * `onItemRef(uri)`, which the page routes to the 006 `ItemDetailPanel`.
   *
   * `uri` is forwarded to `onItemRef` completely VERBATIM — never decoded, re-encoded, or
   * normalized (D-009). Real hrefs carry heavy, lossy percent-encoding (`%2F` for an encoded
   * slash inside the item name segment, `%3A`, `%26`, non-ASCII UTF-8 bytes like `%C3%A1`); any
   * decode/re-encode round-trip would corrupt the byte sequence 006's panel needs to resolve the
   * item, so this component performs no URI processing of any kind — it only closes over the
   * prop and hands it back unchanged.
   *
   * `children` is the link's label — the markdown link's own inline spans (e.g. `**Budget
   * proposal**`), rendered exactly as the caller composed them. This component does NOT fall
   * back to displaying the raw `uri` when a label is "empty": design-notes.md's "Label falls
   * back to the raw id when the item is missing" describes the PROTOTYPE's store-backed label
   * lookup — a concern of whatever resolves an item's display data, not of this render layer. A
   * markdown answer's link always carries its own label text, so there is no missing-label case
   * to substitute here; `children` is simply rendered as given.
   *
   * Props (frozen seam — decisions-log.md "T017"/"T018"; do not widen):
   * - `uri`: the item reference href, forwarded verbatim to `onItemRef`.
   * - `onItemRef`: called with exactly `uri` on activation (click or keyboard — native button
   *   behavior; no extra ARIA needed since the accessible name is the rendered label text).
   * - `children`: the label content.
   */
  import type { Snippet } from 'svelte';

  type Props = {
    uri: string;
    onItemRef: (uri: string) => void;
    children: Snippet;
  };

  let { uri, onItemRef, children }: Props = $props();
</script>

<button type="button" class="item-ref-link" onclick={() => onItemRef(uri)}>
  {@render children()}
</button>

<style>
  /* Inline flow, accent underline (tokens.md "Inline item reference"): reset every native button
     default that would otherwise break the surrounding text flow (block sizing, border,
     background, padding) and inherit typography from the paragraph it sits in. Weight and color
     are the only intentional overrides — this is the same treatment `auth/InlineLink.svelte`
     already uses for a plain accent text link, applied here to a <button>. No local
     :focus-visible override: the global rule in app.css (solid outline, 3px offset) already
     reads correctly on bare inline text and is the convention that component follows too. */
  .item-ref-link {
    display: inline;
    min-height: 0;
    padding: 0;
    border: 0;
    background: none;
    font: inherit;
    /* A button centers its text by default, so a link wrapping inside a table cell came out
       centered; it follows the surrounding text's alignment like any other inline span. */
    text-align: inherit;
    font-weight: 500;
    color: var(--color-accent);
    text-decoration: underline;
    text-decoration-color: var(--color-accent-line);
    text-underline-offset: 3px;
    cursor: pointer;
  }
</style>
