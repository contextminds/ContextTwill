export const platformReady = true;
export { currentLanguage, i18n, type AppLanguage } from './i18n/index.svelte';
export {
  clearApiCache,
  connectivity,
  fetchedAt,
  initConnectivity,
  markFetchFailed,
  markFetchSucceeded,
  servedFrom,
  type ResponseProvenance
} from './offline/index.svelte';
export {
  defaultLanguageFromNavigator,
  initPreferences,
  preferences,
  readStoredLanguage,
  readStoredTheme,
  setLanguage,
  setTheme,
  storageKeys,
  type AppearanceMode
} from './preferences/index.svelte';
export {
  initUpdateOnNavigation,
  updateDeliveryMode
} from './update/index.svelte';
