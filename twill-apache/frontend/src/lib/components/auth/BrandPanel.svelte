<script lang="ts">
  import { m } from '$lib/paraglide/messages';
  import { Buildings, ChartLineUp, ShieldCheck } from '$lib/components/icons';

  const year = new Date().getFullYear();

  const features = [
    { icon: ShieldCheck, label: m.auth_brand_feature_access },
    { icon: ChartLineUp, label: m.auth_brand_feature_tracking },
    { icon: Buildings, label: m.auth_brand_feature_built_for }
  ];
</script>

<aside class="brand-panel" aria-hidden="true">
  <img class="logo" src="/brand/twill-logo-dark.png" alt="" />

  <div class="value-prop">
    <h2 class="headline">{m.auth_brand_headline()}</h2>
    <p class="body">{m.auth_brand_body()}</p>

    <ul class="features">
      {#each features as feature (feature.label)}
        <li class="feature-row">
          <span class="tile"><feature.icon size={14} /></span>
          <span class="feature-text">{feature.label()}</span>
        </li>
      {/each}
    </ul>
  </div>

  <p class="footer">{m.auth_brand_footer({ year: String(year) })}</p>
</aside>

<style>
  .brand-panel {
    position: relative;
    display: flex;
    flex-direction: column;
    flex: 0 0 26.25rem;
    overflow: hidden;
    padding: 3rem 2.75rem;
    background: var(--color-brand-panel-bg);
    color: var(--color-brand-panel-fg);
  }

  .brand-panel::before,
  .brand-panel::after {
    content: '';
    position: absolute;
    border-radius: 50%;
    background: var(--color-brand-panel-accent-soft);
    pointer-events: none;
  }

  .brand-panel::before {
    inset-block-end: -10%;
    inset-inline-end: -10%;
    width: 37.5rem;
    height: 31.25rem;
    opacity: 0.12;
  }

  .brand-panel::after {
    inset-block-start: -10%;
    inset-inline-start: -10%;
    width: 18.75rem;
    height: 18.75rem;
    opacity: 0.07;
  }

  .logo {
    position: relative;
    align-self: flex-start;
    height: 1.75rem;
    width: auto;
    margin-block-end: auto;
  }

  .value-prop {
    position: relative;
    padding-block-start: 4rem;
  }

  .headline {
    margin: 0 0 1rem;
    font-size: 1.375rem;
    font-weight: 600;
    line-height: 1.35;
    letter-spacing: -0.02em;
    color: var(--color-brand-panel-fg);
  }

  .body {
    margin: 0 0 2.75rem;
    font-size: 0.84375rem;
    line-height: 1.7;
    color: rgb(from var(--color-brand-panel-fg) r g b / 50%);
  }

  .features {
    display: flex;
    flex-direction: column;
    gap: 0.875rem;
    margin: 0;
    padding: 0;
    list-style: none;
  }

  .feature-row {
    display: flex;
    align-items: center;
    gap: 0.625rem;
  }

  .tile {
    display: inline-grid;
    flex: none;
    place-items: center;
    width: 1.75rem;
    height: 1.75rem;
    border-radius: 0.375rem;
    border: 1px solid var(--color-brand-panel-accent-line);
    background: var(--color-brand-panel-accent-soft);
    color: var(--color-brand-panel-accent);
  }

  .feature-text {
    font-size: 0.78125rem;
    line-height: 1.4;
    color: rgb(from var(--color-brand-panel-fg) r g b / 60%);
  }

  .footer {
    position: relative;
    margin: 3.5rem 0 0;
    font-family: var(--font-mono);
    font-size: 0.6875rem;
    color: rgb(from var(--color-brand-panel-fg) r g b / 25%);
  }

  @media (max-width: 47.5rem) {
    .brand-panel {
      display: none;
    }
  }
</style>
