# Tasks

## 1. MCP endpoint

- [x] 1.1 In `twill-test/twill_test/scenarios.py`, add the scenario `mcp.item-links`, which depends on `graph.rdf`. It sends `initialize`, `tools/list` and `tools/call` to `/scripts/llm-api/tools/mcp.php?workspace=<id>` with the test user's token. For `knowledge_base_get_item_details` with Cedar's URI, it checks that `itemLinkPrefix` is the origin from the endpoint's 401 challenge plus `/w/<id>/resource?uri=`, that it's the same in the text block and in the structured content, and that no item has a link of its own. It also checks that `get_current_datetime`, a details call that fails, and a connection without `workspace` give no prefix. Check: it fails on a running installation before 1.2, at the missing field.
- [x] 1.2 In `twill-apache/scripts/llm-api/tools/mcp.php`, build the prefix from `twillOAuthOrigin()` and the workspace ID, and add it to the front of results in which `collectResultItemUris()` finds a URI. Check: the calls in 1.1 pass.
- [x] 1.3 In `mcp.php`, append the sentence about links to the descriptions of the four tools that return items, when there is a prefix. Extend `mcp.item-links`: with `workspace`, exactly the offered tools of these four name `itemLinkPrefix`; without it, none does. Check: `--test mcp.item-links` passes.
- [x] 1.4 Check by hand with `curl` that a foreign `Host` header doesn't change the prefix, and that an empty `MCP_OAUTH_PUBLIC_ORIGIN` gives items without a prefix.
- [x] 1.5 Describe the field in `docs/contracts/assistant-tool-results.md` (MCP only, in "Envelopes" and "Links to items", and in the introduction, which says that both payloads are the same), in the description of `/scripts/llm-api/tools/mcp.php` in `twill-test/contracts/php-endpoints.yaml`, and in "Result mapping" and "Citations" in `docs/mcp-tools.md`. Check: the YAML file is valid, and no page still says that both front doors return the same payload.

## 2. Assistant skill

- [x] 2.1 In `.agents/tests/test_skills.py`, add a test that the assistant skill names `itemLinkPrefix`, and says to copy the `uri` unchanged and what to do without a prefix. Check: it fails before 2.2 with `uvx --with pyyaml pytest .agents/tests -q`.
- [x] 2.2 Add the section about links to `skills/twill-assistant-tools/SKILL.md`. Check: the test from 2.1 passes.
- [x] 2.3 In `docs/mcp-tools.md`, "Instructions for the app", correct the point that says item links are left out of the client skill. Check: the page and the skill don't contradict each other.

## 3. Built-in assistant

- [x] 3.1 On a local installation, ask the chat assistant about an item. Check: its links still open the item beside the conversation, and the tool results in the debug output have no `itemLinkPrefix`.

## 4. Check in real apps

- [x] 4.1 In Claude and ChatGPT, connected to a test workspace, ask five questions each whose answers name several items, including items with `%2F`, `%26` or non-ASCII letters in their URI. Open every link. Do this once with the assistant skill and once without it. Check: every link opens the right item. If some are broken because the model changed the URI, stop and reconsider a ready-made link on every item, as the design says.
