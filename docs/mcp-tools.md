# Agent tools and the MCP server

ContextTwill turns documents into a knowledge graph that both people and AI agents read. Agents reach the graph through a small set of tools. The same tools serve two kinds of agent: ContextTwill's own chat assistant, and any AI app connected over the Model Context Protocol (MCP), such as Claude, ChatGPT or Codex. This page describes the default tool set: what each tool is for, the retrieval workflow the tools are designed around, how the tool definitions follow a workspace's domain, and how the tools are exposed over MCP. For how the graph is built, see [Knowledge graph extraction pipeline](extraction-pipeline.md); for the domain configuration, see [Customization](customization.md); for how the design relates to other GraphRAG systems, see [ContextTwill and the GraphRAG state of the art](graphrag-comparison.md).

In short, retrieval is **agentic**: there is no fixed retrieve-then-generate step. The agent picks an **entry point** (semantic search, an overview of open items, or the strategic context), **traverses** the graph from item to item, and **drills down** to a source document when it needs the original wording. Tool results are **shaped for reasoning within a token budget**: one item view at three levels of detail, bounded lists that say what they left out, and provenance on every item. The **tool catalog is generated per workspace** from one set of tool definitions and the workspace's `customization.json`, so the tool schemas speak the domain's vocabulary. Writes go back through the extraction pipeline, so what an agent records and what people upload end up in one graph. An external app gets the tools from its connection and the assistant's instructions from a **client skill** that is installed in the app separately.

## Contents

- [At a glance](#at-a-glance)
- [One tool layer, two front doors](#one-tool-layer-two-front-doors)
- [A tool catalog generated per workspace](#a-tool-catalog-generated-per-workspace)
- [The retrieval workflow](#the-retrieval-workflow)
- [One item view, three levels of detail](#one-item-view-three-levels-of-detail)
- [Results that guide the next step](#results-that-guide-the-next-step)
- [Skills: workflows loaded on demand](#skills-workflows-loaded-on-demand)
- [Writing back](#writing-back)
- [Access over MCP](#access-over-mcp)
- [Known limitations](#known-limitations)
- [Code map](#code-map)

## At a glance

```mermaid
flowchart TD
    CA["Chat assistant<br/>ContextTwill calls the model"]
    EA["External AI app<br/>brings its own model"]
    MCP["MCP endpoint<br/>tools/list, tools/call"]
    subgraph TL ["Shared tool layer"]
        direction LR
        CAT["Tool catalog<br/>tool definitions + customization.json + skills"]
        EX["Tool execution"]
        IV["Item view<br/>lean, compact, full"]
        CAT --> EX --> IV
    end
    KG[("Knowledge graph")]
    DOCS[("Source documents")]
    PIPE["Extraction pipeline"]
    CA -->|"tool calls, in-process"| TL
    EA -->|"MCP, with the user's token"| MCP --> TL
    TL -->|"search, list, describe, neighbours"| KG
    TL -->|"original files"| DOCS
    TL -->|"knowledge_base_write"| PIPE --> KG
```

| Tool | Role in the workflow | Input | Returns |
|---|---|---|---|
| `knowledge_base_get_items` | Entry point: semantic search | Free text (a question, alternative wordings, even a whole document) and optional item types | Up to 40 matching items, best match first |
| `knowledge_base_open_topics_overview` | Entry point: the current state of work | Optional item types and a limit | Open items grouped by type, newest first, with per-type counts |
| `knowledge_base_get_strategy_context` | Entry point: long-term context. Offered only when the workspace declares strategic categories | Optional categories, level of detail, history switch | Strategic items by category, optionally with the work aligned or in conflict with them |
| `knowledge_base_get_item_details` | Traversal | Up to 100 item URIs | The full view of each item: change history, all sources, direct neighbours with URIs |
| `knowledge_base_get_document_text` | Drill-down to the source | The URI of a document item | The original document |
| `knowledge_base_write` | Write-back | A self-contained text and a name for it | Confirmation that extraction has started |
| `activate_skill` | Loads a workflow on demand. Offered only when the workspace has skills | A skill name | The skill's instructions |
| `get_current_datetime` | Grounds relative dates ("last week", "overdue") | None | Server and UTC time |
| `ask_user` | Asks the user a multiple-choice question. Chat assistant only | A prompt and options | Nothing: the turn ends and the user's choice arrives as the next message |

## One tool layer, two front doors

Tool definitions and tool implementations live in one shared layer. Two endpoints sit in front of it:

- **The chat assistant.** ContextTwill calls the model itself, executes the tools the model asks for, and streams the answer to the web app.
- **The MCP endpoint.** An external app brings its own model. It lists the tools and calls them over MCP, and ContextTwill only executes them.

Both build the same catalog for the same workspace and run the same code for each call. An answer from an external app therefore rests on the same data, the same permissions and the same result shapes as an answer from the built-in assistant (MCP results only add a [link prefix](#citations)), and a change to a tool description or a result shape reaches both at once.

| | Chat assistant | MCP |
|---|---|---|
| Who runs the model | ContextTwill, with the configured LLM provider | The connected app |
| Instructions to the model | The system prompt of the workspace's [Customization Bundle](glossary.md#customization-bundle), plus the tool descriptions | The tool descriptions, plus a client skill installed in the app (see [Instructions for the app](#instructions-for-the-app-the-client-skill)) |
| Tools offered | The workspace catalog, or a subset chosen per request | The workspace catalog without `ask_user` |
| Asking the user | `ask_user` ends the turn and the web app shows buttons | The app asks in its own way |
| Result encoding | A structured tool result for the model and a short status label for the UI | MCP content blocks (see [Result mapping](#result-mapping)) |

## A tool catalog generated per workspace

The tool definitions are not fixed text. They are written once, with placeholders, and filled in for each workspace from its `customization.json` and its skill files (see [Customization](customization.md)). This happens on every request, for the chat assistant and for MCP alike.

| From `customization.json` and the skill files | Into the tool catalog |
|---|---|
| Item type ids | The closed `enum` of every item-type parameter |
| Item types of kind `transactional` (work that opens and closes) | The default sections of the open-items overview |
| Plural display names of item types | The prose of the descriptions ("questions, tasks, problems, ...") |
| `companyName` | Whose knowledge base this is ("... that Brightfurrow is currently dealing with") |
| `kbKind` | Fixed wording: "the company knowledge graph" or "the personal knowledge graph" |
| Values of the `strategicCategory` property | Whether the strategy tool exists, and its category `enum` |
| Skill files and the audience of each AI task | Whether `activate_skill` exists, its skill-name `enum` and the skill list in its description |

The five bundles that come with ContextTwill produce five different catalogs from the same definitions:

| Bundle | Default overview sections | Strategy tool | Skills |
|---|---|---|---|
| `board` | question, task, problem, decision, proposal, risk | yes | 5 |
| `product-dev` | question, task, problem, decision, risk, project, feature, bug | yes | none |
| `personal` | goal, project, task, requirement, decision, question, risk, problem | no | none |
| `school` | case, action, finding, decision, question | no | 4 |
| `clinic-rules-compliance-2` | all nine item types (none is transactional) | no | 6 |

Three things follow from this:

- **The schema, not only a prompt, tells the agent what exists.** Item types are closed enums, so an agent in a board workspace is never offered `bug` as a type, and a skill that is not in the catalog cannot be activated even by a correctly guessed name.
- **A tool that would have nothing to return is absent.** A workspace without strategic categories has no strategy tool, and a workspace without skills has no `activate_skill`. The agent does not spend tokens on, or calls to, tools that cannot help.
- **One code path serves every domain.** Nothing in the tool layer knows what a "risk" or a "feature" is.

The customization is read again when a tool runs. The open and closed phases of the lifecycle property define what "open" means in the overview, boolean properties are returned as booleans, a boolean importance property (`needsBoard` in the `board` template) orders the overview, and the item types that carry `strategicCategory` are the ones the strategy tool reads.

A workspace whose customization is missing or invalid gets the bundled `board` defaults. The fallback is logged, not reported to the agent.

## The retrieval workflow

```mermaid
flowchart TD
    Q["Question or task"] --> E{"Entry point"}
    E -->|"a specific topic, person or project"| S["knowledge_base_get_items<br/>semantic search"]
    E -->|"what is open, the current situation,<br/>a plan or a report"| O["knowledge_base_open_topics_overview<br/>open items by type"]
    E -->|"mission, strategy, alignment"| ST["knowledge_base_get_strategy_context<br/>strategic items by category"]
    S --> D["knowledge_base_get_item_details<br/>history, sources, neighbours with URIs"]
    O --> D
    ST --> D
    O -->|"follow a related label"| S
    D -->|"follow a neighbour"| D
    D -->|"dead end: try other wording"| S
    D --> T["knowledge_base_get_document_text<br/>the original source"]
    D --> A["Answer with links to item URIs"]
    T --> A
```

The system prompts of the bundles that come with ContextTwill describe this as an **escalation ladder**: start with a list tool, escalate to item details when the list is not enough or a related item looks relevant, and read the source text last. The agent decides how far to go. A simple lookup ends after one search, and a meeting brief may take an overview, several batches of details and a few source documents.

### Entry points

**Semantic search (`knowledge_base_get_items`).** The input is free text: a question, a list of alternative wordings, or a whole document whose items should be found. The text is split into passages, each passage is embedded and searched separately, and the result lists are fused by rank (Reciprocal Rank Fusion), so that items found by more passages and ranked higher come first. Query expansion is left to the agent and costs one call: the tool description asks for alternative wordings and broader terms in the same text. The search matches item labels and notes by meaning, across wordings and languages. It can be narrowed to item types and returns up to 40 items. Only deleted items are left out, so closed items stay searchable, and this is how an agent finds history. When the matching text is not the item's label, the item carries it as `matchedText`, which helps tell near-duplicates apart.

**Open-items overview (`knowledge_base_open_topics_overview`).** This tool answers "what is going on right now" without a query. It lists the open items of each requested type: those whose lifecycle status is in the open phase, and those with no status recorded. Items are taken round-robin across the types, newest first, so that 17 open decisions are not crowded out by 225 open tasks. For each type the result reports how many open items exist, how many were returned and how many were omitted. The default is 100 items in the compact view. Up to 500 can be requested, and a result above 100 switches to the lean view (see [One item view, three levels of detail](#one-item-view-three-levels-of-detail)).

**Strategy context (`knowledge_base_get_strategy_context`).** In workspaces that declare strategic categories (in the bundled templates: mission, vision, objective, success criterion, non-goal and background information), this tool returns the strategic items by category with their status, validity period, provenance (stated in a document or inferred) and confidence. At the highest level of detail each strategic item also lists the work items that are aligned with it, conflict with it or threaten it. By default only the currently valid strategy is returned and background information is left out. A switch adds superseded and retired items, so the agent can describe how the strategy changed over time.

### Traversal

`knowledge_base_get_item_details` takes a batch of up to 100 item URIs and returns the full view of each: the change history, every source document, and the direct neighbours with their URIs. Each call is one hop in the graph, and the agent chooses which neighbours are worth the next hop. The two list tools return neighbours as labels only. To follow one, the agent searches for the label, or asks for the details of the parent item to get the neighbours' URIs.

### Drill-down to the source

Every document is itself an item in the graph. When the items extracted from a document are not enough, `knowledge_base_get_document_text` returns the original file. The chat assistant passes it to the model as a document. Over MCP it arrives as an embedded resource. A document item that carries a file is marked `document.fullTextAvailable` in the item view. A document that is only mentioned in another text is also an item, but has no file.

### Citations

Every item in every result carries its URI. The bundled system prompts tell the agent to link each statement to the items it rests on, and the web app opens the item beside the conversation when the user follows such a link. Together with the source documents listed on each item, an answer can be traced back to the files it came from.

An external app can't open a bare URI. Results with items over MCP therefore carry `itemLinkPrefix`, the address of the workspace's item page up to the URI. The app puts the prefix in front of an item's URI and gets a link that opens the item in the web app, for users who have access to the workspace. The MCP endpoint adds a sentence about this to the descriptions of the tools that return items. The prefix is left out when the connection names no workspace or the installation has no valid public origin.

## One item view, three levels of detail

All three retrieval tools return items in one shape, so an agent learns it once. The level of detail depends on how many items a call returns.

| | Lean | Compact | Full |
|---|---|---|---|
| Used by | Overview above 100 items | Search; overview up to 100 items | Item details |
| `uri`, `type`, `label`, `status` | yes | yes | yes, plus `aliases` |
| `itemDate`, `dueDate`, `refersToTime` | yes | yes | yes |
| Domain properties, importance flag | no | yes | yes |
| `summary` | no | yes | yes |
| Change history | no | `latestChange` | `changes`, up to 10 |
| `sources` | no | 3 newest, and a count of the rest | all, with document URIs |
| `related` | no | labels, up to 8 per item, and a count of the rest | labels and URIs, up to 40 per item, and a count of the rest |
| `tags` | no | no | yes |

A compact item looks like this (the data is made up):

```json
{
  "uri": "http://rknown.com/data/RKnownObject/cD4zW/Move%20the%20archive%20to%20the%20new%20building",
  "type": "task",
  "label": "Move the archive to the new building",
  "status": "active",
  "itemDate": "2026-06-30",
  "summary": "The archive moves to the new building in July ...",
  "latestChange": {
    "date": "2026-06-30",
    "kind": "statusChange",
    "text": "The movers are booked for 21 July.",
    "source": "2026-06-30_team-meeting.pdf"
  },
  "sources": [{ "name": "2026-06-30_team-meeting.pdf", "date": "2026-06-30" }],
  "related": {
    "event": ["Opening of the new building"],
    "entity": ["Example Movers"]
  }
}
```

The rules behind the view:

- **State first, then history.** `status` and `summary` are the item's current state. `latestChange` and `changes` say what changed and why. They come from the status-change reasons and the summary diffs that the extraction pipeline stores each time a new document updates an item (steps 3.5 and 3.6 of the [extraction pipeline](extraction-pipeline.md)).
- **Provenance on every item.** `sources` names the documents behind the item with their dates, and every change entry names its document.
- **Only two kinds of dates.** `itemDate` is when something happened, with honest precision (`2025-06-11`, `2025-06`, `2025-Q2`, `2025`). Document dates on sources and changes are when something was reported. Timestamps of the knowledge base itself are never shown, because a model reads any date as "when it happened". See [Entity dates](contracts/entity-dates.md).
- **Direct neighbours, grouped by item type.** Only items connected by an edge are listed, in relevance order. Two-hop neighbours and items that merely share a document are left out as noise. Source documents appear under `sources`, not under `related`.
- **Labels where many items are listed, URIs where few are.** URIs are long, and repeating one for every neighbour of a hundred items would make a list result much larger. The list tools therefore return labels, and the details tool returns URIs.
- **Every cap has a counter.** `moreRelated`, `moreSources`, the per-type `omitted` count and `notFound` tell the agent what it did not see.
- **Values as stored.** Domain properties such as a priority or a strategic category pass through unchanged.

The field-by-field reference is in [Assistant tool results](contracts/assistant-tool-results.md).

## Results that guide the next step

Each result is wrapped in an envelope that describes itself: its `type`, the `scope` it covers, the `ordering` of its items, `counts`, and, when they apply, `truncated`, `warnings` and `nextStep`.

- **No paging, and no pretending.** A truncated overview says how many items of each type it left out and what to do about it: narrow the call to one type, or search for the topic. It never suggests a next page, because there is none.
- **Scan, then read.** When a task needs the complete register of open items, the agent asks for up to 500 and gets lean items. `nextStep` then points to the details tool for the items that matter.
- **An error is not an empty result.** A failed search or listing is returned as an error and marked as one over MCP. An empty list would tell the agent that the knowledge base holds nothing on the question.
- **Partial results say so.** If the neighbours of some items could not be fetched, the items are still returned, with a warning that a missing `related` list does not mean the item has no neighbours.

This guidance travels inside tool descriptions and results because that is the only text ContextTwill controls for every agent. An external app over MCP does not get ContextTwill's system prompt from the connection. It follows the same instructions only when a client skill is installed in it (see [Instructions for the app](#instructions-for-the-app-the-client-skill)).

## Skills: workflows loaded on demand

A skill is a written workflow for a recurring deliverable: a meeting brief, a risk analysis, a compliance check. Skills belong to a Customization Bundle, next to its `customization.json` and its extraction prompts. The description of the `activate_skill` tool lists each skill's name with a sentence on when to use it, and the tool accepts only those names. The workflow text itself is returned when the agent activates the skill. This is progressive disclosure: every request carries one line per skill, and only the skill in use costs its full length.

Which skills an agent sees is decided in `customization.json`. Each AI task names its audience: the user (a one-click suggestion in the chat), the agent (a skill), or both. The audience decides what is offered, not what is permitted; every tool call is still authorized on its own. See [Customization](customization.md#7-assistant-tasks-aitasks) and [Assistant skill catalog](contracts/assistant-skill-catalog.md).

Skills are part of the catalog, so an external app over MCP gets the same workflows as the built-in assistant. They are not the app's own skills: the app sees one tool, and a workflow's text arrives as that tool's result. The skill that an external app installs to get the assistant's standing instructions is a different thing, described under [Instructions for the app](#instructions-for-the-app-the-client-skill).

## Writing back

An agent cannot edit the graph. Its only write is `knowledge_base_write`, which submits a **document**. The document is stored in the workspace and goes through the same [extraction pipeline](extraction-pipeline.md) as an uploaded file. Entity resolution attaches what the document says to existing items, the status step moves their lifecycle, and the summary step records what changed. The new information becomes searchable a few minutes later, with the written document as its source.

This has three consequences:

- **One graph, one provenance model.** What an agent records is not kept in a separate memory. It is a document like any other, and the items it touches list it among their sources.
- **Corrections are documents too.** To close, correct or delete an item, the agent writes a document saying so. The item's history keeps both the old state and the reason for the change.
- **The document must stand alone.** The tool description asks for a decontextualized text: a title line, full names in place of pronouns, absolute dates, complete sentences. Extraction reads the document later, without the conversation.

The tool writes as soon as it is called. Whether to ask the user first is the agent's judgement, and the tool description says how to make it. A clear, explicit request to save something can be written right away and reported back. When a request is vague, or when the user only states a new fact in passing (a decision, a changed deadline, a new owner), the agent says what it would record and asks first. Questions, opinions and anything the agent has just read from the knowledge base are not written, which prevents write-back loops. How cautious an agent is beyond that comes from its instructions: the system prompts of the bundles and the client skill ask it to show the final text and get a yes before a write. In the chat assistant that question is an `ask_user` call shown as buttons, and the web app itself never writes to the knowledge base.

## Access over MCP

### Connection and scope

The MCP endpoint offers tools only, over the Streamable HTTP transport. It does not offer MCP resources or prompts.

**One connection belongs to one workspace.** The workspace id is part of the endpoint address. The catalog is built for that workspace, and every call is limited to that workspace's knowledge graph. An app that should work with two workspaces connects twice. Without a workspace id the connection falls back to the user's own scope and the default `board` vocabulary, so the address should always carry one. The README's [MCP server](../README.md#mcp-server) section says how to add the endpoint to an app.

### Authorization

```mermaid
sequenceDiagram
    participant App as AI app (MCP client)
    participant MCP as MCP endpoint
    participant Auth as Authorization server
    participant User as User's browser
    App->>MCP: First request, no token
    MCP-->>App: 401, with the address of the authorization metadata
    App->>Auth: Read metadata, register as a client
    App->>User: Open the authorization request (PKCE challenge)
    User->>Auth: Sign in, approve, choose how long access lasts
    Auth-->>App: Authorization code
    App->>Auth: Exchange the code (PKCE verifier)
    Auth-->>App: Bearer token
    App->>MCP: List tools (token, workspace)
    MCP-->>App: Tool catalog of that workspace
    App->>MCP: Call a tool
    MCP-->>App: Result
```

An app obtains access through the OAuth authorization code flow with PKCE. It discovers the authorization server from the endpoint's `401` response and registers itself dynamically, so no client needs to be configured in advance. The user signs in to ContextTwill in a browser, sees which app is asking, and chooses how long access lasts, from one hour to 30 days.

The token that the app receives is a time-limited token of that user. This keeps the permission model simple:

- **The agent can do what the user can do.** Every search and lookup runs with the user's workspace and folder permissions. A team member who cannot open a folder does not get its items through an agent either.
- **There are no OAuth scopes.** A connection can read and write within the user's permissions, and the consent page says so.
- **There are no refresh tokens.** When the token expires, the app asks the user again.
- **The token is checked on every request,** also when an MCP session already exists.

### Result mapping

| Tool result | Chat assistant | MCP |
|---|---|---|
| Structured data (search, overview, details, strategy) | A JSON object in the tool result | A text block with the JSON, and the same object as structured content. With items, it also has `itemLinkPrefix` (see [Citations](#citations)) |
| Text (a skill's instructions) | Text | A text block |
| A source document | A document passed to the model | An embedded resource with the file's media type |
| An error | A JSON object with `error` | The same, flagged as an error |

### Instructions for the app: the client skill

The built-in assistant is framed by the bundle's system prompt: how to read statuses and dates, how to ground answers in the knowledge base, how to climb the escalation ladder, how to handle duplicates and conflicts, how to prepare a write. An external app has its own system prompt, and a connection does not change it. ContextTwill's endpoint delivers tools and nothing else: no instructions, and no skills that the app would load by itself.

From the connection alone an app gets two things:

- The tool descriptions say what each result contains and how to follow it up, and the results carry `nextStep` and `warnings`.
- Workspace skills are available through `activate_skill`. They are workflows for single deliverables, not the assistant's standing instructions.

The standing instructions reach the app in a separate step, as a **client skill**: a skill file with the content of the bundle's system prompt. It is installed in the app, and the app loads it whenever a conversation uses the knowledge-base tools. This is the intended way to give an external app the behaviour of the built-in assistant, because the widely used apps take standing instructions from what is installed in them, not from a connection. Connecting an app therefore has two steps: add the connection, then install the skill. For a coding agent the skill is copied into the agent's skills folder, which an agent that sets up the connection can do by itself. In a chat app the user uploads the skill in the app's settings, which is a manual step.

The repository ships one client skill, `twill-assistant-tools`, written for the `personal` bundle. A workspace of another type needs its own, written from that bundle's system prompt. The `personal` skill shows how little has to change:

- **A name and a description are added.** The description is what makes the app load the skill: at the start of any conversation that uses the knowledge-base tools, and for the kinds of question the workspace answers.
- **An opening sentence** says that the text stands in for the system prompt and holds for the whole conversation.
- **Placeholders are written out.** ContextTwill fills in the name of the organization or person for the built-in assistant. The skill names it or rewords the sentence.
- **`ask_user` becomes a question in plain text,** with a short numbered list when the user has to choose. `ask_user` is not offered over MCP, because the question would have to be shown by the client. An app that has its own way of asking the user can use that.
- **Rules that only the web app can honour are left out,** such as the layout of an answer.
- **Item links are built from `itemLinkPrefix`.** The web app opens a bare item URI beside the conversation. Other apps can't, so the skill says how to link to the item's page instead.
- **Rules for what only an external app has are added.** An app may remember the user from other conversations, so the skill says that the knowledge base stays the source of truth.

Everything else is carried over as it is. A client skill belongs to a workspace type, not to a connection. An app that is connected to workspaces of different types needs one skill per type, each with its own name and a description that says which knowledge base it is for.

MCP has two ways of its own for a server to pass guidance to an app. ContextTwill uses neither today:

- **Server instructions.** A server can return a short text when an app connects, and the app may add it to its system prompt. It is a hint of limited length, and the protocol leaves it to the app whether the model sees it. ContextTwill's endpoint sends none.
- **Skills served over MCP.** An extension to the protocol lets a server offer skills that the app lists and loads like the skills installed in it. As of December 2026 the extension is new, and only some apps support it. ContextTwill's endpoint does not implement it.

So for now the separately installed client skill is how the assistant's instructions get into an app.

### A dedicated agent for a shared workspace

A personal knowledge base is used by one person, in the app that person uses for everything else. The client skill is enough there. For a workspace shared by a team or an organization, the recommended setup is a **dedicated agent**: an agent whose standing instructions are the bundle's instructions and whose tools are the connection to that one workspace. People ask it directly, or another agent consults it whenever its work needs the knowledge base. The built-in chat assistant is such an agent inside ContextTwill. A dedicated agent is the same arrangement in the team's own tools.

It has four advantages over a skill in a general-purpose app:

- **The instructions always apply.** A skill is loaded when the model judges it relevant, next to everything else the app can do. In a dedicated agent the same text frames every answer.
- **Instructions and connection stay together.** A connection belongs to one workspace and a client skill to one workspace type, and nothing in a general-purpose app ties the two to each other. One agent per workspace does.
- **It is set up once.** One person prepares the agent and shares it. The others do not each install a skill by hand.
- **The work that consults it stays small.** A list of several hundred open items stays with the dedicated agent, and the agent that asked gets the answer.

What the agent is depends on the app. In a chat app it is a project or a custom assistant that holds the instructions and the connection, and people talk to it directly. In an agent harness it is a sub-agent with its own instructions and tools, and the main agent hands knowledge-base questions to it. It can also be an agent that runs on its own and is called by people and by other agents.

When one agent consults another, four things need care:

- **Provenance.** The dedicated agent returns item URIs and source documents with its answer, and the consulting agent passes them on. Otherwise the trace back to the documents is lost at the hand-over.
- **Writes.** The consulted agent does not see the conversation with the user and usually cannot ask the user anything. The consulting agent settles the wording and the user's consent first, then hands over the final document (see [Writing back](#writing-back)).
- **Permissions.** A connection carries the permissions of the user who authorized it. An agent that runs under one account answers everyone who consults it with that account's access.
- **Cost.** A consulted question takes more model calls and more time than a direct tool call. For quick lookups by one person, the direct connection with the client skill is the simpler choice.

## Known limitations

- **Multi-hop retrieval is the agent's work.** Each call moves one hop over direct relationships. There is no graph query language and no path query, so the cost of a multi-hop question is paid in tool calls and tokens.
- **Relationships come without names.** Neighbours are grouped by item type. How two items relate is said in their summaries, not on the edge.
- **No paging.** Search returns at most 40 items and the overview at most 500. Beyond that the agent narrows the request or searches.
- **Search is by meaning only.** Agents have no keyword search, and lexical and vector results are not fused, so there is no exact-match guarantee for an identifier or a rare name.
- **Residual duplicates reach the agent.** Entity resolution does not catch every duplicate. The system prompts tell the agent to merge near-duplicate items in its answer.
- **Behaviour over MCP depends on the app and on a separate step.** The endpoint delivers no instructions and no skills, so the assistant's instructions reach an app only through a client skill installed in it. The repository ships that skill for the `personal` bundle only. For another type it has to be written from the system prompt (see [Instructions for the app](#instructions-for-the-app-the-client-skill)).
- **Confirmation before a write is the agent's judgement, not a server rule.** The tool writes whenever it is called (see [Writing back](#writing-back)), so how carefully an agent confirms depends on its model and its instructions.
- **A connection carries all of the user's permissions.** There is no read-only connection and no per-tool permission.
- **Writes are slow and cannot be undone by a tool.** A written document is searchable after a few minutes, so an agent cannot read back what it just wrote. A wrong write is corrected by another document.
- **Guidance lives in three places.** Tool descriptions, the bundles' system prompts and the client skill describe the same result fields and are kept in step by hand. Each further client skill is one more copy.
- **The strategy tool is tied to a property id.** It exists when the workspace declares a property named `strategicCategory`, not through a role in the customization schema.

## Code map

The sections above describe the system; this table is the only place that points into the implementation. Paths without a directory are in `twill-apache/scripts/llm-api/tools/`.

| Concern | Location |
|---|---|
| Tool definitions with placeholders | `tool-defs.template.json` |
| Expansion per workspace | `tool_defs_builder.php`, `twill-apache/scripts/workspace_customization.php` |
| Tool execution and result envelopes | `tool-service.php` |
| Item view | `kb-item-view.php` |
| Calls to the backend (search, listing, describe, neighbours, strategy context) | `twill-apache/scripts/cm_backend_client.php` |
| Skill catalog | `skill_catalog.php` |
| Skill files and system prompts | `customizations/<typeId>/skills/` (bundled with ContextTwill), `data/customizations/<typeId>/skills/` (in an installation) |
| MCP endpoint and result mapping | `mcp.php` |
| Chat assistant endpoint | `aws-claude-tools.php` |
| OAuth authorization server and consent page | `twill-apache/scripts/oauth/`, `twill-apache/frontend/src/routes/(auth)/oauth/` |
| Write-back into the extraction pipeline | `twill-apache/scripts/docmap-api/document_mapper.php` |
| Semantic search | `twill-ml/api.py` (`GetSimilarResources`) |
| Client skill (for the `personal` bundle), and how to connect an app and install the skill | `skills/twill-assistant-tools/`, `.agents/skills/twill-connect-apps/` |
| Specifications | `openspec/specs/`: `assistant-tool-results`, `assistant-skill-catalog`, `assistant-system-prompt`, `knowledge-base-framing`, `mcp-oauth`, `mcp-oauth-consent-page`, `extraction-similar-resources` |
| Contracts | `docs/contracts/assistant-tool-results.md`, `docs/contracts/assistant-skill-catalog.md`, `docs/contracts/llm-chat-streaming-protocol.md`, `twill-test/contracts/php-endpoints.yaml` |
