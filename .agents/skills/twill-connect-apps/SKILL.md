---
name: twill-connect-apps
description: Use when connecting AI apps (Codex, Claude Code, Claude Desktop, claude.ai, ChatGPT) to a running ContextTwill (Twill) over MCP, installing the Twill assistant skill into them, adding another workspace to an app, or finishing a Twill installation with backups and a summary.
---

# Connect AI apps to Twill

Apps reach Twill over MCP, a standard way to give an AI app tools. **Each connection belongs to one workspace,** because the address contains the workspace's ID.

Take `origin`, `workspace_id`, `apps`, `chatgpt_plan` and `target` from `~/twill-install/answers.md`. If you were started on your own, ask for the workspace's browser address, which contains both the origin and the ID (`<origin>/w/<id>/…`), and for the apps if they aren't clear.

## 1. The address

```text
<origin>/scripts/llm-api/tools/mcp.php?workspace=<workspace_id>
```

For example: `https://twill.example.com/scripts/llm-api/tools/mcp.php?workspace=a1B2c3`. Never leave out `?workspace=`. Without it, the app works outside the workspace. In a shell, put the address in quotes.

**Names:** `twill` for the first connection in Codex and Claude Code, and "Twill – Personal" in the other apps. Give every further workspace its own name, like `twill-work`, and leave the existing connection as it is. Add each workspace to `answers.md`, like `workspace_id: a1B2c3 (twill), x9Y8z7 (twill-work)`.

## 2. Do your own part first

For every app the user chose, do what you can without them. Apps run on the user's computer, so the commands for them run there too, not on the server. The steps per app are in [apps.md](references/apps.md):

- **Codex and Claude Code:** add the connection and copy the assistant skill into their skills folder.
- **Claude Desktop on their own computer:** add the bridge to its configuration file.
- **Claude and ChatGPT:** check that their addresses are on the allow-list ("Who may reach a server" in [interview.md](../twill-deploy/references/interview.md#who-may-reach-a-server)), especially if the app was added later. Then build the skill's ZIP file. Claude allows only 200 characters for a skill's description, so the copy gets a shorter one:

  ```bash
  work=$(mktemp -d) && cp -R <your copy of ContextTwill>/skills/twill-assistant-tools "$work/" && cd "$work" &&
    sed -i.bak 's/^description: .*/description: Use in every conversation that uses the Twill knowledge-base tools, and for questions about the user'"'"'s own projects, tasks, goals, plans and deadlines. Load it before the first tool call./' twill-assistant-tools/SKILL.md &&
    rm -f twill-assistant-tools/SKILL.md.bak ~/twill-install/twill-assistant-tools.zip &&
    zip -r -X ~/twill-install/twill-assistant-tools.zip twill-assistant-tools -x '*.DS_Store'
  ```

  If `zip` isn't installed, replace the last line with `python3 -m zipfile -c ~/twill-install/twill-assistant-tools.zip twill-assistant-tools`.

The assistant skill tells the app how to work with Twill. It's written for the Personal template. For a workspace with another template, connect the app but skip the skill. If the app already has it for another workspace, say that its advice fits the Personal one only.

## 3. One message with everything to click

Then send one message that covers all their apps, app by app, each with numbered steps, the address to paste and the path of the ZIP file. End it with the test:

> Then open a **new** chat in each app and ask: **"What's open in my Twill?"** Tell me what you see.

A new workspace is empty, so "nothing yet" is the right answer. What matters is that the app used Twill's tools. If it answered without them, check in the app that the connection is on.

For Codex and Claude Code, check the connection yourself once they've signed in: `codex mcp list`, `claude mcp list`.

## 4. First content

Suggest uploading one real document in the web app: open the workspace at `<origin>/w/<workspace_id>` and add a file. Twill reads it and proposes what to add. It takes a few minutes, and it's the first full use of the stronger model.

<!-- USER-GUIDE-URL: to be filled in -->
A user guide is coming. Until then, point to the [README](../../../README.md).

## 5. Recommend backups

Nothing is backed up by default. Recommend a **daily** schedule, as the README's [Backups](../../../README.md#backups) section describes:

- a PostgreSQL dump and a snapshot of the data folder;
- `local.env` and `compose.override.yaml`, which are outside that folder;
- a copy on another machine, kept private, because it contains account data and keys.

On a server, the hosting provider's disk snapshots are the easiest way. Without snapshots, Twill has to stop for a few minutes while the files are copied. Offer to set it up, and **change nothing without a yes**. Until they're set up, list them under "Open questions" in `answers.md`.

## 6. Closing summary

Send a short summary, and save the same text (without secrets) as `~/twill-install/summary.md`:

- where Twill runs, its address and its folder;
- which apps are connected, and to which workspace;
- the monthly LLM limit, what happens when it's reached, and that you can change it ([twill-connect-llm](../twill-connect-llm/SKILL.md#change-something-later));
- LiteLLM's admin page: `http://localhost:4000/ui`, on a server through `ssh -L 4000:127.0.0.1:4000 <ssh>`;
- for a server: the certificate's end date, and that renewing it and updating the allow-list are up to them ("Later" in [https.md](../twill-deploy/references/https.md));
- that ports are only open to the listed addresses, and who is on the list;
- how to start Twill again: it comes back by itself when Docker starts, so on their own computer they only need to open Docker (Desktop, Colima or OrbStack) after a restart. If it doesn't: `docker compose --env-file local.env up -d` in Twill's folder;
- which files hold secrets: `local.env` and `data/litellm/litellm.env` in Twill's folder. Keep them private and don't delete them;
- that they can ask you, or a new session, for changes: "Raise my Twill limit", "Connect another workspace to Twill", "Update Twill";
- whether backups are set up;
- everything still open.

Set `phase: done` in `answers.md`.

## Updating Twill later

Follow [updating.md](../twill-deploy/references/updating.md). It covers the backup, the new code, settings that older installations lack, and LiteLLM's version.
