/**
 * The tool ids a `{"toolData": …}` stream line can carry (011-ai-assistant, FR-005).
 *
 * SOURCE OF TRUTH: the sibling bm-php repo's `scripts/llm-api/tools/tool-defs.template.json`.
 * `ToolDefsBuilder` templates each tool's DESCRIPTION and enums per workspace and may DROP a tool
 * (`$requires`: `strategicCategory` / `skills`), but it never renames one and never synthesizes a
 * new id — so this list is the complete set the wire can carry, and skills are an
 * `activate_skill` ARGUMENT rather than tools of their own. The coupling is BY HAND: a tool added
 * there needs an entry here (plus its `assistant_tool_*` label in `messages/{en,cs}.json`) in the
 * same change; `tests/live/assistant.live.test.ts` pins the set against what the running backend
 * actually emits, and `toolLabel`'s mechanical fallback keeps a missed addition readable rather
 * than broken in the meantime.
 *
 * LEAF (tasks.md's "Leaf-module rule", `./index.ts`'s own header): zero `$lib`/`$app` imports, so
 * the live tier — no SvelteKit runtime, no `$lib` resolution at all — can import it directly by
 * relative path. That is exactly why the id set lives here rather than inside `./tool-labels`,
 * which imports the message catalog and therefore cannot be a leaf. The two stay in lockstep at
 * COMPILE time: `./tool-labels` types its map as `Record<AssistantToolId, …>`, so an id added
 * here without a label there is a type error, not a silent gap.
 */
export const ASSISTANT_TOOL_IDS = [
  'knowledge_base_open_topics_overview',
  'knowledge_base_get_items',
  'knowledge_base_write',
  'knowledge_base_get_document_text',
  'knowledge_base_get_item_details',
  'knowledge_base_get_strategy_context',
  'get_current_datetime',
  'activate_skill',
  'ask_user'
] as const;

/** One member of {@link ASSISTANT_TOOL_IDS}. */
export type AssistantToolId = (typeof ASSISTANT_TOOL_IDS)[number];

/** Whether `name` is a tool id this repo knows (and therefore carries a label for). Total. */
export function isAssistantToolId(name: string): name is AssistantToolId {
  return (ASSISTANT_TOOL_IDS as readonly string[]).includes(name);
}
