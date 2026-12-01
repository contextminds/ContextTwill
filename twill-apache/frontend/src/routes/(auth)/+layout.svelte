<script lang="ts">
  import LanguageSwitch from '$lib/components/platform/LanguageSwitch.svelte';
  import ThemeSwitch from '$lib/components/platform/ThemeSwitch.svelte';
  import BrandPanel from '$lib/components/auth/BrandPanel.svelte';

  let { children } = $props();
</script>

<div class="auth-frame">
  <BrandPanel />

  <main id="content" class="form-column">
    <img class="mobile-logo" src="/brand/twill-logo-light.png" alt="Twill" />

    <div class="form-block">
      {@render children()}
    </div>

    <footer class="form-footer">
      <ThemeSwitch />
      <LanguageSwitch />
    </footer>
  </main>
</div>

<style>
  .auth-frame {
    display: flex;
    min-height: 100vh;
    background: var(--color-bg);
  }

  .form-column {
    display: flex;
    flex: 1 1 auto;
    flex-direction: column;
    align-items: center;
    justify-content: center;
    overflow-y: auto;
    padding: 3rem 1.5rem;
  }

  .mobile-logo {
    display: none;
    height: 1.625rem;
    width: auto;
    margin-block-end: 2rem;
  }

  .form-block {
    width: 100%;
    max-width: 25rem;
  }

  .form-footer {
    display: flex;
    flex-wrap: wrap;
    justify-content: center;
    gap: 0.5rem;
    width: 100%;
    max-width: 25rem;
    margin-block-start: 2rem;
  }

  @media (max-width: 47.5rem) {
    .mobile-logo {
      display: block;
    }
  }
</style>
