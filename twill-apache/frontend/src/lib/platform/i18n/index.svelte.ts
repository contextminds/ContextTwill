import {
  getLocale,
  overwriteGetLocale,
  setLocale as setParaglideLocale
} from '$lib/paraglide/runtime';

export type AppLanguage = 'cs' | 'en';

class I18nState {
  language = $state<AppLanguage>('en');
}

export const i18n = new I18nState();

overwriteGetLocale(() => i18n.language);

export function applyLanguage(lang: AppLanguage): void {
  i18n.language = lang;
  setParaglideLocale(lang, { reload: false });

  if (typeof document !== 'undefined') {
    document.documentElement.lang = lang;
  }
}

export function currentLanguage(): AppLanguage {
  const locale = getLocale();
  return locale === 'cs' ? 'cs' : 'en';
}
