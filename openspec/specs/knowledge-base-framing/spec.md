# Knowledge Base Framing Specification

## Purpose
Defines how a Customization File says whether a workspace holds the knowledge base of an organization or of a person, and how the assistant's fixed wording, the text used for a missing name, the baseline prompt and the customization check follow it.

## Requirements

### Requirement: The Customization File declares the kind of knowledge base

The Customization File SHALL accept an optional top-level `kbKind` that states whose knowledge base the workspace holds. The recognized values SHALL be `organizational` and `personal`. A Customization File without `kbKind` SHALL be read as `organizational`. `companyName` SHALL remain the required name field and SHALL hold the name of the organization or of the person the knowledge base belongs to.

The JSON Schema of the Customization File SHALL list the two recognized values, so that the authoring-time schema check reports any other value.

#### Scenario: A file without the field is organizational

- **WHEN** a Customization File carries no `kbKind`
- **THEN** every reader treats the knowledge base as `organizational`

#### Scenario: A personal knowledge base is declared with one field

- **WHEN** a Customization File carries `kbKind: "personal"` and a person's name in `companyName`
- **THEN** the file passes the schema check and every reader treats the knowledge base as `personal`

#### Scenario: The schema check reports a value it does not know

- **WHEN** a Customization File carrying `kbKind: "family"` is checked against the JSON Schema
- **THEN** the check reports the value as not allowed

### Requirement: An unrecognized kind is recorded, not refused

A reader that meets a `kbKind` it does not recognize, including a value that is not a string or that differs from a recognized value only by case or spacing, SHALL treat the knowledge base as `organizational` and SHALL keep using the rest of the Customization File. When the PHP code fetches a workspace's Customization File and finds such a value, it SHALL record the value and the workspace in its log. No reader SHALL reject the Customization File, fall back to the bundled default customization, or report a configuration error because of it.

#### Scenario: The assistant keeps the workspace's own customization

- **WHEN** the assistant's tool definitions are built for a workspace whose Customization File carries `kbKind: "family"`
- **THEN** the tool definitions use the workspace's own Item Types and the organizational wording

#### Scenario: The unrecognized value is recorded with the workspace

- **WHEN** the PHP code fetches the Customization File of workspace `ws-1` and it carries `kbKind: "family"`
- **THEN** its log holds a line naming `ws-1` and the value `family`

#### Scenario: A non-string value is treated the same way

- **WHEN** a Customization File carries `kbKind: 3` or `kbKind: ["personal"]`
- **THEN** the knowledge base is treated as `organizational`, the document is not rejected and no error is raised

### Requirement: An organizational knowledge base uses organization wording

For a Customization File that carries no `kbKind`, or carries `kbKind: "organizational"`, the fixed text of the assistant's tool definitions, the name fallbacks and the baseline retrieval prompt SHALL use organization wording.

#### Scenario: The organizational phrases are present

- **WHEN** the tool definitions are expanded for a customization without `kbKind`
- **THEN** the description of `knowledge_base_write` contains "the company knowledge graph ingestion service" and "would be valuable to other team members in future queries", and the description of `knowledge_base_get_strategy_context` begins with "Retrieves the company's long-term strategic context"

#### Scenario: The organizational fallbacks are present

- **WHEN** a customization without `kbKind` has no usable `companyName` and the request supplies no client name
- **THEN** the open-items overview description contains "the organization is currently dealing with" and the system prompt's client name is "unknown organization (ask if needed)"

#### Scenario: The baseline prompt names the organization's documents

- **WHEN** the baseline retrieval prompt is rendered for a customization without `kbKind` and with no caller-supplied prompt
- **THEN** it contains "the organization's documents." and no unexpanded placeholder

### Requirement: The fixed text of the tool definitions follows the kind

The text of the assistant's tool definitions that does not come from the Customization File or from skill files SHALL follow the knowledge base kind. For a `personal` knowledge base that text SHALL NOT name a company, an organization or team members. Where the text refers to the holder of the knowledge base it SHALL use the name from `companyName`.

#### Scenario: The write tool speaks of a personal knowledge graph

- **WHEN** the tool definitions are expanded for a `personal` customization
- **THEN** the description of `knowledge_base_write` contains "the personal knowledge graph ingestion service" and "is worth keeping for future conversations"

#### Scenario: The strategy tool names the person

- **WHEN** the tool definitions are expanded for a `personal` customization that declares strategy categories and has the name "Alex Novak"
- **THEN** the description of `knowledge_base_get_strategy_context` begins with "Retrieves Alex Novak's long-term goals and context"

#### Scenario: No organization wording remains in the fixed text

- **WHEN** the tool definitions are expanded for a `personal` customization whose own texts contain none of the words
- **THEN** no tool description other than the skill catalog's contains "company", "organization" or "team members", and no description contains an unexpanded placeholder

### Requirement: The fallback for a missing name follows the kind

When the Customization File provides no usable name, the text that stands in for it SHALL follow the knowledge base kind: "the organization" in tool descriptions and "unknown organization (ask if needed)" as the assistant's client name for an `organizational` knowledge base, and "the owner of this knowledge base" and "unknown person (ask if needed)" for a `personal` one. A client name supplied with the request SHALL take precedence over the name from the Customization File and over either fallback.

#### Scenario: A personal knowledge base without a name

- **WHEN** the assistant's system prompt is loaded for a `personal` customization without a usable `companyName` and the request supplies no client name
- **THEN** the client-name placeholder is replaced by "unknown person (ask if needed)"

#### Scenario: The open-items overview names the owner

- **WHEN** the tool definitions are expanded for a `personal` customization without a usable `companyName`
- **THEN** the description of `knowledge_base_open_topics_overview` contains "the owner of this knowledge base is currently dealing with"

#### Scenario: The request's client name still wins

- **WHEN** a request supplies a client name for a `personal` customization
- **THEN** the system prompt carries the supplied name and neither fallback

### Requirement: The baseline retrieval prompt follows the kind

The baseline retrieval route's own system prompt SHALL describe whose documents the passages come from according to the knowledge base kind: "the organization's documents" for `organizational` and "the knowledge base owner's documents" for `personal`. A caller-supplied prompt that contains the same placeholder SHALL have it substituted on the same terms as the client-name placeholders.

#### Scenario: A personal knowledge base under the baseline route

- **WHEN** the baseline retrieval prompt is rendered for a `personal` customization with no caller-supplied prompt
- **THEN** it contains "the knowledge base owner's documents." and does not contain "organization"

#### Scenario: A caller-supplied prompt uses the placeholder

- **WHEN** a caller-supplied prompt on the baseline route contains `${kbDocuments}`
- **THEN** the placeholder is replaced by the phrase for the workspace's knowledge base kind

### Requirement: The customization check reports organization wording in a personal customization

`twill-apache/lifecycle/check-customization.py` SHALL read `kbKind`. For a `personal` Customization File it SHALL report, per file, organization wording found in the customization's own prompts and skill files and in the texts of the Customization File itself, and SHALL NOT count the prompt variable name `company_name` or the key `companyName` as such wording. For an unrecognized `kbKind`, of any JSON type, it SHALL report the value. Both SHALL be notes for the author: the check SHALL still complete, and neither SHALL change its exit status.

#### Scenario: A personal customization whose prompt speaks of a company

- **WHEN** the check runs on a `personal` Customization File whose `kg-extraction.txt` contains "the company" twice
- **THEN** the check prints a note naming that file and the count, and exits as it would have without the note

#### Scenario: The prompt variable is not wording

- **WHEN** a prompt of a personal customization contains `{{ company_name }}` and no other organization wording
- **THEN** the check prints no organization-wording note for that file

#### Scenario: A value of another JSON type does not stop the check

- **WHEN** the check runs on a Customization File carrying `kbKind: ["personal"]`
- **THEN** it prints a note with the value and completes with its usual exit status

#### Scenario: An organizational customization is not scanned

- **WHEN** the check runs on a Customization File without `kbKind`
- **THEN** it prints no organization-wording note
