<script lang="ts">
  /**
   * InlineFeedback — shared presentational feedback element for workspace-administration forms
   * (feature 008-workspace-team-admin, T025; design-notes.md section anatomies: the Teams
   * `ErrorBanner` shown above the add-member form on invalid input, and the transient
   * "Saved"/"Added"/"Created"/"Transferred" success badges in the Workspace/Teams/Admins/
   * Ownership sections; design/tokens.md danger + accent-soft mapping).
   *
   * Two independent visual KINDS selected by `kind` — not two colors of the same shape:
   * - `error`: a full-width banner (Warning icon, `--color-danger-soft` background,
   *   `--color-danger` text, a solid `--color-danger` left accent border over a softer
   *   `--color-danger-line` outline — mirrors `src/lib/components/auth/FormBanner.svelte`'s
   *   `error` variant, read as reference, not imported), `role="alert"`.
   * - `success`: a small inline chip/badge (Check icon, `--color-accent-soft` background,
   *   `--color-accent` text + border — the design's "accent-soft chip with check icon"),
   *   `role="status"`.
   *
   * Props: `{ kind: 'error' | 'success'; message: string; testid?: string }`. Purely
   * presentational: no internal timer, no dismiss affordance. The CALLER owns visibility
   * (wrapping an instance in `{#if}` / a local `$state` flag) and any auto-hide duration for the
   * transient success badge (design-notes.md "~2.5s") — mirroring how
   * `src/lib/components/settings/DisplayNameSection.svelte` (feature 007) already owns its own
   * ~2.8s success timer around the shared `FormBanner`, rather than baking timing into the
   * presentational component itself. `testid` lets a consumer stamp the exact contract testid
   * ITS OWN tests pin (e.g. `teams-create-error`, `member-add-error`) directly on this
   * component's root instead of wrapping it in an extra element; it defaults to
   * `inline-feedback-{kind}` when omitted.
   *
   * This is a deliberate 008-local restatement of the mechanically-similar `FormBanner`
   * (error/success tokens) and `library/ConfirmStrip` (danger token wiring) patterns — read as
   * reference, never cross-imported — keeping 008 self-contained (see decisions-log.md).
   */
  import { Check, Warning } from '$lib/components/icons';

  let {
    kind,
    message,
    testid
  }: {
    kind: 'error' | 'success';
    message: string;
    testid?: string;
  } = $props();

  const resolvedTestId = $derived(testid ?? `inline-feedback-${kind}`);
</script>

{#if kind === 'error'}
  <div class="error-banner" role="alert" data-testid={resolvedTestId}>
    <Warning size={15} aria-hidden="true" />
    <p>{message}</p>
  </div>
{:else}
  <div class="success-badge" role="status" data-testid={resolvedTestId}>
    <Check size={13} aria-hidden="true" />
    <span>{message}</span>
  </div>
{/if}

<style>
  .error-banner {
    display: flex;
    align-items: flex-start;
    gap: 0.5rem;
    padding: 0.625rem 0.75rem;
    border: 1px solid var(--color-danger-line);
    border-inline-start-width: 3px;
    border-inline-start-color: var(--color-danger);
    border-radius: var(--radius-control);
    background: var(--color-danger-soft);
    color: var(--color-danger);
    font-size: 0.8125rem;
    line-height: 1.5;
  }

  .error-banner p {
    flex: 1;
    margin: 0;
  }

  .error-banner :global(svg) {
    flex: none;
    margin-block-start: 0.125rem;
  }

  .success-badge {
    display: inline-flex;
    align-items: center;
    gap: 0.375rem;
    padding: 0.3125rem 0.625rem;
    border: 1px solid var(--color-accent-line);
    border-radius: var(--radius-control);
    background: var(--color-accent-soft);
    color: var(--color-accent);
    font-size: 0.8125rem;
    font-weight: 600;
    line-height: 1.2;
  }

  .success-badge span {
    white-space: nowrap;
  }

  .success-badge :global(svg) {
    flex: none;
  }
</style>
