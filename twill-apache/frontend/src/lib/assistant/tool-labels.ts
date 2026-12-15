import { m } from '$lib/paraglide/messages';

import type { AssistantToolId } from './tool-ids';

/**
 * Tool id → member-facing activity label (011-ai-assistant, FR-005 / research.md D-002).
 *
 * WHAT THIS SOLVES: a `{"toolData": …}` stream line carries a `context` string ONLY on its
 * `completed` phase (`buildToolDataEvent` in `twill-apache/scripts/llm-api/tools/tool-service.php`).
 * On `started` and `executing` — i.e. for the whole time the tool is actually running, which is
 * the whole time the member is waiting — there is no `context`, so the fallback in
 * `context.svelte.ts`'s `#applyEvent` is all the activity indicator has to show. Before this
 * module that fallback was `toolData.name` itself, which put the raw protocol id
 * (`knowledge_base_get_items`) in front of the member, untranslated in both locales.
 *
 * The id set lives in `./tool-ids` (a LEAF, importable by the live tier); this module is NOT a
 * leaf — it imports the message catalog. Typing the map as `Record<AssistantToolId, …>` is what
 * keeps the two in lockstep: an id added there without a label here fails `pnpm check`.
 *
 * Modeled on `src/lib/shell/roles/index.ts` (`roleLabel`), the established precedent in this
 * codebase for a fixed backend vocabulary resolved through the message catalog with a total,
 * never-throwing fallback for values outside it.
 */
const TOOL_LABELS: Record<AssistantToolId, () => string> = {
  knowledge_base_open_topics_overview: () =>
    m.assistant_tool_knowledge_base_open_topics_overview(),
  knowledge_base_get_items: () => m.assistant_tool_knowledge_base_get_items(),
  knowledge_base_write: () => m.assistant_tool_knowledge_base_write(),
  knowledge_base_get_document_text: () =>
    m.assistant_tool_knowledge_base_get_document_text(),
  knowledge_base_get_item_details: () =>
    m.assistant_tool_knowledge_base_get_item_details(),
  knowledge_base_get_strategy_context: () =>
    m.assistant_tool_knowledge_base_get_strategy_context(),
  get_current_datetime: () => m.assistant_tool_get_current_datetime(),
  activate_skill: () => m.assistant_tool_activate_skill(),
  ask_user: () => m.assistant_tool_ask_user()
};

/**
 * Localized activity label for a `toolData.name` (FR-005).
 *
 * A known id resolves through its `assistant_tool_*` catalog entry. Anything else — a tool added
 * to the server ahead of a label here — is humanized MECHANICALLY (`_` → space, first letter
 * uppercased, nothing else touched) and therefore bypasses the catalog and stays
 * locale-invariant, exactly as `roleLabel` treats a role outside its four: readable prose, never
 * an invented label smoothed onto an unknown token (Principle II). An empty id — which the wire
 * should never send, `toolData.name` being required — yields the generic `assistant_thinking`
 * label, since an empty activity row would read as a stalled turn.
 *
 * Total: never throws, for any string.
 */
export function toolLabel(name: string): string {
  const known = TOOL_LABELS[name as AssistantToolId];
  if (known) {
    return known();
  }

  if (name === '') {
    return m.assistant_thinking();
  }

  const humanized = name.replaceAll('_', ' ');
  return humanized.charAt(0).toUpperCase() + humanized.slice(1);
}
