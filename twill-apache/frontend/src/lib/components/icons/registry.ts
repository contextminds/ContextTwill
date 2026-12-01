import type { Component } from 'svelte';

import Book from './Book.svelte';
import Briefcase from './Briefcase.svelte';
import Bug from './Bug.svelte';
import Calendar from './Calendar.svelte';
import ChatText from './ChatText.svelte';
import CheckSquare from './CheckSquare.svelte';
import Circle from './Circle.svelte';
import ClipboardCheck from './ClipboardCheck.svelte';
import File from './File.svelte';
import FileText from './FileText.svelte';
import Gavel from './Gavel.svelte';
import Handshake from './Handshake.svelte';
import Hash from './Hash.svelte';
import Lightbulb from './Lightbulb.svelte';
import Lightning from './Lightning.svelte';
import ListNumbers from './ListNumbers.svelte';
import MagnifyingGlass from './MagnifyingGlass.svelte';
import Megaphone from './Megaphone.svelte';
import Package from './Package.svelte';
import Paperclip from './Paperclip.svelte';
import Path from './Path.svelte';
import PuzzlePiece from './PuzzlePiece.svelte';
import Question from './Question.svelte';
import Scales from './Scales.svelte';
import ShieldCheck from './ShieldCheck.svelte';
import Signpost from './Signpost.svelte';
import Sword from './Sword.svelte';
import Target from './Target.svelte';
import Tray from './Tray.svelte';
import User from './User.svelte';
import Users from './Users.svelte';
import Warning from './Warning.svelte';
import WarningCircle from './WarningCircle.svelte';
import WarningOctagon from './WarningOctagon.svelte';
import Wrench from './Wrench.svelte';

/**
 * Generic icon-token registry (feature 004 research D-010: "icons are opaque tokens").
 *
 * `../bm-docs/customization/*.json` presentation config (`itemType.icon`,
 * `presentation.fallback.icon`, node-property-value icons, …) carries icon identity as
 * free-form kebab-case strings the frontend never assigns meaning to (Constitution I: no
 * domain concept — including a specific icon name — is special-cased in code). This registry
 * is the single generic **token → Svelte SVG component** lookup every consumer shares (feature
 * 005's dashboard is the first; 006/011 reuse it), so no feature re-implements icon resolution.
 *
 * The map is built on an `Object.create(null)` base (no inherited `Object.prototype` members —
 * `constructor`, `toString`, `__proto__`, … — to leak through a lookup) and frozen, so it is
 * safe to index directly; `resolveIcon` additionally guards every lookup with
 * `Object.hasOwn` for defense in depth. Coverage is the canonical configs' vocabulary in
 * `e2e/fixtures/config/{board,health-clinic,product-dev}.customization.json` (byte-identical
 * copies of the `../bm-docs/customization/` originals; `registry.test.ts` fails if any fixture
 * declares an unregistered token): known tokens reuse an existing house-style icon where
 * its shape already matches (`alert-triangle` → the existing `Warning` triangle, `shield-check`
 * → the existing `ShieldCheck` shield) and otherwise ship a new Phosphor-style component (see
 * `ATTRIBUTION.md`). `'circle'` doubles as the registry's own built-in fallback-of-last-resort
 * token (see `resolveIcon`).
 *
 * An unregistered token is never an error — `resolveIcon` is the only sanctioned way to read
 * this map (never index it directly), because it alone implements the D-010 fallback chain and
 * totality guarantee.
 */
export const registry: Record<string, Component> = Object.freeze(
  Object.assign(Object.create(null) as Record<string, Component>, {
    'alert-circle': WarningCircle,
    'alert-octagon': WarningOctagon,
    'alert-triangle': Warning,
    book: Book,
    briefcase: Briefcase,
    bug: Bug,
    calendar: Calendar,
    'check-square': CheckSquare,
    circle: Circle,
    'clipboard-check': ClipboardCheck,
    file: File,
    'file-text': FileText,
    gavel: Gavel,
    handshake: Handshake,
    hash: Hash,
    'help-circle': Question,
    inbox: Tray,
    lightbulb: Lightbulb,
    'list-ordered': ListNumbers,
    megaphone: Megaphone,
    'message-square': ChatText,
    milestone: Signpost,
    package: Package,
    paperclip: Paperclip,
    puzzle: PuzzlePiece,
    route: Path,
    scale: Scales,
    search: MagnifyingGlass,
    'shield-check': ShieldCheck,
    swords: Sword,
    target: Target,
    tool: Wrench,
    user: User,
    users: Users,
    wrench: Wrench,
    zap: Lightning
  })
);

/** The registry's own built-in fallback-of-last-resort token (D-010). Always registered. */
const GENERIC_FALLBACK_TOKEN = 'circle';

/**
 * Resolves an icon token to its Svelte SVG component per the D-010 fallback chain:
 *
 * 1. `token` is a registered key → that token's own component (the `fallbackToken` argument is
 *    ignored — a known primary token always wins).
 * 2. Otherwise, `fallbackToken` is a registered key → the fallback token's own component.
 * 3. Otherwise (including an absent/`undefined` or also-unregistered `fallbackToken`) → the
 *    built-in generic `circle` component.
 *
 * **Total**: never throws and never returns `undefined` for any string input, including `''`,
 * whitespace, arbitrarily long or non-ASCII strings, and `Object.prototype` member names
 * (`constructor`, `toString`, `__proto__`, `hasOwnProperty`, `valueOf`,
 * `propertyIsEnumerable`, `isPrototypeOf`) — every lookup is an `Object.hasOwn` own-property
 * check against the null-prototype {@link registry}, never a bare `registry[token]` index, so a
 * junk token can never resolve to a stray native prototype member. Token matching is exact and
 * case-sensitive (no trimming/normalization): only byte-identical, registered tokens match.
 *
 * No domain vocabulary (item-type ids, status-value ids, …) is ever special-cased here — an
 * unregistered domain token falls through this same chain like any other unknown string
 * (Constitution I).
 *
 * @param token - The icon token to resolve (e.g. `itemType.icon`). Opaque, unvalidated input.
 * @param fallbackToken - An optional config-declared fallback token (e.g.
 *   `presentation.fallback.icon`), tried when `token` is unregistered.
 * @returns The resolved icon's Svelte component. Never `undefined`.
 */
export function resolveIcon(token: string, fallbackToken?: string): Component {
  if (Object.hasOwn(registry, token)) {
    return registry[token];
  }

  console.warn(`Unknown icon token: ${token}`);

  if (fallbackToken !== undefined && Object.hasOwn(registry, fallbackToken)) {
    return registry[fallbackToken];
  }

  if (fallbackToken !== undefined) {
    console.warn(`Unknown icon fallback token: ${fallbackToken}`);
  }

  return registry[GENERIC_FALLBACK_TOKEN];
}
