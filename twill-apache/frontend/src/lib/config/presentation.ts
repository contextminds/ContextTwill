/**
 * Pure, total "fallback accessor" functions for the domain & UI configuration engine
 * (feature 004, US4): degrade gracefully whenever RUNTIME data (an item's item-type id, its
 * lifecycle status value, one of its property values, or a view's classification) is not
 * covered by an otherwise-VALID {@link ResolvedConfig} — distinct from an invalid
 * configuration itself, which fails fast via `parse()`/`validate()` instead (FR-018). Every
 * export here is:
 *
 * - **Total**: never throws and never returns `undefined`, even for runtime data outside its
 *   typed signature (`null`/`undefined`/wrong-typed ids or values) — callers may hand these
 *   functions arbitrary backend-sourced data with no upfront guard.
 * - **Pure**: no I/O, no mutation of `cfg`/`view` or of the returned descriptor,
 *   deterministic on its inputs.
 * - **Domain-blind** (constitution Principle I): no item-type id, property id, or value id is
 *   ever special-cased in code — every mapping reads exclusively from `cfg`.
 *
 * Contract sources: `specs/004-domain-ui-configuration/data-model.md` "Fallback accessors"
 * and `contracts/config-context.md` "Resolver / fallback functions"; FR-010 (`viewKind`),
 * FR-014 (`itemTypePresentation`), FR-015 (`lifecyclePhase`), FR-016 (`valueDisplay`).
 *
 * LEAF MODULE — zero `$lib`/`$app` imports (research.md D-001, AGENTS.md "Leaf-module
 * rule"): relative imports only (`./types`), so this module stays importable from the
 * standalone `tests/live/vitest.config.ts` (no SvelteKit runtime, no `$lib`/`$app`
 * resolution).
 */

import type {
  ItemTypePresentation,
  ResolvedConfig,
  ResolvedView,
  ValueDisplay
} from './types';

/**
 * Resolves the display identity of an item type by id (FR-014): a declared item type's own
 * icon/color (`generic: false`), or — for an id the active configuration does not declare —
 * a generic descriptor built from `cfg.fallback` (`generic: true`).
 *
 * `name` echoes the raw `itemTypeId` back verbatim in BOTH branches, never a resolved
 * display string: this accessor takes no locale parameter (frozen signature), and none of
 * this module's other accessors resolve a `LocalizedText` field either — a polished,
 * localized item-type name is a separate concern for the caller, via `resolveText()`
 * (`./text`) against `cfg.itemTypesById.get(id)?.displayNameSingular` / `.displayNamePlural`.
 *
 * Total: `cfg.itemTypesById` is a `Map`, whose `.get()` never throws regardless of the
 * key's actual runtime type, so any `itemTypeId` — including `null`/`undefined`/non-string,
 * exceeding the typed `string` signature — that has no matching declared entry falls
 * through to the generic branch.
 *
 * @param cfg - The active workspace's resolved configuration.
 * @param itemTypeId - The item type id to resolve (a backend `stag`).
 * @returns The configured or generic-fallback presentation descriptor; never `undefined`.
 */
export function itemTypePresentation(
  cfg: ResolvedConfig,
  itemTypeId: string
): ItemTypePresentation {
  const itemType = cfg.itemTypesById.get(itemTypeId);

  if (itemType) {
    return {
      name: itemTypeId,
      icon: itemType.icon,
      color: itemType.color,
      generic: false
    };
  }

  return {
    name: itemTypeId,
    icon: cfg.fallback.icon,
    color: cfg.fallback.color,
    generic: true
  };
}

/**
 * Classifies a raw lifecycle-property value as `'open'` or `'closed'` (FR-015; constitution
 * "Configuration robustness"): a declared lifecycle value resolves to its declared `phase`.
 * An undeclared value, `null`, `undefined`, or a configuration that declares NO lifecycle
 * property at all (`cfg.roles.lifecycle` absent) all resolve to `'open'` — an item leaves
 * the active views only via an explicitly declared closed value, never silently through a
 * configuration gap.
 *
 * Total: never throws and always returns `'open'` or `'closed'`, even for a `rawValue`
 * outside its typed `string | null | undefined` signature (a `typeof` guard, not a type
 * assertion, keeps the lookup itself well-typed for any runtime input).
 *
 * @param cfg - The active workspace's resolved configuration.
 * @param rawValue - The item's raw lifecycle-property value (one of that property's declared
 *   `values[].id`), or `null`/`undefined` when the item carries no value for it.
 * @returns `'open'` or `'closed'`; never any other value.
 */
export function lifecyclePhase(
  cfg: ResolvedConfig,
  rawValue: string | null | undefined
): 'open' | 'closed' {
  const lifecycleProperty = cfg.roles.lifecycle;

  if (!lifecycleProperty) {
    return 'open';
  }

  const value =
    typeof rawValue === 'string'
      ? lifecycleProperty.valuesById.get(rawValue)
      : undefined;

  // A lifecycle value's `phase` is required by validation (rule X5) and therefore never
  // actually `null` here on a validated document; the `?? 'open'` is a defensive tail only,
  // consistent with this module's totality guarantee for input validation cannot rule out.
  return value?.phase ?? 'open';
}

/**
 * Resolves how to render one property's raw runtime value, driven by the property's own
 * declared `datatype` (FR-016): `timestamp` -> `{ kind: 'date' }`, `boolean` ->
 * `{ kind: 'yesNo' }`, `number` -> `{ kind: 'number' }`, `string` -> `{ kind: 'text' }`,
 * `array` -> `{ kind: 'list' }` — the datatype alone decides these five kinds, with no
 * lookup of `rawValue` itself. `enum` is the one datatype whose kind depends on the value:
 * a declared value resolves to `{ kind: 'chip', color }` (`color` is legitimately `null`
 * when that value configures none — a neutral chip, still a *declared* chip, distinct from
 * the fallback below); an undeclared value (including `null`/`undefined`/wrong-typed) falls
 * back to the same neutral text descriptor as an undeclared property.
 *
 * An undeclared `propertyId` (including `null`/`undefined`/wrong-typed, exceeding the typed
 * `string` signature) resolves to `{ kind: 'text', neutral: true }` — the uncovered-data
 * fallback shared with the undeclared-enum-value case.
 *
 * Total: never throws and always returns a valid {@link ValueDisplay}, for any
 * `propertyId`/`rawValue` combination.
 *
 * @param cfg - The active workspace's resolved configuration.
 * @param propertyId - The node-property id the value belongs to.
 * @param rawValue - The item's raw value for that property (shape depends on the property's
 *   declared datatype); only ever consulted for an `enum` property.
 * @returns A descriptor of how to render `rawValue`; never `undefined`.
 */
export function valueDisplay(
  cfg: ResolvedConfig,
  propertyId: string,
  rawValue: unknown
): ValueDisplay {
  const property = cfg.propertiesById.get(propertyId);

  if (!property) {
    return { kind: 'text', neutral: true };
  }

  switch (property.datatype) {
    case 'timestamp':
      return { kind: 'date' };
    case 'boolean':
      return { kind: 'yesNo' };
    case 'number':
      return { kind: 'number' };
    case 'string':
      return { kind: 'text' };
    case 'array':
      return { kind: 'list' };
    case 'enum': {
      const value =
        typeof rawValue === 'string'
          ? property.valuesById.get(rawValue)
          : undefined;
      return value
        ? { kind: 'chip', color: value.color }
        : { kind: 'text', neutral: true };
    }
    default:
      // Unreachable for a `ResolvedConfig` produced by `resolve()` (`Datatype` is a closed
      // set enforced structurally by `parse.ts`, rule S5) — kept as this module's defensive
      // totality tail against any exotic hand-built `ResolvedConfig`.
      return { kind: 'text', neutral: true };
  }
}

/**
 * Whether `propertyId` names a DECLARED property whose values are dates (FR-016-11's
 * "date-valued property"; `../bm-docs/contracts/entity-dates.md`) — the predicate every date
 * SITE (dashboard card date slot, table cell, item-detail row) uses to decide whether a raw wire
 * value must be read as one of the four normalized date shapes rather than as plain text.
 *
 * True for either config signal, since the shipped configurations use both and neither alone
 * covers them:
 * - `datatype: 'timestamp'` — the datatype `valueDisplay` already maps to `{ kind: 'date' }`;
 * - `role: 'dateTime'` — how `itemDate`/`itemEnteredKB` (and the domain date properties beside
 *   them) are declared, since a normalized date string's DATATYPE is legitimately `string`
 *   (`entity-dates.md` §2: values are stored as strings, never as epoch numbers, so a vague value
 *   can never be rendered as a fake exact date).
 *
 * Deliberately a SEPARATE accessor rather than a widening of {@link valueDisplay}: that
 * function's contract is "the property's own declared `datatype` decides the kind" (FR-016), and
 * folding a role into it would silently change every existing `kind` consumer. Domain-blind: no
 * property id is named here, only the two declared attributes (Constitution I).
 *
 * Total: an undeclared `propertyId` (including an inherent `createdAt`/`lastModified` id, which
 * is never a declared property and whose value is a number the caller reads off the item itself)
 * resolves to `false`, never a throw.
 */
export function isDateValuedProperty(
  cfg: ResolvedConfig,
  propertyId: string
): boolean {
  const property = cfg.propertiesById.get(propertyId);
  return property?.datatype === 'timestamp' || property?.role === 'dateTime';
}

/**
 * Returns a resolved view's already-classified `kind` (FR-010): `'kanbanColumns'` /
 * `'table'` for a recognized `views[].type`, `'unknown'` for anything else. The
 * classification itself happens once, in `resolve()` (`./resolve`) — the view-type set is
 * open at RUNTIME (relaxation R1), so an unrecognized `type` is a valid configured value,
 * never a validation failure. This accessor exists purely so callers read a view's kind
 * through the same uniform accessor surface as the other three. Consumers (005) render
 * `'unknown'` as a generic fallback view, never an error.
 *
 * Total: never throws and always returns `'kanbanColumns'`, `'table'`, or `'unknown'`, even
 * for a `view` outside its typed `ResolvedView` signature (`null`/`undefined`/wrong-typed) —
 * the optional-chained read resolves to `undefined` for any such input, and the `?? 'unknown'`
 * tail turns that into the same `'unknown'` classification an unrecognized-but-present `kind`
 * already produces.
 *
 * @param view - A resolved view (from `cfg.views` / `cfg.viewsById`).
 * @returns `view.kind`, verbatim; `'unknown'` when `view` itself is missing/wrong-typed.
 */
export function viewKind(
  view: ResolvedView
): 'kanbanColumns' | 'table' | 'unknown' {
  return view?.kind ?? 'unknown';
}
