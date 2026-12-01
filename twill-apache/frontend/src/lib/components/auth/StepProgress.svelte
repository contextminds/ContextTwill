<script lang="ts">
  import { Check } from '$lib/components/icons';
  import { m } from '$lib/paraglide/messages';

  let { currentStep }: { currentStep: 1 | 2 } = $props();

  const steps = [
    { number: 1, label: m.auth_register_step_details },
    { number: 2, label: m.auth_register_step_verify }
  ] as const;

  function stateFor(stepNumber: number): 'done' | 'active' | 'upcoming' {
    if (stepNumber < currentStep) {
      return 'done';
    }

    return stepNumber === currentStep ? 'active' : 'upcoming';
  }
</script>

<div
  class="step-progress"
  role="list"
  aria-label={m.auth_register_step_details()}
>
  {#each steps as step, i (step.number)}
    {@const state = stateFor(step.number)}
    <div class="step" role="listitem">
      <div class="circle {state}">
        {#if state === 'done'}
          <Check size={11} />
        {:else}
          <span class="numeral">{step.number}</span>
        {/if}
      </div>
      <span class="label {state}">{step.label()}</span>
    </div>
    {#if i < steps.length - 1}
      <div class="connector" class:done={state === 'done'}></div>
    {/if}
  {/each}
</div>

<style>
  .step-progress {
    display: flex;
    align-items: flex-start;
    margin-block-end: 1.75rem;
  }

  .step {
    display: flex;
    flex-direction: column;
    align-items: center;
    gap: 0.375rem;
    flex: none;
  }

  .circle {
    display: inline-grid;
    place-items: center;
    width: 1.5rem;
    height: 1.5rem;
    border-radius: 50%;
    background: var(--color-border);
  }

  .circle.done {
    background: var(--color-accent);
    color: var(--color-accent-contrast);
  }

  .circle.active {
    background: var(--color-accent-soft);
    border: 1.5px solid var(--color-accent);
    color: var(--color-accent);
  }

  .numeral {
    font-family: var(--font-mono);
    font-size: 0.625rem;
    font-weight: 600;
    color: var(--color-text-faint);
  }

  .circle.active .numeral,
  .circle.done .numeral {
    color: inherit;
  }

  .label {
    font-size: 0.65625rem;
    color: var(--color-text-faint);
  }

  .label.active {
    font-weight: 600;
    color: var(--color-accent);
  }

  .label.done {
    color: var(--color-text-muted);
  }

  .connector {
    flex: 1;
    align-self: center;
    height: 1.5px;
    margin: 0 0.5rem;
    margin-block-end: 1.25rem;
    background: var(--color-border);
  }

  .connector.done {
    background: var(--color-accent);
  }
</style>
