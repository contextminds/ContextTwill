# Assistant skill catalog (`activate_skill`)

How a workspace's **Skill Catalog** is composed, how each entry's agent-facing
description is resolved, and how an AI Task's **Task Audience** decides whether the
task reaches the agent at all.

The catalog spans three artifacts: the workspace's [Customization File](../glossary.md#customization-file)
([customization.schema.json](../../twill-apache/lifecycle/customization.schema.json), `$defs/aiTask`), the PHP code that builds it
(`skill_catalog.php` and `tool_defs_builder.php` in `twill-apache/scripts/llm-api/tools/`), and the
tool definitions the model receives on every assistant request
([llm-chat-streaming-protocol.md](llm-chat-streaming-protocol.md) describes the stream
those requests produce).

## Composition

**Every catalog entry is a skill file.** The catalog is built from `skills/{typeId}/*.md`, the
skill files of the workspace's type: a skill's name is its filename without `.md`, and its body —
what `activate_skill` returns — is the file's contents. The files of the bundled types come from
`customizations/{typeId}/skills/` in the repository.

An `aiTasks[]` entry **available to agents is a pointer to the file named `{task.id}.md`**, not a
skill of its own. Its `prompt` is never a skill body: a prompt is one or two sentences a user
sends as their own message, while a skill is a workflow written for an agent, with steps, tool
guidance, an output shape, and guardrails.

| Case | Result |
| --- | --- |
| File matching no configured task | A plain built-in skill. In the catalog, described by its own frontmatter, always available to agents. |
| Agent-available task **with** a matching file | The file is the entry: file body, name = task id, description resolved as below. |
| Agent-available task **without** a matching file | Logged (`error_log`, naming the task id and the expected path) and **skipped**. The rest of the catalog is unaffected. |
| Task **not** available to agents | The file named after it is removed from the catalog, even if it exists. See [Audience](#audience-availableto). |

Rules:

- **`{typeId}` falls back to the default folder.** When `model.typeId` is absent, is not a plain
  `[A-Za-z0-9_-]+` token, or has no matching folder, the skill files come from the default model
  type's folder (`skills/board`). A silent fallback, not an error.
- **The same folder supplies the assistant's workspace system prompt.** Each chat turn without a
  non-empty caller-supplied `systemPrompt` (the per-turn override in
  the `assistant-system-prompt` spec) is framed by
  `skills/{typeId}/system-prompt.txt`, resolved with the same fallback: a missing folder or a
  missing file yields `skills/board/system-prompt.txt`. A new `typeId` whose folder does not
  exist therefore inherits the board persona *and* the board's built-in skills; a folder holding
  only `system-prompt.txt` gives the workspace its own persona with an empty catalog (no
  `activate_skill` tool), which is the intended shape for a workspace whose tasks are user-only.
- **A task with no usable `id` or `prompt` never reaches the catalog** — the customization reader
  drops it first, and logs it.
- **A workspace with no skill files has no catalog**, whatever its tasks declare, and the
  `activate_skill` tool is dropped from its requests entirely.
- **`aiTasks[].toolsToUse` is not enforced here.** The toolset is fixed per request. The frontend applies it as a default
  when it sends the request.

How the files get into a running installation, and how an operator replaces them, is described in
[customization-authoring.md](../customization-authoring.md).

There is no name-collision rule: a task and a file with the same name *are* the same
catalog entry.

## Description resolution

The description is what the model reads when choosing a skill, so its job is to say
**when to use** the skill — not to restate what it does.

Resolved in this order:

1. **The file's frontmatter `description:`** — the leading `---` block. This wins, because it sits
   next to the workflow it describes and is revised in the same edit.
2. **The task's `agentDescription`**, when the file declares none. Used verbatim: no label prefix,
   no prompt excerpt appended, no truncation.
3. **The derived `User-defined task: {label}. {first 200 characters of prompt}`**, when neither is
   present, so no entry ever reaches the agent undescribed.

`agentDescription` is a **plain string, deliberately not `$defs/i18n`**: agent-facing text is
English by default in Twill and carries no per-language variants, unlike the user-facing
`label` and `prompt`. Readers therefore must **not** route it through their i18n resolution — two
workspaces sharing a task get the same agent description whatever their `interfaceLanguage.default`
is, while the step-3 derivation still follows each workspace's default language, because it is
built from `label` and `prompt`.

Because it is not a display text, `agentDescription` is outside the localized display-text
validation rule in the frontend: nothing has to check that it carries a default-language
entry. It is still shape-checked (a non-string or empty value is a validation finding).

## Audience (`availableTo`)

`aiTasks[].availableTo` is an array over `"agent"` and `"user"` naming the surfaces the
task is offered on:

| Value | Surface |
| --- | --- |
| `"agent"` | in the workspace's skill catalog, and activatable by name |
| `"user"` | a one-click suggestion on a new or empty chat |

- **Absent means `["agent", "user"]`.** The default is applied by each reader; no file
  is ever rewritten to carry it.
- **`[]` is valid and parks the task**: configured, offered nowhere. It is how a task is
  retired from circulation without losing its text.
- **The agent-side filter is applied once, at catalog-build time.** A task whose audience
  lacks `"agent"` takes the skill file named after it out of the catalog, and it is therefore
  absent from the `activate_skill` tool's description, absent from the closed set of names the
  tool accepts, and unresolvable by name — a name the model guesses or hallucinates returns the
  invalid-skill-name error. **A declared task governs its file**: without that, a user-only task
  would leave its skill file sitting in the catalog and `availableTo: ["user"]` would be no gate
  at all.
- **The user-side filter is applied when the frontend resolves the configuration**, so the
  resolved assistant-task list is the user-visible list by construction; no assistant
  component filters for itself.
- **A skill file matching no configured task is always available to agents.** There is no
  frontmatter counterpart to `availableTo`; audience is declared on the task, so a file nobody
  declares has none to inherit.

### Routing, not authorization

`availableTo` decides what is *offered*, not what is *permitted* — the same framing
`toolsToUse` carries ("a request default, not an access-control decision").

- Hiding a task from **users** hides a chip and nothing more: `customization.json` is
  served to the frontend in full, prompts included. Treating `availableTo: ["agent"]`
  as a way to keep prompt text secret is a mistake.
- Hiding a task from **agents** does take effect server-side (the catalog is built in
  the PHP code from the raw customization, never from the frontend's resolved
  config), but it is still task routing: every tool call must be authorized
  independently regardless of how the agent reached it.
- Hiding a task from agents also hides its **skill file**, whose text is not served to the
  frontend — but that is a consequence of the routing decision, not a way to store secrets.

## What the agent receives

The catalog is expanded into the `activate_skill` tool definition on every assistant
request:

- the tool's **description** carries the catalog as
  `<available_skills><skill> <name>…</name> <description>…</description> </skill>…</available_skills>`,
  with `&`, `<` and `>` escaped;
- the tool's **`skillName` input** is an `enum` of exactly the catalog's names;
- when the catalog is **empty** — the workspace's skills folder holds no `.md` files, or every
  file in it is named by a task not available to agents — the `activate_skill` tool is dropped
  from the request's tool definitions entirely (the template's `"$requires": "skills"` gate).

Calling `activate_skill` with a name in the catalog returns that skill file's contents; any
other name returns `{"error": "Invalid skillName"}`.

Because the catalog rides in the tool definitions of **every** request, its size is a
per-request cost — which is why the step-3 derivation truncates at 200 characters and why a
description should be a trigger sentence, not a second copy of the workflow.

## Authoring guidance

- **A task available to agents needs a skill file named after its id.** Ship both in the same
  release; a task whose file is missing is absent from the agent's menu and visible only in the
  logs. For a worked example, see `clinic-rules-compliance-2`: six tasks, and six files
  named `situationsPlaybook.md`, `regulatoryCoverage.md`, and so on.
- **Write the skill's description in the file's frontmatter.** It travels with the workflow, so
  rewriting one is rewriting the other. Open with *when* to use it (the phrasings a user would
  use), then say what it produces, and cross-reference sibling skills the way the shipped files do.
- **`agentDescription` is the fallback**, useful when a file's frontmatter is thin or when the
  configuration wants to say something the file does not. Do not translate it: if a task's `label`
  and `prompt` are bilingual, its `agentDescription` is still one English string — the deliberate
  exception.
- **Write the prompt for the user, not the agent.** It becomes the user's own message when
  they click the chip; the agent never sees it as a skill.
- Set `availableTo` explicitly when a task is meant for only one surface. Leave it out
  when the task is for both.
