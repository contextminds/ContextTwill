# Spec Delta

## MODIFIED Requirements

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
