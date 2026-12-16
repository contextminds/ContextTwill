# Assistant Skill Catalog Specification

## Purpose

Defines what the assistant's agent can activate: the catalog of skill files assembled for a workspace, and how configured AI tasks point at them. `docs/contracts/assistant-skill-catalog.md` describes the same rules for authors and implementers. It fixes how an entry's agent-facing description is resolved, how audience gates catalog membership and activation, and how the catalog reaches the agent.

## Requirements

### Requirement: Catalog is composed of skill files, which agent-available tasks point at

A workspace's skill catalog SHALL be composed of the skill files for the workspace's model type (the `*.md` files in the `skills/` folder of the type, from the image and from the installation). A skill file's name SHALL be its filename without the `.md` extension, its agent-facing description SHALL be resolved as described below, and its body — what the agent receives on activation — SHALL be the file's contents.

A configured AI task available to agents SHALL enter the catalog only through the skill file whose name matches the task's id. When no such file exists, the system SHALL record the omission in its logs and exclude the task from the catalog, leaving the rest of the catalog intact. A task's prompt SHALL NOT be used as a skill body: the prompt is what a member sends as their own message, and a skill is a workflow written for an agent.

A skill file matching no configured task SHALL be in the catalog on its own. A workspace whose model type has no skill folder SHALL use the folder of the default model type, `board`.

#### Scenario: Catalog is the workspace's skill files

- **GIVEN** a workspace whose model type ships six skill files, all named after configured agent-available tasks, plus one named after no task
- **WHEN** the catalog is built for a request
- **THEN** it holds seven entries — one per file — each with a name, an agent-facing description, and the file's contents as its body

#### Scenario: Agent-available task with no matching skill file is skipped

- **GIVEN** a configured task available to agents whose id matches no skill file
- **WHEN** the catalog is built
- **THEN** the task is absent from the catalog, the omission is recorded in the logs, and every other entry is unaffected

#### Scenario: Skill file with no configured task stands on its own

- **GIVEN** a skill file whose name matches no configured task
- **WHEN** the catalog is built
- **THEN** the file is in the catalog, described by its own frontmatter

#### Scenario: Activation returns the skill file's contents

- **GIVEN** a catalog entry backed by a skill file, whose id also names a configured task carrying a prompt
- **WHEN** the agent activates that skill by name
- **THEN** it receives the file's contents as the skill body, and never the task's prompt

#### Scenario: Unknown model type falls back to the default skills

- **GIVEN** a workspace whose configured model type has no matching skill folder
- **WHEN** the catalog is built
- **THEN** the skill files come from the default model type's folder instead, and no error is raised

### Requirement: Agent-facing description resolves from the file, then the task

A catalog entry's agent-facing description SHALL be the `description:` entry of the skill file's leading frontmatter block. When the file declares none and the entry is named by a configured task, the description SHALL fall back to that task's configured agent description, taken as the plain string it is written as — agent-facing text is English by default and carries no per-language variants, so it SHALL NOT be resolved by interface language the way the task's label and prompt are. When neither is present and the entry is named by a task, the description SHALL fall back to the task's label followed by the opening of its prompt text, resolved by the workspace's default interface language.

The description SHALL describe when to use the skill; it SHALL NOT be used as the skill's body.

#### Scenario: File's frontmatter description wins

- **GIVEN** a skill file declaring a frontmatter description, named by a task that also configures an agent description
- **WHEN** the catalog is built
- **THEN** the entry carries the file's description — the workflow and the text describing it stay together

#### Scenario: Task's agent description fills in for a file without frontmatter

- **GIVEN** a skill file declaring no frontmatter description, named by a task that configures an agent description
- **WHEN** the catalog is built
- **THEN** the entry carries that task's agent description exactly as written, with no label prefix and no prompt excerpt appended

#### Scenario: Agent description is language-independent

- **GIVEN** two workspaces carrying the same task and the same frontmatter-less skill file, one with English as its default interface language and one with Czech
- **WHEN** the catalog is built for each
- **THEN** both entries carry the same agent description text, while the last-resort derivation for an entry without one still follows each workspace's default interface language

#### Scenario: Neither source describes the skill

- **GIVEN** a skill file with no frontmatter description, named by a task configuring no agent description
- **WHEN** the catalog is built
- **THEN** the description falls back to the task's label plus the opening of its prompt, so no entry ever reaches the agent undescribed

### Requirement: Audience gates catalog membership and activation

A configured AI task SHALL govern the audience of the skill file named after it: the file SHALL enter the catalog only when the task's audience includes agents. A file whose name matches a task whose audience omits agents SHALL be absent from the catalog, absent from the set of activatable skill names offered to the agent, and unresolvable by name — its prompt SHALL still be offered to members as a one-click suggestion when the audience includes users. A task that configures no audience SHALL be treated as available to both agents and users. A skill file matching no configured task SHALL always be available to agents.

Audience is task routing, not authorization: it decides what is offered, and the system SHALL still authorize every tool call independently.

#### Scenario: User-only task keeps its skill file out of the catalog

- **GIVEN** a configured task whose audience is users only, and a skill file named after it
- **WHEN** the catalog is built
- **THEN** neither the task nor its file appears in the catalog or in the activatable skill names sent to the agent, while the task is still offered to members as a suggestion

#### Scenario: Guessed name for a user-only task cannot be activated

- **GIVEN** a configured task whose audience is users only
- **WHEN** the agent calls the activation tool with that task's id as the skill name
- **THEN** the call fails as an invalid skill name and no skill body is returned

#### Scenario: Task with no configured audience is available to agents

- **GIVEN** a configuration written before audiences existed, whose tasks configure none, and skill files named after them
- **WHEN** the catalog is built
- **THEN** every such file is in the catalog

### Requirement: The catalog reaches the agent through the activation tool definition

The system SHALL present the catalog to the agent as part of the skill-activation tool: each entry's name and agent-facing description in the tool's description, and the set of entry names as the closed set of values the tool accepts. When a workspace's catalog is empty, the system SHALL NOT offer the activation tool at all.

#### Scenario: Catalog entries are offered as the tool's allowed names

- **GIVEN** a workspace with a non-empty catalog
- **WHEN** the tool definitions are built for a request
- **THEN** the activation tool lists every entry's name and description, and accepts exactly those names

#### Scenario: Empty catalog drops the activation tool

- **GIVEN** a workspace whose model type ships no skill files
- **WHEN** the tool definitions are built
- **THEN** the activation tool is not among them, whatever tasks the configuration declares
