# Steps per app

`<address>` is the full MCP address, including `?workspace=<id>`. Menus change, so state the goal first and then the path. If a menu looks different, open the linked page. Checked on 2026-12-15 unless noted.

| App | Own computer | Server |
| --- | --- | --- |
| Codex, Claude Code | Yes | Yes |
| Claude Desktop | Through a bridge | Yes |
| claude.ai, Claude on the phone | No | Yes |
| ChatGPT | No | Yes, with a Business, Enterprise or Edu plan |

For all of them: the browser opens Twill's sign-in page, the user signs in with their Twill account and approves access.

## Codex

You do:

```bash
codex mcp add twill --url '<address>'
mkdir -p ~/.agents/skills && cp -R skills/twill-assistant-tools ~/.agents/skills/
```

If a skill with that name is already there, compare before replacing it. Then start the sign-in, which opens the browser: `codex mcp login twill`. Codex loads new connections and skills in a new session.

[Codex: MCP](https://learn.chatgpt.com/docs/extend/mcp), [Codex: skills](https://learn.chatgpt.com/docs/build-skills)

## Claude Code

You do:

```bash
claude mcp add --transport http --scope user twill '<address>'
mkdir -p ~/.claude/skills && cp -R skills/twill-assistant-tools ~/.claude/skills/
```

Then the user runs `claude mcp login twill`, or types `/mcp` in a Claude Code session and signs in there.

[Claude Code: MCP](https://code.claude.com/docs/en/mcp)

## Claude (desktop app and claude.ai) with a server

One setup covers the desktop app, the website and the phone app.

**Connect Twill:**

1. Open <https://claude.ai/customize/connectors>.
2. Choose **+ Add**, then **Add custom connector**.
3. Paste `<address>`, continue, and choose OAuth for signing in.
4. Choose **Add**, then **Connect**. Sign in to Twill and approve.
5. In a chat, turn the connector on if it isn't.

The free plan allows one custom connector. On Team and Enterprise, an owner adds it first under **Organization settings > Connectors**. Claude connects from Anthropic's servers, so their addresses must be on the allow-list.

**Add the assistant skill:**

1. In **Settings > Capabilities**, turn on **Code execution and file creation**.
2. Go to **Customize > Skills**, choose **+ > Create skill > Upload a skill**, and select `twill-assistant-tools.zip`.

Claude's help page allows 200 characters for a skill's description, and this one is longer. If the upload is refused for that reason, build the ZIP again from a copy with this description: `Use in every conversation that uses the Twill knowledge-base tools, and for questions about the user's own projects, tasks, goals, plans and deadlines. Load it before the first tool call.`

[Custom connectors](https://support.claude.com/en/articles/11175166-get-started-with-custom-connectors-using-remote-mcp), [skills](https://support.claude.com/en/articles/12512180-use-skills-in-claude)

## Claude Desktop with Twill on the same computer

Claude's connectors come from Anthropic's servers and can't reach `localhost`. A small program, `mcp-remote`, connects them on the user's computer. It needs Node.js 18 or later (`node --version`).

You do: add this to `claude_desktop_config.json`, next to what's already there. Make a copy of the file first. It's in `~/Library/Application Support/Claude/` on macOS and `%APPDATA%\Claude\` on Windows.

```json
{
  "mcpServers": {
    "twill": {
      "command": "npx",
      "args": ["-y", "mcp-remote", "<address>"]
    }
  }
}
```

If Claude can't find `npx` (common when Node.js was installed with nvm), use the full path from `which npx`.

The user then quits Claude Desktop completely and opens it again. The browser opens Twill's sign-in page. The skill is uploaded as described above.

[mcp-remote](https://github.com/geelen/mcp-remote)

## ChatGPT

Custom connectors and skill uploads need a Business, Enterprise or Edu plan. On Business, an admin has to create the connector. It's set up on the website.

**Connect Twill:**

1. Open <https://chatgpt.com/plugins>, choose the plus sign, then **Add custom MCP server**.
2. Name it, paste `<address>` as the server URL and choose OAuth.
3. Confirm the warning and choose **Create as a plugin**.
4. Install it, sign in to Twill and approve.
5. In a chat, type `@` and choose Twill. ChatGPT asks before it changes something in Twill.

ChatGPT connects from OpenAI's servers, so their addresses must be on the allow-list.

**Add the assistant skill:** **Plugins > Skills > Add > Upload from your computer**, and select `twill-assistant-tools.zip`.

[Developer mode and MCP](https://help.openai.com/en/articles/12584461-developer-mode-and-full-mcp-connectors-in-chatgpt-beta), [skills](https://help.openai.com/en/articles/20001066-skills-in-chatgpt)
