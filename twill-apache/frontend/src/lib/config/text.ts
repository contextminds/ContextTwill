/**
 * Resolves a configured {@link LocalizedText} (a plain string, or an object keyed by interface
 * locale code) to the display string for one active interface locale (spec FR-016a; research.md
 * D-005). A plain string IS the configuration's default-interface-language entry; an object form
 * resolves active-locale-first, falling back to the default-locale entry when the active locale
 * has no entry.
 *
 * LEAF MODULE — zero `$lib`/`$app` imports (research.md D-001, AGENTS.md "Leaf-module rule"):
 * relative imports only (`./types`), so this module stays importable from the standalone
 * `tests/live/vitest.config.ts` (no SvelteKit runtime, no `$lib`/`$app` resolution). Deliberately
 * has NO Paraglide import — Paraglide compiles static message catalogs at build time, while
 * configured texts arrive at runtime and vary per workspace. The config store
 * (`context/index.svelte.ts`, T017) binds `activeLocale`/`defaultLocale` to Paraglide's current
 * and base locale reactively and calls this pure function; `resolveText` itself knows nothing
 * about Paraglide.
 */

import type { LocalizedText } from './types';

/**
 * Resolves `text` for `activeLocale`, falling back to `defaultLocale` (FR-016a).
 *
 * Validation (`validate.ts` rules X3/X4) requires every object-form {@link LocalizedText} on a
 * validated document to carry the `defaultLocale` key, so on a validated document this always
 * returns a real, non-empty entry via one of the first two branches below. Totality (never
 * throws, always returns a string) holds for any VALIDATED `LocalizedText` — the type already
 * excludes `null`/`undefined`, so a well-typed but unvalidated object (neither the active nor
 * the default entry present) is also handled: it falls back to any entry the object happens to
 * carry, and only if the object is entirely empty does it return `''`. This defensive tail
 * exists purely so a caller (or a document that skipped validation) can never crash on a lookup
 * miss; it does not extend the contract to values outside the `LocalizedText` type itself.
 *
 * @param text - The configured text: a plain string, or an object keyed by locale code.
 * @param activeLocale - The interface locale currently in effect.
 * @param defaultLocale - The configuration's default interface locale
 *   (`interfaceLanguage.default`).
 * @returns The active-locale entry, else the default-locale entry, else (defensive fallback) any
 *   entry present on `text`, else `''`.
 */
export function resolveText(
  text: LocalizedText,
  activeLocale: string,
  defaultLocale: string
): string {
  if (typeof text === 'string') {
    return text;
  }

  const activeEntry = text[activeLocale];
  if (activeEntry !== undefined) {
    return activeEntry;
  }

  const defaultEntry = text[defaultLocale];
  if (defaultEntry !== undefined) {
    return defaultEntry;
  }

  const [firstEntry] = Object.values(text);
  return firstEntry ?? '';
}
