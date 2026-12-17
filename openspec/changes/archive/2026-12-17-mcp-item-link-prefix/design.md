# Design

## Context

See [proposal.md](proposal.md) for the reason. How it works now:

- `executeToolCall()` in `tool-service.php` runs the tools for the chat assistant and for MCP. `mcp.php` turns its result into an MCP result: a JSON text block and the same object as structured content.
- `mcp.php` knows the workspace from the address of the connection. `twillOAuthOrigin()` in `oauth-http.php` returns the configured public origin. It returns `null` when the setting is empty, malformed, or plain HTTP on a host that isn't loopback, and it leaves out the default port.
- The tool descriptions come from `tool-defs.template.json`, which both front doors share. Two of them say to cite `uri`, the overview's as a markdown link. That is right in the web app and wrong elsewhere.
- The item page at `/w/{workspaceId}/resource?uri=…` is implemented and specified. It accepts the URI encoded or raw (`resource-uri.ts`). Extraction builds item URIs with `rawurlencode()` (`createUriFromName()` in `document_mapper.php`), so they contain no literal `&`, `#`, space or bracket that would break the query or a markdown link.

## Goals / Non-Goals

**Goals:**

- A link costs no extra tool call and adds a fixed, small number of tokens to a result.
- One assistant skill works for every installation and workspace.

**Non-Goals:**

- Links to source documents or their files. A document is also an item, so a `uri` under `sources` opens its item page.
- Signing in through the link. A user who isn't signed in to the web app follows its normal sign-in.
- Assistant skills for templates other than Personal.
- Links in the files that skills or users export from an app.

## Decisions

### One prefix per result, joined by the model

| Option | Trade-off | Decision |
| --- | --- | --- |
| One prefix per result | About 30 tokens per result. The model joins two strings. | **Chosen** |
| A ready-made link on every item | The model only copies, but every long URI is in the result twice, up to 500 times in an overview. | Rejected; the fallback if models join wrongly |
| A tool that turns URIs into links | Results stay as they are, but each answer needs one more call, with every URI written by the model and returned. An app that skips the call shows dead links. | Rejected |
| The prefix only in the tool descriptions | No cost per result, but with several connected workspaces the model can take the prefix of the wrong one. | Rejected |
| The prefix in the installed skill | No server change, but one copy of the skill per workspace, and a new copy when the address changes. | Rejected |

### The URI stays as it is

The model copies `uri` without encoding it again. Double encoding (`%20` as `%2520`) is what models get wrong, and the item page doesn't need it. The spec of the item page gets the rule for which URIs this is safe.

### Added in `mcp.php`, after the tool has run

`mcp.php` builds the prefix once per request from `twillOAuthOrigin($settings)` and the workspace ID (`rawurlencode()`), or `null`. After `executeToolCall()`, it adds the field to a JSON result without `error` in which `collectResultItemUris()` finds a URI. The field goes to the front of the object, so that an app that shortens long results keeps it.

The check looks at the result and not at the tool's name, so a new tool that returns items gets the field without further work.

Alternative: in `tool-service.php`, with a flag for MCP. Rejected, because the chat assistant shares that code and must not change.

### The origin comes only from the configuration

The `Host` header is sent by the client and isn't trusted. `MCP_OAUTH_PUBLIC_ORIGIN` is needed for signing in over MCP anyway, so an installation where apps can connect normally has it. Without it, results simply have no prefix.

### Tool descriptions are extended for MCP only

`mcp.php` appends one sentence to the description of the four tools that return items, when there is a prefix:

> To link an item, write itemLinkPrefix (in the result) followed by the item's uri exactly as given, without decoding or encoding it. The uri alone is not a working link.

The shared template keeps its text. The added sentence comes after "cite it as a markdown link" and corrects it for external apps. This works for every template and without the skill. The tools are named in a list in `mcp.php`, because a description is written before there is a result to look at.

### The assistant skill

`SKILL.md` gets a short section: link the items an answer rests on, with the item's name as the link text, and how to build the link. It also says to name items without a link when there is no prefix.

## Risks / Trade-offs

- [A model decodes or tidies the URI, and the link opens no item] → The descriptions and the skill forbid it. Task 4.1 checks real answers. If links still break, use a ready-made link on every item.
- [A model takes the prefix from another workspace's result] → The prefix is in the same result as the items. The item page then reports that the item is unavailable, and shows no data from another workspace.
- [Older graphs or graphs written through the API hold URIs with a literal `&` or `#`] → Their links can fail. Extraction doesn't create such URIs, so this is accepted.
- [The public origin is wrong, for example `https://host:80`] → Signing in over MCP fails for the same reason, so it's noticed at once. The installation skills set it correctly.
- [Installed copies of the skill are old] → The tool descriptions are enough to build links.

## Migration Plan

Update the `apache` service. No data changes. Users who want the new skill text install the skill again as `twill-connect-apps` describes. To go back, deploy the previous version. Links that were already written keep working, because the item page doesn't change.
