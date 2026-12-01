/**
 * Public surface of the domain & UI configuration engine (feature 004-domain-ui-configuration,
 * T010).
 *
 * Normative export list: specs/004-domain-ui-configuration/contracts/config-context.md.
 * Consumers — features 005 (dashboard), 006 (item detail), 011 (assistant), and the workspace
 * shell/layout — import from `$lib/config` only. This barrel is the ONLY sanctioned import
 * path; the internal module paths it re-exports from (`./types`, `./parse`, `./validate`,
 * `./resolve`, …) are not themselves a contract.
 *
 * At T010 this barrel fronted only the Foundational leaf pipeline: every type from
 * data-model.md §1 (raw document), §2 (resolved model) and §3 (validation findings), the two
 * typed failure classes (research.md D-006), `SUPPORTED_SCHEMA_MAJOR`, and the pure functions
 * `parse` / `validate` / `resolve`. It is EXTENDED, never replaced, by later tasks: T015 added
 * `resolveText`; T017 added `fetchWorkspaceSettings` / `WorkspaceSettingsResult` (T016) and the
 * `config` store / `ConfigState` (the context module); T032 (this revision) adds the four pure
 * presentation accessors (`itemTypePresentation`, `lifecyclePhase`, `valueDisplay`, `viewKind`
 * — data-model.md "Fallback accessors" / contracts/config-context.md "Resolver / fallback
 * functions").
 *
 * Deliberately NOT re-exported: `registerConfigActivation` is feature 003's shell activation
 * seam — owned by and imported from `$lib/shell`, not this barrel.
 *
 * T021 (feature 006-item-detail-sidebar, decisions-log.md D-IMPL-5) adds `INHERENT_PROPERTY_IDS`
 * / `InherentPropertyId`: `./types` already exported them (for `resolve.ts`/`validate.ts`'s own
 * internal use), but the barrel omitted them, leaving no sanctioned way for a consumer outside
 * `src/lib/config/**` to recognize the two reserved inherent-timestamp ids without re-declaring
 * the `'createdAt' | 'lastModified'` vocabulary itself (Constitution I) — `PropertyList.svelte`
 * is the first such consumer.
 */

export type {
  // Primitive / union aliases
  LocalizedText,
  Kind,
  KbKind,
  Datatype,
  Role,
  Phase,
  InherentPropertyId,
  // Raw document types (data-model.md §1)
  RawLanguageSet,
  RawCustomization,
  RawModel,
  RawItemType,
  RawDisplayName,
  RawNodeProperty,
  RawNodeValue,
  RawNodeNote,
  RawRelationshipType,
  RawView,
  RawOrderBy,
  RawFilter,
  RawColumnGrouping,
  RawGroupingOption,
  RawCardLayout,
  RawPresentation,
  RawItemDetail,
  RawFallback,
  RawAiTask,
  RawFeatures,
  RawMigrations,
  RawMigrationAlias,
  // Resolved model types (data-model.md §2)
  ResolvedConfig,
  ResolvedItemType,
  ResolvedProperty,
  ResolvedValue,
  ResolvedOrderBy,
  ResolvedFilter,
  ResolvedGroupingOption,
  ResolvedColumnGrouping,
  ResolvedCardLayout,
  ResolvedView,
  ResolvedNodeNote,
  ResolvedAssistantTask,
  // Validation-finding types (data-model.md §3)
  ConfigRule,
  ConfigFinding,
  // Accessor descriptor types (contracts/config-context.md)
  ItemTypePresentation,
  ValueDisplay
} from './types';
export {
  ConfigInvalidError,
  ConfigUnavailableError,
  INHERENT_PROPERTY_IDS,
  SUPPORTED_SCHEMA_MAJOR
} from './types';

export type { ParseResult } from './parse';
export { parse } from './parse';

export { validate } from './validate';

export { resolve } from './resolve';

export { resolveText } from './text';

export type { WorkspaceSettingsResult } from './api';
export { fetchWorkspaceSettings } from './api';

export type { ConfigState } from './context/index.svelte';
export { config } from './context/index.svelte';

export {
  isDateValuedProperty,
  itemTypePresentation,
  lifecyclePhase,
  valueDisplay,
  viewKind
} from './presentation';
