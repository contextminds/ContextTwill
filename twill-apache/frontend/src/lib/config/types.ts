/**
 * Shared vocabulary for the domain & UI configuration engine (feature 004): the raw wire
 * shape `parse()` produces (data-model.md §1, mirroring
 * `../bm-docs/customization/customization.schema.json`), the resolved model `$lib/config`
 * exposes to consumers (data-model.md §2), the closed validation-finding rule set
 * (data-model.md §3 / contracts/validation-rules.md), the two typed failure classes
 * (research.md D-006), and the two pure-accessor descriptor shapes
 * (contracts/config-context.md). Only types, two `Error` subclasses, and one constant live
 * here — no parsing/validation/resolution logic (that is `parse.ts` / `validate.ts` /
 * `resolve.ts`).
 *
 * LEAF MODULE — zero `$lib`/`$app` imports (research.md D-001, AGENTS.md "Leaf-module
 * rule"): this file has no imports at all, so every sibling leaf module that imports only
 * from `./types` stays importable from the standalone `tests/live/vitest.config.ts` (no
 * SvelteKit runtime, no `$lib`/`$app` resolution).
 *
 * Names here are the cross-agent-frozen contract for this feature (recorded alongside
 * `specs/004-domain-ui-configuration/contracts/`) — exact, not invented; do not rename
 * without updating every consumer task.
 */

// ---------------------------------------------------------------------------------------
// Primitive / union aliases
// ---------------------------------------------------------------------------------------

/**
 * A user-visible configured string: either a plain string — interpreted as the
 * `interfaceLanguage.default` locale's entry — or an object keyed by interface locale code
 * (data-model.md §1 "LocalizedText"). Validation (`validate.ts` rules X3/X4, FR-016a)
 * guarantees every object form carries the default-locale key, so `resolveText()`
 * (`text.ts`) is always total over a validated document.
 */
export type LocalizedText = string | { readonly [locale: string]: string };

/**
 * The metamodel kind an item type belongs to (`model.itemTypes[].kind`, and the closed set
 * a property's `appliesToKinds[]` draws from). Enforced structurally by `parse.ts` (rules
 * S4/S5).
 */
export type Kind = 'transactional' | 'structuralKnowledge';

/**
 * The closed set of value datatypes a node property may declare
 * (`model.nodeProperties[].datatype`). Closed at RUNTIME (research.md D-007) — unlike
 * `views[].type` (relaxation R1), an undeclared datatype is always a `structure` finding,
 * never accepted.
 */
export type Datatype =
  'enum' | 'array' | 'timestamp' | 'number' | 'boolean' | 'string';

/**
 * The closed set of special-purpose property roles (`model.nodeProperties[].role`).
 * `lifecycle` and `summary` are unique per domain — at most one declared property each
 * (rule X5); `importance` and `dateTime` may repeat (bm-docs 9e1a3be collapsed the former
 * `timeOfOrigin`/`refersToTime` roles into the repeatable `dateTime` role).
 */
export type Role = 'lifecycle' | 'importance' | 'summary' | 'dateTime';

/**
 * Open vs. closed phase of a `lifecycle`-role property's value
 * (`model.nodeProperties[].values[].phase`), required on every value of that property
 * (rules S5/X5). Drives the "Show history" open/closed distinction.
 */
export type Phase = 'open' | 'closed';

/**
 * The reserved ids of the two backend-maintained "inherent" node timestamps (bm-docs
 * handover 2026-07-13 "inherent Node timestamps"): present on every node, never declared in
 * `model.nodeProperties` (declaring either as a nodeProperty id is itself a violation — rule
 * X8 `reserved-id`), never assigned via `itemTypes[].properties`, and carrying no configured
 * label/datatype of their own — consumers render them as dates with frontend-owned localized
 * labels. Admitted ONLY in the three positions rule X2's inherent-id exemption names
 * (`views[].orderBy.propertyId`, `views[].cardLayout.datePropertyId`,
 * `presentation.itemDetail[*].propertyOrder[*]`); an ordinary (validated) reference
 * everywhere else a property id is expected. Consumed by `validate.ts` (the X2 exemption
 * sites and the X8 check) and `resolve.ts` (`itemDetail` skip-unassigned filtering).
 */
export const INHERENT_PROPERTY_IDS = ['createdAt', 'lastModified'] as const;

/** The literal union of {@link INHERENT_PROPERTY_IDS} entries. */
export type InherentPropertyId = (typeof INHERENT_PROPERTY_IDS)[number];

// ---------------------------------------------------------------------------------------
// Raw document types — the typed shape `parse()` returns on success (data-model.md §1).
// Field names mirror the wire JSON exactly; the schema
// (`../bm-docs/customization/customization.schema.json`) governs, these interfaces
// summarize it for the hand-written pipeline. Fields the schema marks optional are
// optional here too. Conditionally-required fields (an enum property's `values`, a
// lifecycle value's `phase`, a `kanbanColumns` view's `columnGrouping`/`cardLayout`) stay
// optional at the TYPE level and are enforced by `parse.ts` instead
// (validation-rules.md S1-S9) — encoding "required if sibling field X" would need a
// discriminated union that fights the hand validator's own per-field error reporting.
// ---------------------------------------------------------------------------------------

/**
 * `available`/`default` language-set shape shared verbatim by both
 * `RawCustomization.interfaceLanguage` (2-letter locale codes, e.g. `"en"`) and
 * `.kbLanguage` (full English language names, e.g. `"English"`) — the two fields differ
 * only in the string VOCABULARY they carry, never in shape (validation-rules.md S3).
 */
export interface RawLanguageSet {
  available: string[];
  default: string;
}

export type KbKind = 'organizational' | 'personal';

/**
 * The full raw `customization.json` document as returned by a successful `parse()` call
 * (`ParseResult.document`, `parse.ts`). Required-unless-noted per data-model.md §1;
 * unknown extra top-level keys are structurally accepted and ignored (rule S1, forward
 * compatibility within a schema major) — they simply have no typed field here.
 */
export interface RawCustomization {
  /** Optional JSON Schema self-reference; never read at runtime. */
  $schema?: string;
  /** Config STRUCTURE version (semver `MAJOR.MINOR.PATCH`); major gates against `SUPPORTED_SCHEMA_MAJOR` (rule S2). */
  schemaVersion: string;
  /** Domain CONTENT revision; informational only, never gates (research.md D-006). */
  modelVersion: string;
  /** RESERVED for future use (spec Clarifications 2026-07-10): accepted, never validated, never exposed on the resolved model. */
  instanceId?: string;
  /** Backend-internal workspace name — NOT the displayed workspace name (separate workspace metadata). */
  workspaceName: string;
  /** Organization display name; also the AI assistant client name. */
  companyName: string;
  /** Whose knowledge base this is; optional, never validated. */
  kbKind?: string;
  interfaceLanguage: RawLanguageSet;
  /** Content-language settings; read-only from this feature's perspective (feature 008 owns writes to `.default`). */
  kbLanguage: RawLanguageSet;
  model: RawModel;
  /** MAY be empty — the schema sets no `minItems` (a config with zero views is valid, spec Edge Cases). */
  views: RawView[];
  presentation: RawPresentation;
  /** MAY be empty — the schema sets no `minItems`. */
  aiTasks: RawAiTask[];
  /** Optional non-destructive id-rename history; structurally accepted, never validated or consumed. */
  migrations?: RawMigrations;
  /** Optional product-capability feature switches; absent means every switch is on. */
  features?: RawFeatures;
}

/**
 * `RawCustomization.model` — the domain metamodel: item types, node properties, optional
 * free-text node notes, and the inert relationship-type declarations (research.md D-008).
 */
export interface RawModel {
  /** Identifies this model to external extraction services; never user-facing. */
  typeId?: string;
  /** Non-empty (rule S4). */
  itemTypes: RawItemType[];
  /** Non-empty (rule S5). */
  nodeProperties: RawNodeProperty[];
  nodeNotes?: RawNodeNote[];
  /** INERT in v1 — parsed and reference-checked (rule X2) but exposed on no consumer API (research.md D-008). */
  relationshipTypes?: RawRelationshipType[];
}

/**
 * One entry of `model.itemTypes[]` — a node/entity type of the domain (== backend `stag`,
 * `id` never localized).
 */
export interface RawItemType {
  /** Backend `stag` id. `"default"` is RESERVED for the `presentation.itemDetail` catch-all entry — declaring an item type with that id is a `reserved-id` finding (rule X8). */
  id: string;
  kind: Kind;
  displayName: RawDisplayName;
  /** Plain string (NOT localized) — extraction-prompt/documentation text, not user-facing UI chrome. */
  description: string;
  /** `#rrggbb` hex color (rule S4). */
  color: string;
  /** Icon token, resolved downstream against a generic token→SVG mapping (never a domain-specific registry — research.md D-010). */
  icon: string;
  /** Ordered `nodeProperty` ids assigned to this item type — the default item-detail order (overridable via `presentation.itemDetail`). */
  properties: string[];
}

/** `model.itemTypes[].displayName` — the item type's singular/plural user-facing names. */
export interface RawDisplayName {
  singular: LocalizedText;
  plural: LocalizedText;
}

/**
 * One entry of `model.nodeProperties[]` — a data property item types may carry (== backend
 * status group, `id` never localized).
 */
export interface RawNodeProperty {
  id: string;
  label: LocalizedText;
  /** Plain string (NOT localized) — extraction-prompt/documentation text. */
  description: string;
  datatype: Datatype;
  role?: Role;
  /** When present, this property may only be assigned (via `itemTypes[].properties`) to item types of one of these kinds (rule X6, FR-005a). */
  appliesToKinds?: Kind[];
  /** Required (rule S5) iff `datatype` is `'enum'` or `'array'`; absent/ignored otherwise. */
  values?: RawNodeValue[];
}

/** One entry of a `nodeProperty`'s `values[]` (== backend status value, `id` never localized). */
export interface RawNodeValue {
  id: string;
  label: LocalizedText;
  /** Plain string (NOT localized); optional documentation text. */
  description?: string;
  /** `#rrggbb` hex color; a declared enum/array value with no color resolves to a neutral chip (FR-016). */
  color?: string;
  /** Required (rules S5/X5) iff the owning property's `role` is `'lifecycle'`; meaningless otherwise. */
  phase?: Phase;
}

/**
 * One entry of the optional `model.nodeNotes[]` — a free-text note items may carry,
 * identified by URI (never localized).
 */
export interface RawNodeNote {
  uri: string;
  /** Required (rule S6) when `visible` is `true`; may be present or absent otherwise. */
  label?: LocalizedText;
  /** Plain string (NOT localized); documentation/extraction-prompt text. */
  description: string;
  /** `false` = system-only (e.g. extraction bookkeeping) — never presented to the user (FR-006). */
  visible: boolean;
}

/**
 * One entry of the optional, INERT `model.relationshipTypes[]` (research.md D-008):
 * structurally accepted and reference-checked (`sourceType`/`targetType` must resolve —
 * rule X2), never interpreted or exposed further.
 */
export interface RawRelationshipType {
  id: string;
  label?: LocalizedText;
  /** Plain string (NOT localized); optional documentation text. */
  description?: string;
  sourceType: string;
  targetType: string;
}

/**
 * One entry of `RawCustomization.views[]` — a saved presentation (kanban board or table)
 * of a subset of item types.
 */
export interface RawView {
  id: string;
  name: LocalizedText;
  description?: LocalizedText;
  /**
   * OPEN string set at runtime (relaxation R1, FR-010) — deliberately `string`, not the
   * authoring schema's closed `'kanbanColumns' | 'table'` enum, so `parse()` can accept an
   * unrecognized value (only the common view fields are required for it —
   * validation-rules.md S7). Resolves to `ResolvedView.kind: 'unknown'` for anything else.
   */
  type: string;
  /** Non-empty (rule S7). */
  itemTypes: string[];
  orderBy: RawOrderBy;
  filters?: RawFilter[];
  /** `type === 'kanbanColumns'` only (rule S7). */
  columnGrouping?: RawColumnGrouping;
  /** `type === 'kanbanColumns'` only (rule S7). */
  cardLayout?: RawCardLayout;
  /** `type === 'table'` only; non-empty when present (rule S7). Ordered property-id columns. */
  columns?: string[];
}

/** `views[].orderBy` — the view's default sort. */
export interface RawOrderBy {
  propertyId: string;
  direction: 'asc' | 'desc';
}

/** One entry of `views[].filters[]` — a user-facing filter control bound to a property. */
export interface RawFilter {
  propertyId: string;
  control: 'toggle' | 'multiSelect' | 'dateRange' | 'select';
  label?: LocalizedText;
  /** Unconstrained by the schema (`"default": true`) — shape depends on `control` (e.g. `boolean` for `toggle`, `string[]` for `multiSelect`). */
  default?: unknown;
}

/**
 * `views[].columnGrouping` (kanban-only) — one or more grouping options; `default` names
 * the option applied on open; `userControl: true` lets the user switch between options at
 * runtime and requires >= 2 declared options (rule X7, FR-007).
 */
export interface RawColumnGrouping {
  userControl?: boolean;
  /** Must equal one of `options[].id` (rule X7). */
  default: string;
  /** Non-empty (rule S7). */
  options: RawGroupingOption[];
}

/** One entry of `columnGrouping.options[]` — a single grouping strategy for a kanban view. */
export interface RawGroupingOption {
  id: string;
  /** Optional control label, relevant when the grouping is user-switchable. */
  label?: LocalizedText;
  mode: 'byItemType' | 'byRelatedItemType' | 'byNodeProperty';
  /** Required (rule S7) iff `mode === 'byRelatedItemType'`; must resolve to a declared item type (rule X2). */
  relatedItemTypeId?: string;
  /** Required (rule S7) iff `mode === 'byNodeProperty'`; must resolve to a declared property (rule X2). */
  propertyId?: string;
  /**
   * Optional non-negative INTEGER (rule S7, 2026-07-13 schema addition; bm-docs handover
   * "columnGrouping.options[].minGroupSize") — the minimum item count (post-filter) for this
   * group to render as its own kanban column; below it, its items merge into a single
   * fallback column. Absent means `0` (merge disabled, every group shown — existing configs
   * behave exactly as before). No cross-references; pure data for feature 005's renderer.
   */
  minGroupSize?: number;
}

/** `views[].cardLayout` (kanban-only) — which properties populate a kanban card's chip and date. */
export interface RawCardLayout {
  chipPropertyId: string;
  datePropertyId: string;
}

/**
 * `RawCustomization.presentation` — cross-item-type display overrides plus the required
 * neutral-fallback descriptor (FR-014/015/016).
 */
export interface RawPresentation {
  /**
   * Keyed by item-type id, PLUS the reserved key `"default"` — the catch-all entry applied
   * when no keyed entry exists for an item type (2026-07-13 schema addition; bm-docs handover
   * "presentation.itemDetail (new: inherent ids in propertyOrder + reserved default entry)").
   * `"default"` is never itself an item-type reference (rule X2 exemption) and `"default"` is
   * a forbidden item-type id (rule X8). Resolution order per item type (FR-008,
   * data-model.md §2): keyed entry -> `"default"` entry -> the item type's own `properties`
   * order; a keyed entry FULLY REPLACES `"default"`, never merged.
   */
  itemDetail?: Record<string, RawItemDetail>;
  fallback: RawFallback;
}

/**
 * One `presentation.itemDetail[itemTypeId]` entry (or the reserved `presentation.itemDetail.default`
 * catch-all — same shape) — the item-detail layout override.
 */
export interface RawItemDetail {
  /**
   * Full ordered list of properties to show. Each entry is a declared nodeProperty id or an
   * inherent id ({@link INHERENT_PROPERTY_IDS} — rule X2 exemption, 2026-07-13). At resolve
   * time, ids not assigned to the rendered item type are skipped (never an error) — this is
   * what lets a shared `"default"` entry list the union of commonly shown properties across
   * heterogeneous item types (data-model.md §2 "skip-unassigned").
   */
  propertyOrder: string[];
  /**
   * Need not be the lifecycle property; optional (resolves to `null` on the resolved model
   * when absent). Never an inherent id — declared-only. On the `"default"` entry, applies
   * only to item types where the named property is assigned; otherwise ignored (resolves to
   * `null`, consumers fall back to the lifecycle property).
   */
  primaryStatusPropertyId?: string;
  /**
   * Item types pre-selected in the item detail's related-items type filter. Entries name
   * NEIGHBOUR item types — unlike {@link propertyOrder}, they are NOT required to be
   * assigned to the item type holding this entry, so resolve-time skip-unassigned filtering
   * MUST NOT be applied to them (spec FR-021). Resolution matches `propertyOrder`: keyed
   * entry -> `"default"` entry -> unset; a keyed entry fully replaces `"default"`.
   */
  defaultRelatedItemTypes?: string[];
}

/**
 * `presentation.fallback` — the source of the generic descriptor `itemTypePresentation()`
 * returns for an undeclared item type (FR-014).
 */
export interface RawFallback {
  color: string;
  icon: string;
  /**
   * Optional datatype→renderer-hint map. NOT carried onto `ResolvedConfig.fallback` (which
   * has only `color`/`icon`) and not currently read by `presentation.ts`'s `valueDisplay()`,
   * whose datatype → `ValueDisplay.kind` mapping is hardcoded per data-model.md §2 — flagged
   * here for whoever implements/reviews the presentation accessors (T032).
   */
  datatypeRenderers?: Record<string, string>;
}

/** One entry of `RawCustomization.aiTasks[]` — an assistant prompt template (FR-009). */
export interface RawAiTask {
  id: string;
  label: LocalizedText;
  prompt: LocalizedText;
  /**
   * Optional agent-facing "when to use this" text — what an agent reads in the workspace's
   * skill catalog when choosing a skill; never presented to a member.
   *
   * A PLAIN string, deliberately NOT {@link LocalizedText}: agent-facing text is English by
   * default across the project and carries no per-language variants, unlike `label` and
   * `prompt`. Because it is not a display text, it is outside the default-language check
   * (FR-016a) — `parse.ts` shape-checks it, `validate.ts` ignores it. Absent means the
   * catalog derives a description from the label and the opening of `prompt`.
   */
  agentDescription?: string;
  /**
   * Optional audience — the surfaces this task is offered on, over `'agent'` (in the skill
   * catalog, activatable by name) and `'user'` (a one-click suggestion on a new or empty
   * chat). Absent means BOTH; `[]` parks the task, offered nowhere.
   *
   * Task routing, NOT access control (same as {@link RawAiTask.toolsToUse}): the whole
   * customization document — prompts included — is served to the frontend regardless, and
   * the agent-side filter is applied by the PHP middleware when it builds the catalog.
   */
  availableTo?: string[];
  /** Request DEFAULT only — never an access-control list; the backend independently authorizes each tool. */
  toolsToUse?: string[];
}

/**
 * `RawCustomization.migrations` — optional non-destructive id-rename history;
 * structurally accepted, never validated or consumed.
 */
export interface RawMigrations {
  aliases?: RawMigrationAlias[];
}

/** One `migrations.aliases[]` entry — a current id's previously-used backend tokens. */
export interface RawMigrationAlias {
  /** What KIND OF THING is being renamed — unrelated to the domain {@link Kind} (item-type kind) alias. */
  kind: 'itemType' | 'nodeProperty' | 'statusValue';
  id: string;
  previousIds: string[];
}

/**
 * `RawCustomization.features` — optional product-capability feature switches, keyed by
 * capability (spec domain-ui-configuration FR-025). ABSENT SECTION AND ABSENT KEY BOTH MEAN
 * ON: a document written before this section existed resolves exactly as if every switch were
 * `true` (FR-026), so adding the section is never a behavior change on its own.
 *
 * Structurally validated in full when present (`parse.ts`: a non-boolean declared switch is a
 * `structure` finding, FR-028), while a switch this reader does not recognize is IGNORED, not
 * rejected — the same forward-compatibility posture rule S1 takes for unknown top-level keys,
 * and the reason this interface carries no index signature: unrecognized keys simply have no
 * typed field.
 *
 * These switches are PRODUCT POLICY, not access control (FR-027): the backend authorizes the
 * underlying data independently, and turning a switch off only withholds what the product
 * OFFERS.
 */
export interface RawFeatures {
  /**
   * Whether the document library offers the "Browse extracted data" action and the document
   * graph view renders a graph. Absent or `true` offers it; `false` withholds the action and
   * makes the graph page show its explicit turned-off state.
   */
  documentGraphView?: boolean;
}

// ---------------------------------------------------------------------------------------
// Resolved model types — the immutable, deep-frozen snapshot `resolve()` returns
// (data-model.md §2). Every object/array/Map value is frozen at runtime (research.md
// D-004); the `readonly` modifiers here make that invariant visible to the type checker
// too. Raw-layer optionality collapses to either "always present" (arrays default to `[]`,
// maps to empty) or "present but nullable" (`| null`, never `undefined`) here — consumers
// never need an `in`/`?.` guard to tell "not configured" from "not yet read".
// ---------------------------------------------------------------------------------------

/**
 * The full resolved configuration for one workspace (`config.state.resolved` when
 * `status === 'active'`, contracts/config-context.md). One immutable snapshot per
 * activation (SC-002) — never mutated, always replaced wholesale on the next one.
 */
export interface ResolvedConfig {
  schemaVersion: string;
  modelVersion: string;
  /** `instanceId` is deliberately NOT exposed (reserved for future use). */
  companyName: string;
  /** organizational unless the document says personal. */
  kbKind: KbKind;
  defaultInterfaceLocale: string;
  availableInterfaceLocales: readonly string[];
  /** Read-only here; feature 008 owns writes to `.default`. */
  kbLanguage: {
    readonly available: readonly string[];
    readonly default: string;
  };
  /** Document order. */
  itemTypes: readonly ResolvedItemType[];
  itemTypesById: ReadonlyMap<string, ResolvedItemType>;
  /** Document order. */
  properties: readonly ResolvedProperty[];
  propertiesById: ReadonlyMap<string, ResolvedProperty>;
  /**
   * Role indexes (FR-005; 2026-07-10 clarification): `lifecycle`/`summary` are unique per
   * domain (at most one declared property — rule X5), so absence is a genuine "this domain
   * has none", not an error; `importance`/`dateTime` may repeat and are always arrays
   * (possibly empty). No per-purpose date identification beyond property id — consumers
   * read `cardLayout.datePropertyId`/`columns`/`orderBy` to know WHICH date a view means.
   */
  roles: {
    readonly lifecycle?: ResolvedProperty;
    readonly summary?: ResolvedProperty;
    readonly importance: readonly ResolvedProperty[];
    readonly dateTime: readonly ResolvedProperty[];
  };
  /** Both visible and system-only notes resolved; consumers must check `.visible` themselves (FR-006). */
  nodeNotes: readonly ResolvedNodeNote[];
  /** Document order; an unrecognized `views[].type` is kept with `kind: 'unknown'` (FR-010), never dropped. */
  views: readonly ResolvedView[];
  viewsById: ReadonlyMap<string, ResolvedView>;
  /** Document order (FR-009). */
  assistantTasks: readonly ResolvedAssistantTask[];
  /** `presentation.fallback`'s color/icon (its optional `datatypeRenderers` is not carried through — see {@link RawFallback}). */
  fallback: { readonly color: string; readonly icon: string };
  /**
   * Resolved product-capability feature switches (data-model §2 collapse rule: raw-layer
   * optionality becomes "always present" here). `documentGraphView` is `true` whenever the
   * section or the key was absent — consumers read a plain boolean and never need an
   * `in`/`?.` guard to tell "not configured" from "not yet read".
   */
  features: { readonly documentGraphView: boolean };
}

/** One resolved item type — presentation-ready shape of `model.itemTypes[]` (data-model.md §2). */
export interface ResolvedItemType {
  readonly id: string;
  readonly kind: Kind;
  /** Kept raw (a plain string or a `{ locale: string }` object) — resolve via `resolveText()` (`text.ts`). */
  readonly displayNameSingular: LocalizedText;
  readonly displayNamePlural: LocalizedText;
  /** Plain string (never localized) — see {@link RawItemType.description}. */
  readonly description: string;
  readonly color: string;
  readonly icon: string;
  /** Effective property ids, `appliesToKinds`-filtered (FR-005a), config order — NOT necessarily identical to the raw `itemTypes[].properties` list. */
  readonly propertyIds: readonly string[];
  /**
   * Resolved item-detail layout (FR-008, 2026-07-13 schema additions). Entry resolution:
   * the keyed `presentation.itemDetail[id]` entry, else the reserved `.default` entry, else
   * this item type's own `properties` order (a keyed entry fully replaces `.default`, never
   * merged). When a keyed or `.default` entry applies, its `propertyOrder` is filtered at
   * resolve time to ids assigned to THIS item type (its {@link propertyIds}) plus inherent
   * ids ({@link INHERENT_PROPERTY_IDS}, always kept — "skip-unassigned", data-model.md §2);
   * the raw `properties`-order fallback (no keyed/`.default` entry at all) is NOT filtered
   * (its ids are by construction assigned). `primaryStatusPropertyId` is kept only when set
   * AND assigned to this item type's {@link propertyIds}, else `null` (never inherent —
   * declared-only; consumers fall back to the `roles.lifecycle` property on `null`).
   * `defaultRelatedItemTypeIds` resolves from the same entry but is filtered DIFFERENTLY —
   * see its own doc comment below for the asymmetry with `propertyOrder` (spec FR-021).
   */
  readonly detail: {
    readonly propertyOrder: readonly string[];
    readonly primaryStatusPropertyId: string | null;
    /**
     * Resolved default related-item-type selection, filtered to declared item types.
     * `null` means UNSET — consumers read that as "every item type", never as "no item
     * type" (spec FR-022). An entry that declares an empty array, or whose members all fail
     * to resolve, also lands here as `null` (FR-023/FR-024): a config typo must never
     * silently blank the related-items section. Filtered DIFFERENTLY from `propertyOrder`
     * above: entries name NEIGHBOUR item types, not this item type's own assigned
     * properties, so they are checked only against declared item types — never
     * skip-unassigned-filtered, never inherent-exempt (spec FR-021).
     */
    readonly defaultRelatedItemTypeIds: readonly string[] | null;
  };
}

/** One resolved node property — presentation-ready shape of `model.nodeProperties[]` (data-model.md §2). */
export interface ResolvedProperty {
  readonly id: string;
  readonly label: LocalizedText;
  /** Plain string (never localized) — see {@link RawNodeProperty.description}. */
  readonly description: string;
  readonly datatype: Datatype;
  /** `null` when the raw property declares no `role` (never `undefined`). */
  readonly role: Role | null;
  /** `null` when the raw property declares no `appliesToKinds`, i.e. unrestricted (never `undefined`). */
  readonly appliesToKinds: readonly Kind[] | null;
  /** Declared order. */
  readonly values: readonly ResolvedValue[];
  readonly valuesById: ReadonlyMap<string, ResolvedValue>;
}

/** One resolved enum/array property value — presentation-ready shape of a `nodeProperty.values[]` entry. */
export interface ResolvedValue {
  readonly id: string;
  readonly label: LocalizedText;
  /** `null` when undeclared — resolves to a neutral chip, never a fabricated color (FR-016). */
  readonly color: string | null;
  /** `null` on a non-lifecycle property's value (phase is only meaningful for `role: 'lifecycle'`). */
  readonly phase: Phase | null;
}

/** `ResolvedView.orderBy` — carried through from {@link RawOrderBy} unchanged (research.md D-004). */
export interface ResolvedOrderBy {
  readonly propertyId: string;
  readonly direction: 'asc' | 'desc';
}

/** One `ResolvedView.filters[]` entry — carried through from {@link RawFilter} unchanged (research.md D-004). */
export interface ResolvedFilter {
  readonly propertyId: string;
  readonly control: 'toggle' | 'multiSelect' | 'dateRange' | 'select';
  readonly label?: LocalizedText;
  readonly default?: unknown;
}

/** One `columnGrouping.options[]` entry — carried through from {@link RawGroupingOption} unchanged (research.md D-004), except `minGroupSize` which is defaulted (never optional here). */
export interface ResolvedGroupingOption {
  readonly id: string;
  readonly label?: LocalizedText;
  readonly mode: 'byItemType' | 'byRelatedItemType' | 'byNodeProperty';
  readonly relatedItemTypeId?: string;
  readonly propertyId?: string;
  /** `0` when the raw option omits `minGroupSize` (merge disabled) — data for feature 005's below-threshold merge (2026-07-13 schema addition, handover §4). */
  readonly minGroupSize: number;
}

/** `ResolvedView.columnGrouping` (kanban views only) — carried through from {@link RawColumnGrouping} unchanged (research.md D-004). */
export interface ResolvedColumnGrouping {
  readonly userControl?: boolean;
  readonly default: string;
  readonly options: readonly ResolvedGroupingOption[];
}

/** `ResolvedView.cardLayout` (kanban views only) — carried through from {@link RawCardLayout} unchanged (research.md D-004). */
export interface ResolvedCardLayout {
  readonly chipPropertyId: string;
  readonly datePropertyId: string;
}

/**
 * One resolved view — presentation-ready shape of `views[]` (data-model.md §2). `kind` is
 * the runtime-classified type (`viewKind()`, FR-010); `rawType` preserves the original,
 * possibly-unrecognized `views[].type` string for diagnostics/passthrough.
 */
export interface ResolvedView {
  readonly id: string;
  readonly name: LocalizedText;
  readonly description?: LocalizedText;
  /** `'unknown'` for any `rawType` other than the two recognized values (FR-010) — render as a generic fallback, never an error. */
  readonly kind: 'kanbanColumns' | 'table' | 'unknown';
  readonly rawType: string;
  readonly itemTypes: readonly string[];
  readonly orderBy: ResolvedOrderBy;
  /** Always an array (possibly empty), even when the raw document omits `filters`. */
  readonly filters: readonly ResolvedFilter[];
  /** Kanban views only. */
  readonly columnGrouping?: ResolvedColumnGrouping;
  /** Kanban views only. */
  readonly cardLayout?: ResolvedCardLayout;
  /** Table views only. */
  readonly columns?: readonly string[];
}

/** One resolved node note — presentation-ready shape of a `model.nodeNotes[]` entry (FR-006). */
export interface ResolvedNodeNote {
  readonly uri: string;
  readonly label: LocalizedText;
  /** Plain string (never localized); see {@link RawNodeNote.description} (required raw-side — kept optional here defensively). */
  readonly description?: string;
  /** `false` = system-only; consumers must check this before presenting a note (FR-006). */
  readonly visible: boolean;
}

/**
 * One resolved assistant task — presentation-ready shape of an `aiTasks[]` entry (FR-009).
 *
 * Carries only what the UI consumes. {@link RawAiTask.agentDescription} is deliberately NOT
 * resolved: no surface presents it, and the agent reads it from the raw customization via the
 * PHP middleware, never from this snapshot. {@link RawAiTask.availableTo} is likewise absent —
 * `resolve()` applies it as a filter, so `ResolvedConfig.assistantTasks` IS the user-visible
 * list and no consumer has to remember to check.
 */
export interface ResolvedAssistantTask {
  readonly id: string;
  readonly label: LocalizedText;
  readonly prompt: LocalizedText;
  /** Request DEFAULT only — never an access-control list (see {@link RawAiTask.toolsToUse}). */
  readonly toolsToUse?: readonly string[];
}

// ---------------------------------------------------------------------------------------
// Finding types — the validator's uniform error-reporting shape (data-model.md §3;
// contracts/validation-rules.md is the normative rule list).
// ---------------------------------------------------------------------------------------

/**
 * The closed set of validation-finding categories `parse.ts` (Layer 1: `structure`,
 * `unsupported-version`) and `validate.ts` (Layer 2: the rest, including `reserved-id` —
 * rule X8, 2026-07-13 schema addition) may report (contracts/validation-rules.md).
 * Exhaustive — every rule in that document maps to exactly one of these.
 */
export type ConfigRule =
  | 'structure'
  | 'unsupported-version'
  | 'duplicate-id'
  | 'unresolved-reference'
  | 'missing-default-language'
  | 'language-defaults'
  | 'role-cardinality'
  | 'kind-restriction'
  | 'grouping'
  | 'reserved-id';

/**
 * One validation violation, named precisely enough for an operator to locate and fix it
 * (FR-013). `parse()`/`validate()` collect ALL findings in a single pass — never
 * first-failure-only (validation-rules.md "Failure semantics").
 */
export interface ConfigFinding {
  readonly rule: ConfigRule;
  /** JSON-ish path OR a bare id naming the offender, e.g. `"model.itemTypes[3].id"` — the exact convention is the reporting rule's choice. */
  readonly path: string;
  /** Free-text explanation; technical and non-localized by design (research.md D-009 — findings are operator-facing, not end-user chrome). */
  readonly message: string;
}

// ---------------------------------------------------------------------------------------
// Accessor descriptor types — return shapes of the pure, total presentation accessors
// (`presentation.ts`; data-model.md §2 "Fallback accessors").
// ---------------------------------------------------------------------------------------

/**
 * `itemTypePresentation()`'s return shape (FR-014): a configured item type's display
 * identity, or a generic descriptor (`generic: true`) built from `presentation.fallback`
 * for an item type id the active configuration does not declare.
 */
export interface ItemTypePresentation {
  /** The raw `itemTypeId` echoed back verbatim in BOTH branches — NOT a localized display
   *  name. Resolve a display string via `resolveText()` (`./text`) against the item type's
   *  own `displayNameSingular`/`displayNamePlural` on `ResolvedConfig`. */
  name: string;
  /** Configured icon token, or `presentation.fallback.icon` when `generic: true`. */
  icon: string;
  /** Configured `#rrggbb` color, or `presentation.fallback.color` when `generic: true`. */
  color: string;
  /** `true` when this descriptor is the generic fallback, not a configured item type. */
  generic: boolean;
}

/**
 * `valueDisplay()`'s return shape (FR-016): how to render one property's raw runtime
 * value, driven by its declared `datatype` — or the neutral text fallback for
 * uncovered/unrenderable data.
 */
export interface ValueDisplay {
  kind: 'date' | 'yesNo' | 'chip' | 'number' | 'text' | 'list';
  /** `chip`-kind color; `null` = neutral chip (a declared enum/array value with no configured color). Meaningless for non-chip kinds. */
  color?: string | null;
  /** `true` when this descriptor is the neutral uncovered-data fallback, not a configured value. */
  neutral?: boolean;
}

// ---------------------------------------------------------------------------------------
// Typed failure classes (research.md D-006) — the two spec-mandated distinct failure
// modes (FR-013 invalid vs. FR-002a unavailable). Neither is thrown by the `config` store
// itself (contracts/config-context.md: the activation hook always resolves into a
// `ConfigState`, never throws) — these exist for callers that use the leaf pipeline
// (`parse`/`validate`/`resolve`) directly and want throwing semantics, e.g. the live
// contract tier.
// ---------------------------------------------------------------------------------------

/**
 * Thrown by direct leaf-pipeline callers to signal a structurally invalid or
 * cross-reference-broken configuration (FR-013). Carries every collected
 * {@link ConfigFinding} — never only the first.
 */
export class ConfigInvalidError extends Error {
  readonly findings: readonly ConfigFinding[];

  constructor(findings: readonly ConfigFinding[], message?: string) {
    super(message ?? describeFindings(findings));
    this.name = 'ConfigInvalidError';
    this.findings = findings;
  }
}

/** Bounded, single-line summary of `findings` used for `ConfigInvalidError`'s default message. */
function describeFindings(findings: readonly ConfigFinding[]): string {
  if (findings.length === 0) {
    return 'Configuration invalid (no findings recorded)';
  }

  const [first] = findings;
  const more = findings.length > 1 ? ` (+${findings.length - 1} more)` : '';

  return `Configuration invalid: [${first.rule}] ${first.path}: ${first.message}${more}`;
}

/**
 * Thrown by direct leaf-pipeline callers to signal a configuration that could not be
 * retrieved at all — no live response and no usable cached copy (FR-002a). Distinct from
 * {@link ConfigInvalidError}: retrieval failure is NEVER itself a validation finding
 * (validation-rules.md "Failure semantics").
 */
export class ConfigUnavailableError extends Error {
  constructor(message?: string) {
    super(
      message ??
        'Configuration unavailable: no live response and no usable cached copy'
    );
    this.name = 'ConfigUnavailableError';
  }
}

/**
 * The `schemaVersion` MAJOR component this reader supports (research.md D-006, FR-012).
 * `parse.ts` reports an `unsupported-version` finding for any document whose
 * `schemaVersion` does not parse as `MAJOR.MINOR.PATCH` with this major, or that isn't a
 * parsable semver string at all (rule S2).
 */
export const SUPPORTED_SCHEMA_MAJOR = 1;
