/**
 * `RawCustomization` → immutable `ResolvedConfig` resolution for the domain & UI
 * configuration engine (feature 004). Turns the validated wire document (data-model.md §1)
 * into the presentation-ready snapshot `$lib/config` exposes to every downstream consumer
 * (data-model.md §2): document-order arrays are preserved verbatim, id-keyed `Map`s are
 * added alongside them (referencing the SAME resolved objects, never copies), role indexes
 * are derived from `model.nodeProperties[].role`, each item type's effective `propertyIds`
 * is filtered by `appliesToKinds` (FR-005a), and each item type's detail layout resolves any
 * `presentation.itemDetail` keyed/`default` entry with skip-unassigned filtering (FR-008,
 * 2026-07-13 schema additions — see {@link resolveItemDetail}) — except that entry's
 * `defaultRelatedItemTypeIds`, filtered only to declared item types and deliberately NEVER
 * assignment-filtered (FR-021, see {@link resolveItemDetail}'s own doc comment) — and each
 * grouping option's `minGroupSize` defaults to `0` when omitted (also 2026-07-13, handover
 * §4). `instanceId` is deliberately never read here (never exposed on the resolved model);
 * `model.relationshipTypes` is likewise never read (inert, research.md D-008) — both are
 * simply absent from the returned shape by construction, not filtered out after the fact.
 *
 * `resolve()` assumes its input already passed `parse()` (structural) and `validate()`
 * (cross-reference) — it does not re-check either layer. The one deliberate exception is
 * `appliesToKinds` filtering (FR-005a): the resolver applies that filter itself, so a
 * document handed to `resolve()` directly (bypassing `validate()`) still never presents a
 * kind-restricted property outside its allowed kinds.
 *
 * Every value reachable from the returned `ResolvedConfig` is freshly constructed here
 * (never an alias into `document`, beyond immutable string/number/boolean primitives) and
 * the whole snapshot is deep-frozen (`deepFreeze`, bottom of this file) before being
 * returned — `resolve()` never mutates or observably affects its input, and the returned
 * snapshot can never be mutated by a consumer afterwards (research.md D-004 "immutable
 * snapshot"; SC-002 relies on this).
 *
 * LEAF MODULE — zero `$lib`/`$app` imports (research.md D-001, AGENTS.md "Leaf-module
 * rule"): imports only from `./types`, so `tests/live/config.live.test.ts` can call this
 * directly against a real staging response with no SvelteKit runtime.
 */

import type {
  LocalizedText,
  RawAiTask,
  RawCardLayout,
  RawColumnGrouping,
  RawCustomization,
  RawFilter,
  RawGroupingOption,
  RawItemDetail,
  RawItemType,
  RawNodeNote,
  RawNodeProperty,
  RawNodeValue,
  RawOrderBy,
  RawView,
  ResolvedAssistantTask,
  ResolvedCardLayout,
  ResolvedColumnGrouping,
  ResolvedConfig,
  ResolvedFilter,
  ResolvedGroupingOption,
  ResolvedItemType,
  ResolvedNodeNote,
  ResolvedOrderBy,
  ResolvedProperty,
  ResolvedValue,
  ResolvedView
} from './types';
import { INHERENT_PROPERTY_IDS } from './types';

/**
 * Resolves a validated `RawCustomization` document into the immutable `ResolvedConfig`
 * snapshot (data-model.md §2). Pure and total over any parse+validate-clean document: no
 * network/IO, no exceptions, no observable effect on `document`, no mutation of the result
 * possible afterwards (deep-frozen — see `deepFreeze` below).
 */
export function resolve(document: RawCustomization): ResolvedConfig {
  const properties = document.model.nodeProperties.map(resolveProperty);
  const propertiesById = byId(properties);

  // The full document's declared item-type id set — threaded through to resolveItemDetail's
  // `defaultRelatedItemTypeIds` resolution (FR-021), which checks against EVERY declared item
  // type, never against one item type's own `propertyIds` (unlike `propertyOrder`'s
  // skip-unassigned filtering, measured per item type).
  const declaredItemTypeIds = new Set(
    document.model.itemTypes.map((itemType) => itemType.id)
  );
  const itemTypes = document.model.itemTypes.map((itemType) =>
    resolveItemType(
      itemType,
      propertiesById,
      document.presentation.itemDetail,
      declaredItemTypeIds
    )
  );

  const views = document.views.map(resolveView);
  const assistantTasks = document.aiTasks
    .filter(isAvailableToUsers)
    .map(resolveAssistantTask);
  const nodeNotes = (document.model.nodeNotes ?? []).map(resolveNodeNote);

  const resolved: ResolvedConfig = {
    schemaVersion: document.schemaVersion,
    modelVersion: document.modelVersion,
    companyName: document.companyName,
    kbKind: document.kbKind === 'personal' ? 'personal' : 'organizational',
    defaultInterfaceLocale: document.interfaceLanguage.default,
    availableInterfaceLocales: [...document.interfaceLanguage.available],
    kbLanguage: {
      available: [...document.kbLanguage.available],
      default: document.kbLanguage.default
    },
    itemTypes,
    itemTypesById: byId(itemTypes),
    properties,
    propertiesById,
    roles: {
      lifecycle: properties.find((property) => property.role === 'lifecycle'),
      summary: properties.find((property) => property.role === 'summary'),
      importance: properties.filter(
        (property) => property.role === 'importance'
      ),
      dateTime: properties.filter((property) => property.role === 'dateTime')
    },
    nodeNotes,
    views,
    viewsById: byId(views),
    assistantTasks,
    fallback: {
      color: document.presentation.fallback.color,
      icon: document.presentation.fallback.icon
    },
    // Absent section and absent key both mean ON (spec domain-ui-configuration FR-026): the
    // pre-change behavior for every document written before the section existed.
    features: {
      documentGraphView: document.features?.documentGraphView ?? true
    }
  };

  return deepFreeze(resolved);
}

/** One `model.nodeProperties[]` entry → `ResolvedProperty` (data-model.md §2). */
function resolveProperty(property: RawNodeProperty): ResolvedProperty {
  const values = (property.values ?? []).map(resolveValue);

  return {
    id: property.id,
    label: copyLocalizedText(property.label),
    description: property.description,
    datatype: property.datatype,
    role: property.role ?? null,
    appliesToKinds: property.appliesToKinds
      ? [...property.appliesToKinds]
      : null,
    values,
    valuesById: byId(values)
  };
}

/** One property's `values[]` entry → `ResolvedValue`. */
function resolveValue(value: RawNodeValue): ResolvedValue {
  return {
    id: value.id,
    label: copyLocalizedText(value.label),
    color: value.color ?? null,
    phase: value.phase ?? null
  };
}

/**
 * One `model.itemTypes[]` entry → `ResolvedItemType`: effective `propertyIds`
 * (`appliesToKinds`-filtered, FR-005a) plus the resolved `detail` layout (FR-008,
 * 2026-07-13 schema additions). `propertiesById` is the FULL document's property map (every
 * property, not scoped to this one item type) — needed to look up each candidate property's
 * own `appliesToKinds`. `propertyIds` is computed once and threaded into
 * {@link resolveItemDetail} — it is both the exposed effective property set AND the
 * "assigned" set that entry's skip-unassigned filtering is measured against. `declaredItemTypeIds`
 * (the full document's item-type id set, computed once by `resolve()`) is threaded through
 * unchanged to {@link resolveItemDetail}'s `defaultRelatedItemTypeIds` resolution (FR-021) —
 * deliberately NOT `propertyIds`, since that resolution checks against every declared item
 * type, never against this one item type's own assigned properties.
 */
function resolveItemType(
  itemType: RawItemType,
  propertiesById: ReadonlyMap<string, ResolvedProperty>,
  itemDetailOverrides: Record<string, RawItemDetail> | undefined,
  declaredItemTypeIds: ReadonlySet<string>
): ResolvedItemType {
  const propertyIds = resolveEffectivePropertyIds(itemType, propertiesById);

  return {
    id: itemType.id,
    kind: itemType.kind,
    displayNameSingular: copyLocalizedText(itemType.displayName.singular),
    displayNamePlural: copyLocalizedText(itemType.displayName.plural),
    description: itemType.description,
    color: itemType.color,
    icon: itemType.icon,
    propertyIds,
    detail: resolveItemDetail(
      itemType,
      propertyIds,
      itemDetailOverrides,
      declaredItemTypeIds
    )
  };
}

/**
 * Filters `itemType.properties` down to the effective set for this item type (FR-005a): a
 * property declaring `appliesToKinds` is dropped unless `itemType.kind` is one of them.
 * Applied here directly (not only via `validate()`'s `kind-restriction` finding) so the
 * resolver enforces this rule even for a document that bypassed validation. A property id
 * with no matching declaration (a dangling reference `validate()` alone would catch, not
 * this function's job) is passed through unfiltered.
 */
function resolveEffectivePropertyIds(
  itemType: RawItemType,
  propertiesById: ReadonlyMap<string, ResolvedProperty>
): string[] {
  return itemType.properties.filter((propertyId) => {
    const property = propertiesById.get(propertyId);
    return (
      !property?.appliesToKinds ||
      property.appliesToKinds.includes(itemType.kind)
    );
  });
}

/**
 * Resolves one item type's `detail` layout (FR-008, 2026-07-13 schema additions;
 * data-model.md §2, bm-docs handover 2026-07-13 §3). Entry resolution, in order: the keyed
 * `itemDetailOverrides[itemType.id]` entry; else the reserved `itemDetailOverrides.default`
 * catch-all entry; else (neither configured) the item type's own raw `properties` order with
 * no primary status property — the pre-2026-07-13 behavior, preserved unfiltered (its ids
 * are by construction already assigned).
 *
 * When a keyed or `default` entry applies, its `propertyOrder` is filtered to
 * "skip-unassigned": kept only when the id is an inherent id ({@link INHERENT_PROPERTY_IDS},
 * always kept) or a member of `effectivePropertyIds` (THIS item type's own
 * `appliesToKinds`-filtered set — the same one exposed as `ResolvedItemType.propertyIds`).
 * This is what lets a single shared `default` entry list the union of commonly shown
 * properties across heterogeneous item types. `primaryStatusPropertyId` is carried through
 * only when set AND a member of `effectivePropertyIds` (never inherent — declared-only);
 * otherwise `null`, so consumers fall back to the `roles.lifecycle` property.
 *
 * `defaultRelatedItemTypeIds` resolves from the SAME applicable entry's
 * `defaultRelatedItemTypes` (spec FR-021/FR-022) but is filtered DIFFERENTLY from
 * `propertyOrder` above: its members name NEIGHBOUR item types (the types to show beside
 * this one), not this item type's own assigned properties, so the skip-unassigned filter
 * MUST NOT apply to them — the only integrity check is "must be a declared item type"
 * (against `declaredItemTypeIds`, the full document's item-type id set, never
 * `effectivePropertyIds`), and they are never inherent-exempt either. An entry with no
 * `defaultRelatedItemTypes` key, an empty array, or only members that fail to resolve, all
 * collapse to `null` ("unset" — FR-023/FR-024), never to `[]`: every consumer reads `null`
 * as "every item type", so a config typo must never silently narrow the filter to nothing.
 */
function resolveItemDetail(
  itemType: RawItemType,
  effectivePropertyIds: readonly string[],
  itemDetailOverrides: Record<string, RawItemDetail> | undefined,
  declaredItemTypeIds: ReadonlySet<string>
): ResolvedItemType['detail'] {
  const entry =
    itemDetailOverrides?.[itemType.id] ?? itemDetailOverrides?.['default'];

  if (!entry) {
    return {
      propertyOrder: [...itemType.properties],
      primaryStatusPropertyId: null,
      defaultRelatedItemTypeIds: null
    };
  }

  const assignedIds = new Set(effectivePropertyIds);
  const isKept = (propertyId: string) =>
    (INHERENT_PROPERTY_IDS as readonly string[]).includes(propertyId) ||
    assignedIds.has(propertyId);

  // FR-021: NOT filtered by `assignedIds` — these name neighbour item types, not this item
  // type's own properties. Only "must be a declared item type" applies.
  const declaredRelated = (entry.defaultRelatedItemTypes ?? []).filter((id) =>
    declaredItemTypeIds.has(id)
  );

  return {
    propertyOrder: entry.propertyOrder.filter(isKept),
    primaryStatusPropertyId:
      entry.primaryStatusPropertyId !== undefined &&
      assignedIds.has(entry.primaryStatusPropertyId)
        ? entry.primaryStatusPropertyId
        : null,
    // FR-023: empty resolves to unset, never to a filter matching nothing.
    defaultRelatedItemTypeIds:
      declaredRelated.length > 0 ? declaredRelated : null
  };
}

/** One `views[]` entry → `ResolvedView`; `kind` classifies the open-string `type` (FR-010). */
function resolveView(view: RawView): ResolvedView {
  const kind =
    view.type === 'kanbanColumns'
      ? 'kanbanColumns'
      : view.type === 'table'
        ? 'table'
        : 'unknown';

  return {
    id: view.id,
    name: copyLocalizedText(view.name),
    description:
      view.description === undefined
        ? undefined
        : copyLocalizedText(view.description),
    kind,
    rawType: view.type,
    itemTypes: [...view.itemTypes],
    orderBy: resolveOrderBy(view.orderBy),
    filters: (view.filters ?? []).map(resolveFilter),
    columnGrouping: view.columnGrouping
      ? resolveColumnGrouping(view.columnGrouping)
      : undefined,
    cardLayout: view.cardLayout
      ? resolveCardLayout(view.cardLayout)
      : undefined,
    columns: view.columns ? [...view.columns] : undefined
  };
}

/** `views[].orderBy` → `ResolvedOrderBy`, carried through unchanged (research.md D-004). */
function resolveOrderBy(orderBy: RawOrderBy): ResolvedOrderBy {
  return { propertyId: orderBy.propertyId, direction: orderBy.direction };
}

/** One `views[].filters[]` entry → `ResolvedFilter`, carried through unchanged. */
function resolveFilter(filter: RawFilter): ResolvedFilter {
  return {
    propertyId: filter.propertyId,
    control: filter.control,
    label:
      filter.label === undefined ? undefined : copyLocalizedText(filter.label),
    // `default` is unconstrained JSON (`unknown`) — structurally cloned (not aliased) so
    // deep-freezing the resolved snapshot never freezes part of the input `document`.
    default:
      filter.default === undefined ? undefined : structuredClone(filter.default)
  };
}

/**
 * `views[].columnGrouping` (kanban-only) → `ResolvedColumnGrouping`, carried through
 * unchanged.
 */
function resolveColumnGrouping(
  columnGrouping: RawColumnGrouping
): ResolvedColumnGrouping {
  return {
    userControl: columnGrouping.userControl,
    default: columnGrouping.default,
    options: columnGrouping.options.map(resolveGroupingOption)
  };
}

/**
 * One `columnGrouping.options[]` entry → `ResolvedGroupingOption`, carried through
 * unchanged, except `minGroupSize` which defaults to `0` when the raw option omits it
 * (2026-07-13 schema addition; handover §4 — merge disabled, every group shown).
 */
function resolveGroupingOption(
  option: RawGroupingOption
): ResolvedGroupingOption {
  return {
    id: option.id,
    label:
      option.label === undefined ? undefined : copyLocalizedText(option.label),
    mode: option.mode,
    relatedItemTypeId: option.relatedItemTypeId,
    propertyId: option.propertyId,
    minGroupSize: option.minGroupSize ?? 0
  };
}

/** `views[].cardLayout` (kanban-only) → `ResolvedCardLayout`, carried through unchanged. */
function resolveCardLayout(cardLayout: RawCardLayout): ResolvedCardLayout {
  return {
    chipPropertyId: cardLayout.chipPropertyId,
    datePropertyId: cardLayout.datePropertyId
  };
}

/**
 * One `model.nodeNotes[]` entry → `ResolvedNodeNote` (FR-006). Raw `label` is optional
 * (required only when `visible: true`, validation rule S6); `ResolvedNodeNote.label` is
 * never optional, so an absent label (only possible on a `visible: false`, system-only
 * note) resolves to `''` — a value no consumer should ever read, since FR-006 requires
 * checking `.visible` before presenting a note at all.
 */
function resolveNodeNote(note: RawNodeNote): ResolvedNodeNote {
  return {
    uri: note.uri,
    label: note.label === undefined ? '' : copyLocalizedText(note.label),
    description: note.description,
    visible: note.visible
  };
}

/**
 * Is this task offered on a user-facing surface (FR-009)? An absent `availableTo` means both
 * audiences, so a configuration written before audiences existed is unchanged; `[]` parks the
 * task. Applied here, once, so `ResolvedConfig.assistantTasks` IS the user-visible list and no
 * assistant component has to filter for itself. Agent-only tasks are lost by design: the skill
 * catalog is built by the PHP middleware from the raw customization, never from this snapshot.
 */
function isAvailableToUsers(task: RawAiTask): boolean {
  return task.availableTo === undefined || task.availableTo.includes('user');
}

/** One `aiTasks[]` entry → `ResolvedAssistantTask` (FR-009). */
function resolveAssistantTask(task: RawAiTask): ResolvedAssistantTask {
  return {
    id: task.id,
    label: copyLocalizedText(task.label),
    prompt: copyLocalizedText(task.prompt),
    toolsToUse: task.toolsToUse ? [...task.toolsToUse] : undefined
  };
}

/**
 * Copies a `LocalizedText` value so the resolved snapshot never aliases a nested object
 * from `document` (kept RAW per data-model.md §2 — resolving to one locale is
 * `resolveText()`'s job, `text.ts`). A plain string is an immutable primitive and is
 * returned as-is; the `{ locale: string }` object form is shallow-copied.
 */
function copyLocalizedText(text: LocalizedText): LocalizedText {
  return typeof text === 'string' ? text : { ...text };
}

/** Indexes `items` by `id`, referencing the SAME objects (never copies) — data-model.md §2. */
function byId<T extends { id: string }>(items: readonly T[]): Map<string, T> {
  return new Map(items.map((item): [string, T] => [item.id, item]));
}

/**
 * Recursively `Object.freeze`s `value` and everything reachable from it — plain objects,
 * arrays, and (best-effort — see below) `Map`s — so the returned `ResolvedConfig` snapshot
 * can never be mutated by a consumer (research.md D-004). Idempotent (an already-frozen
 * node short-circuits), which also makes shared references safe to visit twice — e.g.
 * `roles.lifecycle` and `propertiesById.get('status')` point at the very same object.
 *
 * `Map`s are frozen as objects (blocks adding/removing OWN properties of the `Map`
 * instance), but freezing a `Map` does not stop its prototype `set`/`delete` methods from
 * mutating its internal data — the JS engine does not gate those on `Object.isFrozen`.
 * Callers rely on the `ReadonlyMap` TYPE (compile-time) for the maps themselves; every VALUE
 * stored in a resolved map is a plain object also reachable (and frozen) via the
 * corresponding ordered array, so the data a consumer can actually read through a map is
 * still fully protected at runtime.
 */
function deepFreeze<T>(value: T): T {
  if (value === null || typeof value !== 'object') {
    return value;
  }

  const target = value as unknown as object;

  if (Object.isFrozen(target)) {
    return value;
  }

  if (target instanceof Map) {
    for (const entry of target.values()) {
      deepFreeze(entry);
    }
  } else if (Array.isArray(target)) {
    for (const item of target) {
      deepFreeze(item);
    }
  } else {
    for (const key of Object.keys(target)) {
      deepFreeze((target as Record<string, unknown>)[key]);
    }
  }

  Object.freeze(target);
  return value;
}
