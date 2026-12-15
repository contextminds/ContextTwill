# Assistant System Prompt Specification

## Purpose

Lets a caller supply the system prompt for a chat turn, replacing the workspace's configured persona for that turn alone. It fixes how client-name substitution applies to a supplied prompt, that the messages array is not a second system-prompt channel, that a custom prompt never widens what the turn can do, and how the prompt in force is observed in debug mode.

## Requirements

### Requirement: The chat endpoint accepts a caller-supplied system prompt

The Bedrock chat endpoint (`/scripts/llm-api/tools/aws-claude-tools.php`) SHALL accept an optional top-level `systemPrompt` request field. When present and a non-empty string, it SHALL be used as the turn's system prompt **in place of** the workspace's configured prompt. When absent, empty, or not a string, the workspace's configured prompt SHALL be used.

A caller can thus frame a turn for a purpose the workspace's assistant doesn't serve, for example to grade an answer.

#### Scenario: Custom prompt replaces the workspace prompt

- **WHEN** a request carries a non-empty `systemPrompt`
- **THEN** the turn is framed by that text, and the workspace's configured system prompt does not appear in the model request

#### Scenario: Absent field

- **WHEN** a request omits `systemPrompt`
- **THEN** the turn is framed by the workspace's configured prompt

#### Scenario: Empty or malformed value does not blank the prompt

- **WHEN** a request carries `systemPrompt` as an empty or blank string, null, or a non-string value
- **THEN** the workspace's configured prompt is used, rather than the turn running with no system prompt at all

### Requirement: Client-name substitution applies to a caller-supplied prompt

The `${clientName}` and `${customization.clientName}` placeholders SHALL be substituted in a caller-supplied prompt on the same terms as in the workspace's configured prompt, so a caller can reuse the workspace's placeholder vocabulary without reimplementing the substitution.

#### Scenario: Placeholder substituted in a custom prompt

- **WHEN** a caller-supplied `systemPrompt` contains `${clientName}`
- **THEN** the resolved organization name is substituted before the turn is issued

### Requirement: The messages array is not a system-prompt channel

A first message with `role: system` SHALL be removed from the conversation and SHALL NOT become the turn's system prompt. `twill-test/contracts/php-endpoints.yaml` SHALL NOT list `system` among the permitted message roles.

#### Scenario: A system message is discarded

- **WHEN** a request's first message carries `role: system`
- **THEN** its content does not frame the turn, and the turn's system prompt comes from `systemPrompt` or the workspace configuration

#### Scenario: The API contract doesn't list the role

- **WHEN** an implementer reads the message role enumeration in the endpoint specification
- **THEN** `system` is absent, and the `systemPrompt` field is documented as the only way to supply one

### Requirement: A custom prompt does not widen what the turn can do

A caller-supplied system prompt SHALL change only how the turn is framed. It SHALL NOT alter tool availability, which depends only on `toolsToUse`, `tools` and the workspace's tool catalog, and it SHALL NOT relax authentication: only a signed-in user can send a turn.

#### Scenario: Tool access is unaffected by the prompt

- **WHEN** a request supplies a custom `systemPrompt` together with a `toolsToUse` allow-list
- **THEN** exactly the allow-listed tools are available, and no tool outside the allow-list becomes reachable because of the prompt

#### Scenario: Anonymous callers remain refused

- **WHEN** a request supplies a custom `systemPrompt` without a valid token
- **THEN** the endpoint refuses it exactly as it refuses any unauthenticated turn

### Requirement: The system prompt in force is observable in debug mode

In debug mode the stream SHALL carry the request actually sent to the model, including its system prompt: in `claudeApiParams` for Claude and other Converse models, and in `responsesApiParams` for GPT and LiteLLM. A client can thus confirm which prompt framed the turn.

#### Scenario: Consumer verifies the prompt actually used

- **WHEN** a debug-enabled turn supplies a custom `systemPrompt`
- **THEN** the request diagnostic shows that text as the turn's system prompt

#### Scenario: Consumer detects a rejected custom prompt

- **WHEN** a debug-enabled turn supplies a `systemPrompt` that the endpoint declines to apply
- **THEN** the request diagnostic shows the workspace prompt instead
