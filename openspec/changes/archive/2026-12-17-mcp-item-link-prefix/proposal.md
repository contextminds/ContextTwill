# Proposal

## Why

AI apps connected over MCP get items identified by URIs such as `http://rknown.com/data/RKnownObject/…`, and the tool descriptions tell them to cite these URIs as links. In the web app such a link opens the item. In any other app it leads nowhere, so users can't get from an answer to the item it rests on. Twill already has a page with its own address for every item, `/w/{workspaceId}/resource?uri={uri}` ([workspace-resource-detail-page](../../../specs/workspace-resource-detail-page/spec.md)), but an external app doesn't know that address.

## What Changes

- Over MCP, every structured tool result that contains item URIs carries one more field, `itemLinkPrefix`. An app links an item by writing the prefix followed by the item's `uri`, unchanged.
- The field is left out when no working link can be built: the connection names no workspace, or the installation has no valid public address configured.
- Over MCP, the descriptions of the tools that return items say how to build the link, and that the bare `uri` is not a link.
- The assistant skill for external apps (`skills/twill-assistant-tools`) tells the app to link the items it mentions.
- The item page stays as it is. It already accepts an item URI in the link both encoded and unchanged. Its spec only gets a note on when a link may contain the URI unchanged.
- The built-in chat assistant doesn't change. Its results have no new field, and its links keep opening the item beside the conversation.

## Capabilities

### New Capabilities

None.

### Modified Capabilities

- `assistant-tool-results`: results over MCP carry the link prefix, and the tool descriptions and the assistant skill say how to use it.
- `workspace-resource-detail-page`: clarification only, the page doesn't change. The rule for building a link to an item also allows an unchanged item URI that is already percent-encoded.

## Impact

- **PHP scripts:** `twill-apache/scripts/llm-api/tools/mcp.php`. The shared tool code in `tool-service.php` doesn't change.
- **API:** one optional field in MCP tool results. Existing apps can ignore it.
- **Contracts and documentation:** `docs/contracts/assistant-tool-results.md`, `twill-test/contracts/php-endpoints.yaml`, `docs/mcp-tools.md`.
- **Assistant skill:** `skills/twill-assistant-tools/SKILL.md`. Users have to install the new version in their apps. Without it, the tool descriptions still explain the links.
- **Tests:** a new acceptance test for the MCP endpoint in `twill-test`, and a check of the skill in `.agents/tests`.
- **Frontend, backend, database:** no change.
- **Configuration:** no new setting. The links use `MCP_OAUTH_PUBLIC_ORIGIN`, which signing in over MCP needs already.
