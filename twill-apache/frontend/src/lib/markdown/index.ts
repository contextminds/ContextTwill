/**
 * Public surface of the bounded-subset markdown renderer (feature 011-ai-assistant, T015;
 * plan.md "Structure Decision", research.md D-011a). This barrel is the ONLY sanctioned import
 * path — `./types`, `./tokenize`, `./stream` and `./links` are internal module paths, not a
 * contract; every consumer imports `$lib/markdown`.
 *
 * **Why this module lives outside `src/lib/assistant/`**: it carries zero assistant-specific
 * logic, and `http://rknown.com/` (the href `./links.ts`'s `classifyHref` recognizes) is a
 * repo-wide knowledge-base URI namespace, not an assistant concept — it already appears in
 * item-detail, live tests and e2e fixtures (D-011a). Consumers are
 * `src/lib/components/markdown/**` (block/inline rendering with no `{@html}` anywhere — D-011)
 * and `src/lib/assistant/context.svelte.ts` (threads `appendChunk`/`finalize` output into the
 * turn state machine); the barrel being the only import path is what keeps a future consumer
 * outside 011 cheap to add (D-011a).
 *
 * This is the module's COMPLETE surface: all four leaves (`./types`, `./tokenize`, `./stream`,
 * `./links`) are fronted at once, at the single task tasks.md schedules for this barrel (T015).
 * Unlike `$lib/assistant`'s barrel, no later 011 task extends it further.
 *
 * Pure re-exports only — no logic lives here. Each underlying file already carries full TSDoc
 * (data-model.md §3 "Markdown token tree"; research.md D-009/D-010/D-011); this header does not
 * repeat it.
 *
 * **Deliberately NOT re-exported**: `./tokenize`'s `scanBlocks`/`parseInline`. Both are exported
 * from that module, but only as "a deliberate, purely-additive reuse seam for T011 (stream.ts)"
 * (decisions-log.md "T010") — never intended as public vocabulary. Keeping them off this barrel
 * keeps the feature's public surface to exactly what the token tree and the streaming/link
 * contracts need (Constitution III).
 */

// The markdown token tree (data-model.md §3): the vocabulary every export below is expressed
// in. Type-only — this module has no runtime representation of its own.
export type { Block, Inline } from './types';

// Whole-document parser (research.md D-011's bounded grammar). `scanBlocks`/`parseInline` are
// intentionally not re-exported — see this file's header.
export { parseBlocks } from './tokenize';

// Streaming render state (research.md D-010: sealed-prefix / open-tail, inline hold-back, the
// three safety valves). `MarkdownStreamState` is the type threaded through `createStreamState`
// -> repeated `appendChunk` -> `finalize`.
export type { MarkdownStreamState } from './stream';
export { createStreamState, appendChunk, finalize } from './stream';

// Href classification for inline links (research.md D-009: the `http://rknown.com/` item
// namespace vs. the external scheme allowlist vs. inert plain text). The classification is an
// inline literal union (`'item' | 'external' | 'unsafe'`), not separately named, so there is no
// further type to re-export here.
export { classifyHref } from './links';
