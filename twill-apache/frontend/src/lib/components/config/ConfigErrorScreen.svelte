<script lang="ts">
  /**
   * ConfigErrorScreen — operator-facing replacement for the workspace content area
   * when `$lib/config` activation for the current workspace terminates in a
   * non-`active` state (contracts/config-context.md "Error rendering"; research.md
   * D-009). The surrounding shell chrome (sidebar/topbar/workspace switcher) stays
   * mounted — this component only replaces the content area — following the
   * prototype's `InaccessibleState` layout: centered icon, heading, message
   * (design/design-notes.md "Prototype analogs for the operator error screens").
   * `src/routes/(app)/w/[workspaceId]/+layout.svelte` mounts this component (T028);
   * this file only defines it.
   *
   * Props:
   * - `variant`: `'invalid'` — a configuration was obtained but failed validation
   *   (`config.state.status === 'invalid'`); renders the findings block below the
   *   message. `'unavailable'` — no configuration (live or cached) could be
   *   obtained at all (`config.state.status === 'unavailable'`); no findings block.
   * - `findings`: validation findings to list, meaningful only for the `invalid`
   *   variant. Each finding's `rule`/`path`/`message` is rendered VERBATIM — never
   *   translated, paraphrased, or run through the message catalog — because these
   *   are technical, operator-facing diagnostics (schema paths, rule ids,
   *   config-authoring detail) that have no meaningful translation (research.md
   *   D-009). Only this screen's own chrome text (headline/guidance/findings
   *   label) is localized, via the cs/en `config_error_*` catalog keys.
   */
  import { Warning } from '$lib/components/icons';
  import type { ConfigFinding } from '$lib/config';
  import { m } from '$lib/paraglide/messages';

  let {
    variant,
    findings = []
  }: {
    variant: 'invalid' | 'unavailable';
    findings?: ConfigFinding[];
  } = $props();

  const isInvalid = $derived(variant === 'invalid');
  const headline = $derived(
    isInvalid
      ? m.config_error_invalid_headline()
      : m.config_error_unavailable_headline()
  );
  const guidance = $derived(
    isInvalid
      ? m.config_error_invalid_guidance()
      : m.config_error_unavailable_body()
  );
</script>

<div class="config-error-screen">
  <Warning size={40} aria-hidden="true" />
  <h2 class="heading">{headline}</h2>
  <p class="guidance">{guidance}</p>

  {#if isInvalid}
    <div class="findings">
      <p class="findings-label">{m.config_error_invalid_findings_label()}</p>
      <ul class="findings-list" role="list">
        <!-- Key by index: defensive against duplicate rule+path findings (this
             static list renders once and never reorders), so an error screen
             can never itself crash on duplicate keys. -->
        {#each findings as finding, i (i)}
          <li role="listitem" class="finding">
            <p class="finding-summary">
              <span class="finding-rule">{finding.rule}</span>
              <span class="finding-path">{finding.path}</span>
            </p>
            <p class="finding-message">{finding.message}</p>
          </li>
        {/each}
      </ul>
    </div>
  {/if}
</div>

<style>
  .config-error-screen {
    display: flex;
    min-height: 100%;
    flex-direction: column;
    align-items: center;
    justify-content: center;
    gap: 0.75rem;
    padding: clamp(3rem, 10vh, 6rem) var(--space-page);
    text-align: center;
  }

  .config-error-screen :global(svg) {
    flex: none;
    color: var(--color-danger);
  }

  .heading {
    margin: 0;
    font-size: 1.25rem;
    font-weight: 600;
    letter-spacing: -0.02em;
    color: var(--color-text);
  }

  .guidance {
    margin: 0;
    max-width: 30rem;
    color: var(--color-text-muted);
    line-height: 1.6;
  }

  .findings {
    width: 100%;
    max-width: 34rem;
    margin-block-start: 0.75rem;
    text-align: start;
  }

  .findings-label {
    margin: 0 0 0.5rem;
    font-weight: 600;
    color: var(--color-text);
  }

  .findings-list {
    display: flex;
    flex-direction: column;
    margin: 0;
    padding: 0;
    overflow: hidden;
    list-style: none;
    border-inline-start: 3px solid var(--color-danger);
    border-radius: var(--radius-tile);
    background: var(--color-danger-soft);
    color: var(--color-danger);
    font-family: var(--font-mono);
    font-size: 0.8125rem;
  }

  .finding {
    padding: 0.625rem 0.875rem;
  }

  .finding + .finding {
    border-block-start: 1px solid var(--color-border);
  }

  .finding-summary {
    display: flex;
    flex-wrap: wrap;
    gap: 0.5rem;
    margin: 0;
    font-weight: 700;
  }

  .finding-message {
    margin: 0.25rem 0 0;
  }
</style>
