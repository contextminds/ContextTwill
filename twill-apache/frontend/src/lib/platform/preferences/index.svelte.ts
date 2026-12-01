import {
  applyLanguage,
  i18n,
  type AppLanguage
} from '$lib/platform/i18n/index.svelte';

export type AppearanceMode = 'light' | 'dark';

export const storageKeys = {
  theme: 'twill.theme',
  language: 'twill.language',
  authToken: 'twill.auth.token'
} as const;

class PreferencesState {
  theme = $state<AppearanceMode>('light');
  language = $state<AppLanguage>('en');
}

export const preferences = new PreferencesState();

let initialized = false;

export function defaultLanguageFromNavigator(
  languages: readonly string[] = []
): AppLanguage {
  return languages.some(
    (language) => language.toLowerCase().split('-')[0] === 'cs'
  )
    ? 'cs'
    : 'en';
}

export function readStoredTheme(
  storage: Pick<Storage, 'getItem'>
): AppearanceMode {
  const stored = storage.getItem(storageKeys.theme);
  return stored === 'dark' || stored === 'light' ? stored : 'light';
}

export function readStoredLanguage(
  storage: Pick<Storage, 'getItem'>,
  languages: readonly string[] = []
): AppLanguage {
  const stored = storage.getItem(storageKeys.language);

  if (stored === 'cs' || stored === 'en') {
    return stored;
  }

  return defaultLanguageFromNavigator(languages);
}

export function initPreferences(): void {
  if (typeof window === 'undefined' || initialized) {
    return;
  }

  initialized = true;
  const theme = readStoredTheme(window.localStorage);
  const language = readStoredLanguage(window.localStorage, navigator.languages);

  applyTheme(theme);
  applyStoredLanguage(language);
}

/**
 * Applies an appearance mode and refreshes the device cache to match.
 *
 * Same-value early-return: no-ops when `mode` already equals the current
 * IN-MEMORY `preferences.theme` — it does NOT compare against
 * `localStorage`, so a call that "agrees" with the in-memory value never
 * touches the DOM or the stored key, even if the stored key currently holds
 * something else. Otherwise applies `mode` to the DOM (`data-theme`,
 * `theme-color` meta) via `applyTheme` and writes it to the device cache
 * (`localStorage[twill.theme]`) so the two stay in sync.
 *
 * This early-return is why callers that need `mode` to WIN over a stale
 * device cache (e.g. `syncAccountPreferencesOnce`, 007-user-settings) must
 * ensure `preferences.theme` already reflects the real device value before
 * calling — see `initPreferences()` and its ordering requirement in
 * `(app)/w/[workspaceId]/+layout.ts` (a fixed bug: the account value can
 * equal the in-memory class default, which this early-return would
 * otherwise treat as "nothing to do" and leave the stale cached value in
 * place for a later `initPreferences()` to apply).
 */
export function setTheme(mode: AppearanceMode): void {
  if (preferences.theme === mode) {
    return;
  }

  applyTheme(mode);
  window.localStorage.setItem(storageKeys.theme, mode);
}

/**
 * Applies an interface language and refreshes the device cache to match.
 *
 * Same-value early-return: no-ops when `language` already equals the current
 * IN-MEMORY `preferences.language` — it does NOT compare against
 * `localStorage`, so a call that "agrees" with the in-memory value never
 * touches the DOM/i18n state or the stored key, even if the stored key
 * currently holds something else. Otherwise applies `language` via
 * `applyStoredLanguage` (`preferences.language`, `i18n.language`, and the
 * Paraglide runtime) and writes it to the device cache
 * (`localStorage[twill.language]`) so the two stay in sync.
 *
 * This early-return is why callers that need `language` to WIN over a stale
 * device cache (e.g. `syncAccountPreferencesOnce`, 007-user-settings) must
 * ensure `preferences.language` already reflects the real device value
 * before calling — see `initPreferences()` and its ordering requirement in
 * `(app)/w/[workspaceId]/+layout.ts` (a fixed bug: the account value can
 * equal the in-memory class default, which this early-return would
 * otherwise treat as "nothing to do" and leave the stale cached value in
 * place for a later `initPreferences()` to apply).
 */
export function setLanguage(language: AppLanguage): void {
  if (preferences.language === language) {
    return;
  }

  applyStoredLanguage(language);
  window.localStorage.setItem(storageKeys.language, language);
}

/**
 * Applies `mode` to the DOM and re-syncs the installed-app chrome colour.
 *
 * The `<meta name="theme-color">` value is READ FROM the live `--color-bg`
 * design token rather than written from a literal: `src/app.css` is the single
 * source of truth for the app background, and
 * `specs/001-app-platform-pwa/contracts/theme.md` requires the meta to track it
 * ("kept in sync with the active theme's background"). Feature 001 shipped a
 * literal pair here; feature 003 (T055) re-branded `app.css`, `app.html` and the
 * manifest but not this copy, leaving the runtime meta stuck on the superseded
 * `#f8faf6`/`#101815` and `e2e/installability.e2e.ts` red. Reading the token
 * makes that class of drift structurally impossible — do not reintroduce a
 * literal. The static copies that genuinely cannot read the token (app.html's
 * pre-hydration meta + no-flash script, static/manifest.webmanifest) are pinned
 * to it by `theme-color.test.ts`.
 *
 * `dataset.theme` is assigned first so `getComputedStyle` resolves the token for
 * the mode being applied. If the stylesheet has not loaded the token resolves
 * empty, and the meta is left as-is (app.html already seeded the correct value)
 * rather than being overwritten with a guess.
 */
function applyTheme(mode: AppearanceMode): void {
  preferences.theme = mode;

  if (typeof document === 'undefined') {
    return;
  }

  document.documentElement.dataset.theme = mode;
  const meta = document.querySelector<HTMLMetaElement>(
    'meta[name="theme-color"]'
  );
  const background = getComputedStyle(document.documentElement)
    .getPropertyValue('--color-bg')
    .trim();

  if (meta && background !== '') {
    meta.content = background;
  }
}

function applyStoredLanguage(language: AppLanguage): void {
  preferences.language = language;
  i18n.language = language;
  applyLanguage(language);
}
