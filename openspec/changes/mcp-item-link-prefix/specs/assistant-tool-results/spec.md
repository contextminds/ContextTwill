# Spec Delta

## ADDED Requirements

### Requirement: MCP results carry a prefix for links to items
Over MCP, a successful structured tool result that holds at least one item `uri` SHALL carry the top-level string
`itemLinkPrefix`, placed before the items. Its value SHALL be `{origin}/w/{workspaceId}/resource?uri=`, with the configured
public origin of the installation and the workspace of the connection. The prefix followed by the unchanged `uri` SHALL be the
address of that item's page. The text block and the structured content SHALL carry the same value.

#### Scenario: Search result over MCP
- **GIVEN** an installation with the public origin `https://twill.example.com`
- **WHEN** an app connected to workspace `aB3xY` calls `knowledge_base_get_items` and items are found
- **THEN** the result carries `"itemLinkPrefix": "https://twill.example.com/w/aB3xY/resource?uri="` once, and no item carries a
  link of its own

#### Scenario: The joined link opens the item
- **GIVEN** a result with that prefix and an item with the `uri`
  `http://rknown.com/data/RKnownObject/cD4zW/Budget%20for%20R%26D`
- **WHEN** a signed-in member of the workspace opens
  `https://twill.example.com/w/aB3xY/resource?uri=http://rknown.com/data/RKnownObject/cD4zW/Budget%20for%20R%26D`
- **THEN** the item page shows that item

#### Scenario: Every kind of result with items
- **WHEN** the overview (compact or lean), the search, the item details or the strategy context returns at least one item over
  MCP
- **THEN** the result carries `itemLinkPrefix`

#### Scenario: Results without item URIs
- **WHEN** a tool over MCP returns an error, a date and time, a skill, a source document, or a search without hits
- **THEN** the result carries no `itemLinkPrefix`

### Requirement: No link prefix when no working link can be built
A result over MCP MUST NOT carry `itemLinkPrefix` when the connection names no workspace or the installation has no valid public
origin. The tool call SHALL otherwise return the same result as with a prefix. The origin MUST come from the configuration and
MUST NOT be taken from the request.

#### Scenario: Connection without a workspace
- **WHEN** an app calls `knowledge_base_get_items` over an MCP address without `workspace`
- **THEN** the items are returned and the result carries no `itemLinkPrefix`

#### Scenario: No public origin configured
- **GIVEN** an installation whose public origin is empty or invalid
- **WHEN** an app with a valid token calls `knowledge_base_get_items`
- **THEN** the items are returned and the result carries no `itemLinkPrefix`

#### Scenario: Forged host header
- **WHEN** a request to the MCP endpoint names a foreign host in its `Host` header
- **THEN** `itemLinkPrefix`, when present, starts with the configured public origin

### Requirement: The built-in assistant's results have no link prefix
Tool results and tool descriptions that the built-in chat assistant receives MUST NOT contain `itemLinkPrefix`. Its answers
SHALL keep linking items by their bare `uri`, which the web app opens beside the conversation.

#### Scenario: Same search in the chat
- **WHEN** the built-in chat assistant calls `knowledge_base_get_items` in the same workspace
- **THEN** neither the result nor the tool's description mentions `itemLinkPrefix`

### Requirement: External apps are told how to link items
When links can be built, the MCP description of every tool that returns items SHALL say that a link to an item is
`itemLinkPrefix` followed by the item's `uri`, that the `uri` is to be copied without decoding or encoding it, and that the bare
`uri` is not a working link. The shipped assistant skill for external apps SHALL say the same, and SHALL tell the app to name
items without a link when the result has no `itemLinkPrefix`.

#### Scenario: Tool list of a workspace connection
- **WHEN** an app connected to a workspace lists the tools
- **THEN** the descriptions of `knowledge_base_open_topics_overview`, `knowledge_base_get_items`,
  `knowledge_base_get_item_details` and, where offered, `knowledge_base_get_strategy_context` name `itemLinkPrefix`
- **AND** the descriptions of the other tools don't

#### Scenario: Tool list without a workspace
- **WHEN** an app lists the tools over an MCP address without `workspace`
- **THEN** no description names `itemLinkPrefix`

#### Scenario: Answer in an app with the skill
- **GIVEN** an app with the assistant skill and a result that carries `itemLinkPrefix`
- **WHEN** the app's answer mentions an item from that result
- **THEN** the item's name links to the prefix followed by its `uri`
