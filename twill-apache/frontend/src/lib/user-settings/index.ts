/**
 * Public surface of the user-settings feature (007-user-settings). Consumers
 * (settings page, shell sidebar footer toggles, workspace layout,
 * `resetShellContext()`) import from this barrel only — the internal modules
 * (`./sync`'s module-private state, `./appearance-key`,
 * `$lib/shell/api`'s `getUserSettingsStrict`) are not part of this surface.
 *
 * Normative export list: specs/007-user-settings/contracts/preferences-sync.md
 * § "Exported surface ($lib/user-settings)".
 */

export {
  changeAppearance,
  changeLanguage,
  resetPreferenceSync,
  syncAccountPreferencesOnce,
  type ChangeResult,
  type SyncUser
} from './sync';
export { UpdateUserError, updateUser } from './api';
export type { AppearanceMode, AppLanguage } from '$lib/platform';
