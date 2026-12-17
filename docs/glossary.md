# Twill glossary

The terms used for Twill's roles, entities and data, in code, specs and documentation. Use these terms. [Other names for these terms](#other-names-for-these-terms) lists the ones you may meet in the API, in graph data and in older files.

## Actors and Roles

### User

A user is an abstract entity representing any person using the system in any role. A user registers or signs in to the system and has a personal workspace. Users are typically assigned a specific role within the system or project.

### Workspace Owner

A workspace owner is the user who owns a workspace for a company, organization, or division. This user is the primary person responsible for the workspace, which is intended for other users from the same organization.

The workspace owner has access to all content stored in the workspace. They can add users to the workspace, remove users from it, and assign any workspace roles. Only the workspace owner can rename the workspace, delete it, or transfer its ownership to another user.

### Workspace Admin

A workspace admin is a special user role assigned within a specific workspace. A workspace admin has almost all permissions of the workspace owner: they can access all data and manage all users in the workspace. They can't change the workspace owner's role or permissions, and they can't rename, delete or transfer the workspace.

A workspace admin can be created or removed only by another workspace admin or by the workspace owner.

Workspace admins and the workspace owner can edit and delete any graph in the workspace. They can also create and manage folders, teams, and all team members in the workspace.

### Workspace Member

A workspace member is a regular user assigned to a workspace. A workspace member can add their own data to the workspace. They can also be part of a team that has access to specific folders. Within those folders, the user can read all data, and may be able to modify it depending on the team's permissions.

Every workspace member is always a member of the `Everyone` team.

A workspace member can be added to a workspace by the workspace owner, a workspace admin, or a team editor. They can also add a whole email domain (`*@example.com`) to a team: everyone with an account at that domain is then a member.

### Team Member

A team member is a workspace member who belongs to a team as a regular member. If the team is assigned to a folder, the team member can read or modify all data in that folder, depending on the team's permissions.

A team member can be added to or removed from a team by the workspace owner, a workspace admin, or a team editor.

A team member is always also a workspace member. A user who is removed from a team stays in the `Everyone` team, and so stays a workspace member, until they are removed from `Everyone` as well.

### Team Editor

A team editor is usually a regular workspace member assigned to a team in a specific workspace with the `editor` role. This role allows the user to add workspace members to the team and remove them from it. A team editor can also add entirely new users to the workspace or remove users from the workspace completely if they remove them from the `Everyone` team.

The workspace owner, a workspace admin, or a team editor can assign or remove the `team editor` role for any team member in that team.

### Graph Owner

A graph owner is the user who created a graph. The graph owner can modify any data inside the graph, edit the graph metadata, and delete the graph.

### Graph Viewer

A graph viewer is a user explicitly assigned to a graph with the `viewer` role. A graph viewer can only read data from the graph and cannot modify it.

All team members automatically become graph viewers when they belong to a team that has access to the folder containing the graph, unless the team also has the `CAN_ADD` permission on that folder. If link sharing is turned on for a graph, any signed-in user who opens its link is also a graph viewer.

### Graph Content Editor

A graph content editor is a user who can edit the content of a graph. It means that the user can modify the RDF content of the graph (nodes, notes, relationships). The graph content editor can also add/remove attachments to/from the graph and can create/update/remove [graph chats](#graph-chat). A graph content editor cannot delete the graph or change metadata of the graph.

Any user can become a graph content editor if they are assigned to the graph with the `editor` role. This assignment can be performed by any graph metadata editor. All graph metadata editors (graph owner, workspace owner, and workspace admins) are also graph content editors. Team members also automatically become graph content editors when they belong to a team that has access to the folder containing the graph, provided that the team has the `CAN_ADD` permission on that folder.

### Graph Metadata Editor

Graph metadata editors are users who can edit the metadata and content of a graph. A graph metadata editor is the graph owner, the workspace owner, and the workspace admins if the graph belongs to a workspace. A graph metadata editor can update any content of the graph, including the graph metadata, and can also delete the graph.

### Graph Metadata

Properties of the graph, editable by `POST /api/graphs/{graphId}`: name, comment (description), link sharing and "viewers" (explicit view/edit access for specific users to the graph).

### Agent

An agent is an entity that is not a user and is not backed by a physical person. In Twill, an agent usually means an assistant backed by a large language model. It can be Twill's own chat assistant or an app connected over MCP. The system passes data to the agent, and the agent either extracts graphs from that data or answers user questions using context provided from the workspace knowledge graph.

An agent typically has access to tools. Depending on the user's request, it can run those tools to retrieve data or perform actions on behalf of the user.

## Entities

### OpenAPI Specification

The machine-readable API contract used by implementers and agents. Twill keeps separate OpenAPI files for separate backend surfaces: [openapi.yaml](../twill-test/contracts/openapi.yaml) specifies the Scala/Pekko backend routes under `/api/`, while [php-endpoints.yaml](../twill-test/contracts/php-endpoints.yaml) specifies the PHP middleware routes under `/scripts/`.

### Instance

An instance is one running installation of Twill, with its own services, databases and files. Instances share no data.

One instance can hold any number of [workspaces](#workspace).

### Workspace

A workspace is the working environment for a company, board, or division. A company is not limited to a single workspace: any number of workspaces can exist within one [instance](#instance). A workspace can also hold [one person's knowledge](#knowledge-base-kind).

The user who creates a workspace becomes its workspace owner. Workspace admins, workspace members, and other roles defined in [Actors and Roles](#actors-and-roles) can then be added to the workspace.

A workspace is an isolated space where users add data and where the workspace knowledge graph is built. Within a selected workspace, information can be retrieved only from data stored in that workspace.

The knowledge graph inside a workspace is composed of graphs assigned to that workspace. A graph can be assigned to exactly one workspace, so data from one graph cannot belong to multiple workspaces.

A workspace consists of graphs, teams, folders, members, admins, and metadata such as settings.

### User Workspace

A user workspace is a special workspace that belongs to exactly one user. Every user in the system has their own user workspace. Every graph created by a user automatically becomes part of that user's user workspace. In other words, every graph always belongs to the user workspace of its graph owner, although it does not necessarily have to be assigned to a shared workspace. This allows users to build their own knowledge graph inside their personal user workspace.

A user workspace can contain data from multiple workspaces if that data was created by the user.

Folders, teams, and additional users cannot be assigned to a user workspace. Only the user who owns the user workspace can access it.

### Knowledge Graph (KG)

In Twill, a knowledge graph is a set of graphs that together form a coherent knowledge base for a workspace. The knowledge graph itself does not exist as a separate object in Twill. It is an abstract view over all data stored in the workspace. Data is stored as graphs, but those graphs can be connected to each other through URI nodes. These connections make it possible to treat the set of graphs as one large knowledge graph.

Views of the knowledge graph can be controlled through scopes, described below. For example, it is possible to view the knowledge graph for a workspace, for a user workspace, or for a specific folder within a workspace.

Data and views can be retrieved from the knowledge graph using filters and scopes. For example, the system can retrieve the description of a node across all graphs in the KG; find related or neighboring nodes; and search for nodes by name or by vector similarity based on user queries.

### Knowledge Base (KB)

The user-facing name for the knowledge graph of a workspace. In the frontend, the aggregated content of all graphs the user can access in the current workspace is presented to the user as the workspace knowledge base. Technically, it is the workspace scope of the knowledge graph described above. Agents read it with the `knowledge_base_*` tools.

### Graph

A graph is the core data structure in the Twill project. It can be understood as a labeled directed graph composed of nodes, relationships between nodes, attachments, chats, and metadata.

A graph is usually created by extracting information from a document or text. The extracted content becomes a labeled directed graph, and the source document is attached to it.

A graph generally has an ID, URI, name, description, and graph owner. It can be assigned to exactly one workspace and can belong to any number of folders in that workspace. A graph can have explicitly defined graph viewers and graph editors. It also contains metadata, meaning structured information about the graph, including graph-specific settings.

### Node

A node is an element in a graph with a unique URI identifier, name, type, metadata, and any number of notes, tags, and statuses.

A node represents an entity, piece of information, note, fact, topic, or similar concept, as defined by its type. It is a data item that carries relevant information or names something necessary for understanding the context of a company's documents and processes.

Nodes within a graph can be connected by relationships.

Nodes can also be connected across graphs. This means it is valid for different graphs to contain a node with the same URI identifier.

### Relationship

A relationship is a directed edge from node A to node B. A relationship can have a name, for example: `Bill Gates` -> `is the founder of` -> `Microsoft`.

### Item Type

A node must always have exactly one type, which defines its semantic category within data related to the company. "Node Type" is the equivalent term at the graph/node level — the item type of a KB item is the type of its node(s).

Examples of item types include `topic`, `task`, `entity`, `event`, `fact`, `problem`, `decision`, `claim`, `proposal`, `risk`, and `goal`.

In the domain metamodel the item type is the customizable class `ItemType` (alias `STag`). The backend identifies an item type by its `stag` value — the same value used as the `stag` query parameter on `/api/resources/fulltext` and stored as the item type token. An item type is either *transactional* (a work item with an open/closed lifecycle) or *structural knowledge* (the persistent knowledge backbone). Item types are defined per workspace in the [Customization File](#customization-file).

### Node Property

The metamodel term (alias of Node Status) for a typed item property (formerly Structured Property): a name equal to the backend status group, a datatype (`enum`, `array`, `timestamp`, `number`, `boolean`, `string`), and — for enumerations — a list of allowed values. A node property may carry a *role* that marks it as a special property: `lifecycle` (the lifecycle status), `importance` (a priority/escalation signal — a domain may have several), `summary`, or `dateTime` (a date/time-valued property, e.g. `itemDate`, `refersToTime`, `dueDate` — a domain may have several); `lifecycle` and `importance` correspond to the metamodel subtypes `LifecycleProperty` and `ImportanceProperty`. The role vocabulary is the `role` enum in [customization.schema.json](../twill-apache/lifecycle/customization.schema.json). The reused, predefined "core-domain" node properties are `Status` (the lifecycle state, whose values are partitioned into open and closed), `Summary`, [Item Date](#item-date), [Item Entered KB](#item-entered-kb), and `Refers to time`. Node properties are defined per item type in the [Customization File](#customization-file).

If a node with the same URI appears in multiple graphs and has a different property value in each graph, the latest value is used for the aggregated KB item. The backend does this.

### Node Note

A text record attached to a node (formerly Text Property). A node can have multiple notes, each can have a URI specifying its type. In terms of metamodel, there are internal notes and notes visible to the user (in metamodel represented with the `visible` flag: `visible: true` node notes are shown to the user; `visible: false` ones are system-only (e.g. extraction notes) and are not displayed.)

### Node Summary

A node summary is a special type of property containing an AI-generated summary of all notes for a given item identified by the node URI. When retrieving an item description, the latest node summary is always returned. Each update of a node summary also records what changed about the item in the real world since the previous summary: new events, changed facts, a changed state. It does not describe how the wording of the summary changed.

### Item Date

The core-domain [Node Property](#node-property) `itemDate` (role `dateTime`, datatype `string`): the item's own date — when the decision was made, the event happened, the rule was introduced. It is the date shown to the user for a [KB Item](#kb-item-or-just-item).

Its value is *precision-honest*: a string in exactly one of `YYYY-MM-DD`, `YYYY-MM`, `YYYY-Qn` (n = 1..4), or `YYYY`, so a vague extracted date is never rendered as a fake exact one. It carries provenance recording where the date came from (extracted from the document text, the confirmed document date, the upload prefill, or a user correction).

Item date replaces the retired term *Time of origin* and is a different kind of time from `Refers to time`, which is the period the item's *content* is about. It must not be used to order items — that is the job of the derived internal sort key `dc:created` (`createdAt`), which is never displayed.

Derivation, comparison, and provenance rules are specified in [contracts/entity-dates.md](contracts/entity-dates.md).

### Item Entered KB

The core-domain [Node Property](#node-property) `itemEnteredKB` (role `dateTime`, datatype `string`, always `YYYY-MM-DD`): the day the item first entered the knowledge base. It is written once, when the item's node is first created, and never updated — so it stays the first-entry date regardless of how many further documents mention the item.

Distinct from [Item Date](#item-date) (when the item itself is from) and from `lastModified` (when the KB last touched it). See [contracts/entity-dates.md](contracts/entity-dates.md).

### Node Tag

A node can have any number of tags. Tags are short labels representing a category or class of the node. Unlike the item type, a node can have multiple tags. For example, a node named `Bill Gates` can have tags such as `Person`, `Businessman`, and `Founder`.

Tags can have assigned colors to make navigation in a graph easier.

### Graph Note

Like a node note, a graph itself can have its own ordered list of notes. These notes are not attached to a node but to the whole graph. Graph notes have the same properties as node notes.

### Graph Attachment

A graph can have any number of attachments. Attachments are files, typically `.pdf`, `.docx`, or `.jpg`. Node notes can contain links to these attachments.

An attachment is always bound to a graph. If the graph is deleted, its attachments are deleted as well.

### Graph Chat

A graph can have chat sessions containing communication between a user and an agent. Each chat is always bound to exactly one graph. The agent primarily accesses data from that graph, but it can also retrieve other data from the knowledge graph. The agent also has access to the graph's attachments.

All communication between the user and the agent is stored, and the chat history is assigned to the graph.

If the graph is deleted, all graph chats are deleted as well.

### Chat Graph

The graph in which a particular chat is stored (see above). An empty graph might be created just for the purpose of storing chat sessions in it.

### Graph Tag

A graph can have any number of tags that can later be used to search for graphs.

### Team

Any number of teams can be created, named, and deleted within a workspace. A team can be created only by the workspace owner or a workspace admin. Any number of users can be added to a team, using their email addresses. If a user is added to any team, they automatically become both a team member and a workspace member.

Within a team, a user can have either the `Team member` role or the `Team editor` role. A team editor can add members to the team and remove members from it. The workspace owner and workspace admins can manage the members of every team.

Teams can be assigned to folders. Team members then gain access to those folders based on the folder permission.

When a workspace is created, the system automatically creates an `Everyone` team, which cannot be renamed or deleted. If a user is added to any team, they are automatically added to the `Everyone` team as well. If a user is removed from the `Everyone` team, they are automatically removed from all other teams in the workspace and are no longer a workspace member.

### Folder

Folders can be created in a workspace with arbitrary names and organized into a tree structure. Graphs can then be stored in folders. A folder can be created, edited, or deleted only by the workspace owner or a workspace admin.

A single graph can belong to multiple folders. Deleting a folder does not delete the graphs inside it, and its subfolders move to the top level.

A team can be assigned to a folder with a folder permission. A folder is visible to a user only if the user is the workspace owner, a workspace admin, or a member of a team assigned to that folder with at least the `CAN_READ` permission. These users automatically have access to all graphs in the folder.

### Folder Permission

If a team is assigned to a folder, which can be done only by the workspace owner or a workspace admin, the team can receive the following permissions:

* `CAN_READ`: Assigned automatically whenever a team is assigned to a folder. All users in the team can read all graphs in the folder. They cannot automatically edit those graphs, add new graphs to the folder, or remove graphs from the folder.
* `CAN_ADD`: All users in the team can add any graph of the workspace that they can access to the folder. They can also edit the content of all graphs in the folder, but they cannot delete them.
* `CAN_REMOVE`: All users in the team can remove graphs from the folder, including graphs they do not own. Removing a graph from a folder does not delete the graph.

A graph owner can always remove their own graph from a folder they can read.

### KB Item (or just "item")

A KB item is anything the KB talks about and is represented by a node in one or more graphs. E.g., a KB item can be a decision, goal, document, task, fact, etc. Each KB item is identified by the same URI as the nodes representing it. KB item is an aggregation of information from all these nodes in all graphs. An item contains node names, since the same URI can have different names across graphs; all notes from all graphs, deduplicated by note content; all properties (if one property has multiple values in different graphs, the latest value is taken); all tags merged into a single set; and merged metadata, such as the latest `last modified` value and the earliest `created at` value.

An item can also be a graph. Because a graph has a URI identifier, it is considered an item, and requesting its description should return its name and an aggregated description based on all graph notes.

Mostly, `Node` and `Item` can be considered synonyms. The difference is important only when dealing with the mechanism of aggregating multiple separate graphs into one knowledge graph, where one item can be represented by multiple nodes in different graphs.

What the assistant's retrieval tools return for an item is specified in [contracts/assistant-tool-results.md](contracts/assistant-tool-results.md).

### Related Item

A related item is an item in the knowledge graph when its node is connected to another item's node or is in the same graph. Consider item I1 with node A and item I2 with node B. The following relationships are possible:

* `DIRECT`: A direct edge exists between items A and B.
* `TWO_HOPS`: B can be reached from A through two edges at the shortest distance.
* `WEAK`: A and B are not connected by edges, or their distance is greater than two, but both nodes are stored in the same graph.

A related item can also be a graph, because a graph is considered an item and has its own URI. A graph node is always implicitly in a direct relationship with its source graph (`DIRECT`). A graph can also contain a node representing another graph which means it is possible to define that node A is in a direct relationship with graph G.

### Scope

When searching for an item description, finding related items, or running full-text search in the knowledge graph, it is possible to define a scope. A scope specifies the part of the knowledge graph in which data should be searched and aggregated. Search can use any combination of these scopes:

* `USER`: Search all graphs the user can access across all workspaces, including the user workspace. This is the user's knowledge graph.
* `WORKSPACE(ID)`: Search all graphs in the selected workspace that the user can access. This is the user's knowledge graph within the workspace.
* `FOLDER(ID)`: Search all graphs in a specific folder of a specific workspace that the user can access. This is the user's knowledge graph within the folder.

### Document

A document is a file containing company data that is automatically converted into a graph. When a user, usually a workspace member, uploads a document to a workspace, typically a `.pdf` file, the following steps are performed:

1. A graph is created for the document, and the document is uploaded to that graph as a graph attachment.
2. Graph content is extracted from the source document, including nodes, edges, notes, and statuses, and stored in the graph.
3. The graph is optionally assigned to the selected folder.
4. The document is permanently linked to the graph. As a result, only authorized users with access to the graph can read the document and graph content.

Each uploaded document is bound with exactly one graph and the document's source file is added as a graph attachment. Every uploaded document becomes a graph attachment. However, not every graph attachment is a document.

> **The machine token for the document item type is `authoredText` — never `document`, never `article`.**
>
> Everywhere machines exchange the item type of an authored document — the semantic type written into graph data (`SemanticType/authoredText`), the stag emitted by extraction, the `stag` query parameter, tool-call item-type arguments, and the `itemTypes[].id` of a [Customization File](#customization-file) — the single canonical token is `authoredText`. The human-facing name stays **"Document"** (via the customization's `displayName`); the token never appears in the user interface.
>
> A document **mentioned** in a text and a document whose full text was **ingested** are the same item type — the former is just a document whose text is not held yet. No component may distinguish them by type, and no component may translate or alias item-type tokens on any read or write path.
>
> `article` and `document` are retired tokens for this type. Don't write them into a graph, use them as a `stag` parameter or declare them as an item-type id: the customization schema and [validate-customization.py](../twill-apache/lifecycle/validate-customization.py) reject them. Graphs written with the old tokens do not match `authoredText` filters.

### Metamodel

The fixed structure that every domain model conforms to. It defines the customizable elements — [Item Type](#item-type), [Node Property](#node-property), and Items View (a view on the dashboard) — together with the reusable "core-domain" elements (`Status`, `Summary`, [Item Date](#item-date), [Item Entered KB](#item-entered-kb), `Refers to time`, and the open and closed status values). [customization.schema.json](../twill-apache/lifecycle/customization.schema.json) is its machine-readable form. The metamodel is the same for all workspaces.

### Core Domain Model

One instantiation of the [Metamodel](#metamodel) for a specific domain: the concrete item types, node properties, status values, and views of that domain. The [Customization File](#customization-file) is its authoritative, machine-readable encoding. For an example, see the core domain model of board governance in [the `board` template](../customizations/board/customization.json).

### Customization File

The per-workspace configuration file `customization.json`. It is organized into sections by concern (domain model, views, presentation, AI assistant tasks) and is the authoritative encoding of the workspace's [Core Domain Model](#core-domain-model). The frontend reads all of it. The PHP scripts read the domain model, the AI tasks and the content language for extraction and for the assistant. The backend stores it without interpreting it.

Its readers treat it as read-only, with these exceptions: from workspace administration, the workspace owner or a workspace admin can change the [Content Language](#content-language) (the `kbLanguage.default` key) or apply another template, and renaming the workspace updates `workspaceName`. Each of these rewrites the document and preserves what it doesn't change.

[customization.schema.json](../twill-apache/lifecycle/customization.schema.json) is the schema of the file. The templates in [customizations/](../customizations/) are complete examples.

Its `aiTasks` section declares the workspace's [AI Tasks](#ai-task); each carries a [Task Audience](#task-audience), and those available to agents join the workspace's [Skill Catalog](#skill-catalog).

The file is exchanged whole as the workspace settings document via `GET`/`PUT /api/workspace/{workspaceId}/settings` (see [openapi.yaml](../twill-test/contracts/openapi.yaml)); there is no partial update, so writers must read-modify-write.

### Customization Bundle

Everything selected by one model type (`model.typeId` in a [Customization File](#customization-file)): the Customization File itself, the extraction prompts for that type, and the assistant's skill files and system prompt for that type. The bundles that come with Twill are in `customizations/<typeId>/`. The three parts are written by hand and share Item Type, Node Property, value and AI Task ids. A missing part falls back silently. See [customization-authoring.md](customization-authoring.md).

### Knowledge Base Kind

Whether a [Workspace](#workspace)'s knowledge base belongs to an organization or to one person, declared as `kbKind` in the [Customization File](#customization-file) (`organizational`, the default, or `personal`). It selects the wording of the assistant's tool descriptions and of the fallbacks used when no name is configured. It does not change permissions or who can be a member.

### AI Task

A predefined task declared in a workspace's [Customization File](#customization-file) (`aiTasks[]`): a stable `id`, a localized `label`, and a localized `prompt`. An AI task reaches its consumers through two doors, and its [Task Audience](#task-audience) decides which of them exist:

- as a **one-click suggestion** on a new or empty chat, where the `prompt` becomes the user's own message;
- as an entry in the workspace's [Skill Catalog](#skill-catalog), where the task's `id` names the skill file an [Agent](#agent) activates. The task is a *pointer to* that file — the file supplies the workflow the agent runs, and the prompt is never a skill body. A task available to agents with no matching skill file is logged and left out of the catalog.

A task may therefore be user-only, agent-only, or both (the default). It may also declare `agentDescription`, a plain English "when to use this" sentence read only by agents — deliberately not localized, unlike `label` and `prompt` — which describes its skill file when that file's own frontmatter declares no description. See [contracts/assistant-skill-catalog.md](contracts/assistant-skill-catalog.md).

### Skill Catalog

The per-workspace set of skills an [Agent](#agent) may activate while answering. Every entry is a **skill file** shipped for the workspace's model type: its name is the filename, its body is the file's contents, and its agent-facing description says when to use it. A workspace's [AI Tasks](#ai-task) add no entries of their own — a task available to agents claims the file named after its `id`, and a task not available to agents removes that file from the catalog. A file matching no task is a plain built-in skill, always available to agents.

The catalog is presented to the agent in the `activate_skill` tool definition, whose accepted names are exactly the catalog's; a skill not in the catalog cannot be activated, even by an exactly guessed name. A workspace with no skill files has no catalog, and is offered no activation tool at all. See [contracts/assistant-skill-catalog.md](contracts/assistant-skill-catalog.md).

### Client Skill

A skill file installed in an external AI app that is connected to a [Workspace](#workspace) over MCP. It carries the content of the assistant's system prompt for the workspace's type, which an MCP connection does not deliver, and the app loads it whenever a conversation uses the knowledge-base tools. It is installed in the app in a separate step, and ContextTwill neither reads nor serves it. It is not an entry in the [Skill Catalog](#skill-catalog) and not a part of the [Customization Bundle](#customization-bundle). The repository ships one, `skills/twill-assistant-tools/`, written for the `personal` type; the installation skills call it the assistant skill. See [mcp-tools.md](mcp-tools.md#instructions-for-the-app-the-client-skill).

### Task Audience

Which surfaces an [AI Task](#ai-task) is offered on, declared as the customization's `aiTasks[].availableTo` over the values `agent` (its skill file is in the [Skill Catalog](#skill-catalog), activatable by name) and `user` (a one-click suggestion on a new or empty chat). Omitting it means both; an empty list parks the task — configured, offered nowhere. A task governs the skill file named after it, so dropping `agent` takes that file out of the catalog even though the file still exists. Task audience is routing, not authorization: it decides what is offered, while every tool call is still authorized independently, and a task hidden from users remains readable in the served customization document.

### Turn Trace

The per-tool-call record of what an [Agent](#agent) turn did: for each call, its input, the [KB Item](#kb-item-or-just-item) URIs it returned, its context label and — for an `activate_skill` call — the opening of the skill body. Carried on the debug stream's `toolData` lines (see [contracts/llm-chat-streaming-protocol.md](contracts/llm-chat-streaming-protocol.md)).

### Subject Turn

An [Agent](#agent) turn that an evaluation measures: stateless, with the full set of tools except the write tool, and with `debug` enabled so that it returns a [Turn Trace](#turn-trace).

### Languages

Twill distinguishes the language of its user interface from the language of the knowledge base.

#### Application Language

The language of the Twill application user interface. It follows the user's preferences. Supported languages: English and Czech.

#### Content Language

The content language is configured at the workspace level by the workspace owner or a workspace admin. It defines the language into which all graphs extracted from documents are translated. All data uploaded to the system is displayed in this language. By default, the agent should also respond in this language unless it receives a different instruction in the prompt.

In the workspace's [Customization File](#customization-file) (the workspace settings document, `/api/workspace/{workspaceId}/settings`) the content language lives under the `kbLanguage` key: `kbLanguage.available` lists the offered choices and `kbLanguage.default` holds the current selection. Values are full English language names (for example `English`, `Czech`), never 2-letter codes — unlike the [Application Language](#application-language), which uses 2-letter locale codes.

## Other names for these terms

| Name | Where it's used | Term here |
| --- | --- | --- |
| `RKnownNote`, `Note` | Graph data ([graph-schema.ttl](datamodels/graph-schema.ttl), [graph-shapes.ttl](datamodels/graph-shapes.ttl)) and the backend | [Node Property](#node-property) and [Node Note](#node-note) together. The backend stores both in the same structure; a property uses extra fields. |
| `note:Status`, `Status` | Graph data, the backend and its API | [Node Property](#node-property). Only the property with the role `lifecycle` is what users see as the status. |
| `Resource` | The backend and its API | [KB Item](#kb-item-or-just-item) |
| `stag`, `SemanticType/…` | The backend, its API and graph data | [Item Type](#item-type) |
| Workspace settings | The backend API, `/api/workspace/{workspaceId}/settings` | [Customization File](#customization-file). Its `workspaceName` key is only a copy: the displayed name of the workspace comes from `GET /api/workspace/{workspaceId}`. |
| Node Type | Customization files | [Item Type](#item-type) |
| Structured Property | Older files | [Node Property](#node-property) |
| Text Property, Free Text Property | Older files | [Node Note](#node-note) |
| Time of origin, `timeOfOrigin`, `dateOfOrigin` | Older files and existing graphs | [Item Date](#item-date) (`itemDate`), which also has a different value format. Values written under the old name are no longer displayed. |
| `article`, and `document` as an item type | Older files and existing graphs | `authoredText`, the item type of a [Document](#document) |
