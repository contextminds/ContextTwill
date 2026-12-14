# Twill deployment skills: design

Date: 2026-12-08. Status: draft for approval.

## Intent

A person who is not an ops engineer should be able to tell their AI coding agent (Codex, Claude Code or similar) "install Twill" and end up with:

1. Twill running, either on a server with their own domain or on their own computer.
2. Their account and first workspace in place, with sign-up closed.
3. Their AI apps connected to Twill's MCP endpoint for that workspace.
4. The Twill personal-assistant skill installed in each of those apps.
5. A pointer to the user guide. The URL doesn't exist yet, so this is a placeholder for now.

The agent explains every choice and setting in plain words and asks only for what it can't work out itself.

Why: the 2026-12-02 test on twill.contextminds.com (`test-reports/DEPLOYMENT-TEST-2026-12-02.md`) showed that the README is enough for an expert agent, but only after about twenty workarounds a non-expert couldn't find. These skills put those workarounds where the agent will read them.

## Goals

- One entry point the user can hand to any agent as a URL.
- Both deployment paths, chosen by the agent asking at the start:
  - **Server**: a Linux machine with a DNS name the user controls, served over HTTPS by Twill's own Apache, using a certificate the user supplies.
  - **Own computer**: Docker on macOS, Windows (WSL 2) or Linux, served at `http://localhost`.
- Every known roadblock from the test report handled up front, not discovered by failure.
- Connecting these AI apps:

  | App | Server path | Own-computer path |
  | --- | --- | --- |
  | Codex | yes | yes |
  | Claude Code | yes | yes |
  | Claude Desktop / claude.ai | custom connector | local `mcp-remote` bridge |
  | ChatGPT | custom connector | not supported (told plainly) |

- Installing `skills/twill-assistant` into each connected app.
- Skills usable by Codex (`.agents/skills/`) and Claude Code (`.claude/skills/`), following the Agent Skills format: a folder with `SKILL.md` that has `name` and `description` frontmatter.

## Non-goals

- Item links into the web app (`webUrl` in MCP results). This comes later, as a server change.
- The user-guide URL. A marked placeholder for now.
- Assistant skills for workspace templates other than Personal.
- Obtaining or renewing TLS certificates. The user brings `fullchain` and private-key files; the skill says what it needs and where they go.
- Caddy, Traefik or any other extra reverse proxy.
- AWS S3, Lambda, SMTP and other optional integrations. The skill mentions they exist and points to the README.
- Helper scripts. The skills are written instructions with template files (the user's choice).
- Upgrades and backups. A short "updating later" note at most.

## Anti-goals

These would make it a failure even if Twill ends up running:

- The agent asks for AWS keys or other secrets in chat, or prints them back. Secrets go into `local.env` by the user's own hand, or through a file the user fills in.
- Twill is left reachable from the internet with sign-up open.
- The agent edits the user's account settings in Claude or ChatGPT itself. Uploads and connector setup in those apps are the user's clicks, guided by the agent.
- The skills drift from the README until they contradict it. Where they overlap, the skill cites the README section and adds only what the README lacks.
- An agent silently "improvises" around a failure the skill doesn't cover. The skills tell it to stop, explain, and ask.

## Constraints (facts the design rests on)

From the code:

- **MCP address:** `<origin>/scripts/llm-api/tools/mcp.php?workspace=<workspaceId>`. Every tool runs in that workspace (`mcp.php:197`, `tool-service.php:362`). OAuth accepts a resource whose only query parameter is `workspace` (`oauth-authorization.php:29`).
- **The workspace ID** is in the web app's address after creating a workspace: `/w/<workspaceId>`.
- **OAuth origin:**
  - It comes from `MCP_OAUTH_PUBLIC_ORIGIN`, which `settings.php` copies into `mcp_oauth_public_origin`.
  - Plain `http` is accepted only for `localhost`, `127.0.0.1` and `[::1]`, and default ports are dropped (`oauth-http.php:25`).
  - So the server path must be HTTPS with `MCP_OAUTH_PUBLIC_ORIGIN=https://<host>` set explicitly. `compose.yaml`'s default would give `https://<host>:80`.
- **OAuth redirect URIs** must be `https`, or `http` on a loopback host (`oauth-clients.php:5`). Local clients and `mcp-remote` qualify.
- **Workspace templates:** board, clinic-rules-compliance-2, personal, product-dev and school. `skills/twill-assistant` is the Personal template's in-app system prompt (`twill-apache/scripts/llm-api/tools/skills/personal/system-prompt.txt`), adapted for outside apps, so the agent recommends the Personal template.
- **`docker compose build` checks every required variable**, including the AWS keys (report item 12). Placeholder values let the build (about 8 minutes on 2 vCPU) run while the user gets their keys.
- **All model IDs and Claude thinking modes are required** even for the unused model family (item 7). The unused family gets deliberately invalid IDs (`unused.claude-haiku` etc.) and thinking mode `none`.
- **Working Bedrock IDs** in us-east-1 are the inference-profile IDs `us.openai.gpt-6-sol` and `us.openai.gpt-6-luna`, not bare `openai.*` IDs (item 8). The code is written for Claude Haiku 4.5, Sonnet 4.6 and Opus 4.7. The 5.5 generation rejects the parameters it sends (item 9).
- **The IAM user needs** `bedrock:InvokeModel` and `bedrock:InvokeModelWithResponseStream` (item 11). Only long-lived access keys work (item 10).
- **`DELETE /api/delete-test-user`** needs no login and is guarded by a public password. The README says to remove the route from `SecretService.scala` before building. It's still present on main (`SecretService.scala:22`).
- **`twill-doc2pdf` is pinned to `linux/amd64`.** It runs under emulation on Apple Silicon, so it's slower but should work. Not yet verified.

From the deployment test:

- **Amazon Linux 2023** has no `docker compose` package, and its buildx (0.12) is older than Compose needs (0.17 or later). Both have to be installed by hand from GitHub releases (items 1–2). Docker Engine 28 is unavailable there (item 3).
- **New `docker` group membership** only applies to a new login session (item 4).
- **`vm.max_map_count=262144`** must persist through `/etc/sysctl.d/` (item 5). Docker Desktop's VM usually has it already. Colima and similar may not.
- **`data/opensearch` must be owned by uid 1000 on Linux** before the first `up`. Otherwise OpenSearch crash-loops and Compose reports only "dependency failed to start" (item 6).
- **HTTPS recipe** (item 13, tested): `compose.override.yaml` does the following:
  - publishes `80:80` and `443:443` with `ports: !override`;
  - sets `MCP_OAUTH_PUBLIC_ORIGIN`;
  - mounts `data/apache/tls.conf` as `sites-enabled/001-tls.conf`;
  - mounts the certificate directory at `/etc/apache2/tls`.

  `tls.conf` loads `mod_ssl` and `socache_shmcb`, adds `Listen 443`, an HTTP→HTTPS redirect vhost for the hostname, and a `*:443` vhost. The 443 vhost repeats the `<VirtualHost *:80>` body of `twill-apache/settings/httpd.conf`, so it must be regenerated when that file changes.
- **The bare IP is still served over HTTP** by the default vhost (item 16). That's acceptable once sign-up is closed, and noted for the user.
- **Closing sign-up** (README "Close sign-up after creating accounts", tested): `block-signup.conf` denies `/api/register` and `/api/activate-account`, mounted through `compose.override.yaml`, and `curl -X POST …/api/register` returns 403.

From the outside apps:

- **Claude Desktop, claude.ai and ChatGPT connect from their providers' clouds.** On the server path Twill must accept connections from the internet, or at least from the providers' published IP ranges. That's why closing sign-up is mandatory on this path. On the own-computer path, hosted apps can't reach `localhost`.
- **Claude skills** are uploaded as a ZIP whose top level is the skill folder, via Customize → Skills → "+" → Upload, and they appear in both web and desktop. They require code execution to be turned on. Menu names change often, so the skill describes the goal and names the current path as a hint.
- **ChatGPT skills** are available on Business, Enterprise, Edu and Healthcare plans. Desktop and web need separate uploads. Custom MCP connectors on Plus/Pro may be read-only, which blocks `knowledge_base_write`. The skill says so instead of promising it works.
- **Codex** loads skills from `.agents/skills/` (repository) and `~/.agents/skills/` (user). Claude Code loads them from `.claude/skills/` and `~/.claude/skills/`.
- **Agent Skills spec:** `name` must match the folder name. `skills/SKILL.md` currently has `name: twill-personal-assistant`, but the folder is meant to be `twill-assistant` (see "Calls made").

## Approaches considered

**How the skills do the work**

| Option | Trade-off | Decision |
| --- | --- | --- |
| Written skills plus template files | Agents adapt to whatever machine they find, and there's no new code to maintain. Weaker agents may improvise. | **Chosen** |
| Skills plus helper scripts (`preflight.sh`, `make-env.sh`, …) | Repeatable and testable, but the scripts must cope with every distribution and with macOS and Windows shells, and they become product code. | Rejected |

**HTTPS on the server path**

| Option | Trade-off | Decision |
| --- | --- | --- |
| Twill's Apache with a certificate the user supplies (as tested) | No extra container, and anyone with DNS control can get a certificate. The 443 vhost must be regenerated when `httpd.conf` changes, and renewal is the user's job. | **Chosen** |
| Caddy in front with automatic Let's Encrypt | Hands-off certificates, but an extra container and a second place where traffic is configured. | Rejected for now |

**How hosted chat apps reach Twill on the own-computer path**

| Option | Trade-off | Decision |
| --- | --- | --- |
| Claude Desktop through a local `mcp-remote` bridge, and no ChatGPT | Nothing is exposed to the internet. Needs Node.js. ChatGPT users are told they need the server path. | **Chosen** |
| A tunnel (Cloudflare Tunnel, Tailscale Funnel) | Every app works, but the laptop's Twill becomes reachable from the internet, and it needs a tunnel account. | Rejected |

**Where the item-link prefix comes from** (deferred)

| Option | Trade-off | Decision |
| --- | --- | --- |
| The server adds `webUrl` to MCP results | One generic skill, no string handling by the model. | Preferred, later |
| The deploy agent bakes the prefix into the installed skill | Works today without server changes, but needs one copy per workspace and is fragile with several workspaces. | Rejected |

## Design

### Where the agent runs and where Twill runs

These are two separate questions, and the skills handle every combination:

- **Where Twill runs:** a server with a domain, or the user's own computer.
- **How the agent reaches it:** the agent runs on the target machine itself, or on the user's computer and works on a server over SSH.

The deploy skill defines a "target shell": local commands, or `ssh <user>@<host> '<cmd>'`. It checks SSH access first (`ssh -o BatchMode=yes <host> true`). If that fails, it explains what the user needs from their hosting provider, and stops.

Files the user fills in, such as `local.env` with keys and the certificate files, are prepared on the user's computer and copied to the server with `scp`. The user never has to edit files on a server.

### Files

```
install-instructions-for-llm.md          entry point, read by URL
.agents/skills/
  twill-deploy/
    SKILL.md                             choose the path, prerequisites, local.env, build, start, verify
    references/
      platforms.md                       per-OS prerequisites (AL2023, Ubuntu/Debian, other Linux, macOS, Windows/WSL)
      bedrock.md                         IAM user and permissions, model access, region and model IDs, unused-family placeholders
      https.md                           server path: DNS, ports, certificate files, generating tls.conf, MCP origin
      troubleshooting.md                 known failures from the test report, with symptoms and fixes
    templates/
      local.env.openai                   minimal OpenAI-only local.env (as tested), placeholders marked
      local.env.claude                   minimal Claude-only local.env
      compose.override.server.yaml       ports, MCP origin, TLS mounts, block-signup mount
      compose.override.local.yaml        block-signup mount only
      tls.conf.head                      mod_ssl loading, Listen 443, redirect vhost; the agent appends the 443 vhost
      block-signup.conf                  the README's rule
  twill-first-setup/
    SKILL.md                             account, workspace (Personal), other accounts, close sign-up and verify
  twill-connect-apps/
    SKILL.md                             MCP address, per-app connection, assistant-skill install, user-guide pointer
    references/
      apps.md                            per-app steps: Codex, Claude Code, Claude Desktop/claude.ai, ChatGPT
.claude/skills/                          symlinks to the three folders above, for Claude Code
skills/twill-assistant/
  SKILL.md                               the user's assistant skill, for outside apps
```

Each `SKILL.md` stays short (under about 300 lines) and points to `references/` for detail, so agents load only what the current step needs.

### Entry point: `install-instructions-for-llm.md`

The user's prompt is, for example: *"Follow https://github.com/contextminds/ContextTwill/blob/main/install-instructions-for-llm.md and install Twill for me."* The file:

1. States what will happen, about how long it takes (around 30–45 minutes, mostly the build), and what the user will need:
   - an AWS account with Bedrock access;
   - for the server path, a Linux server with SSH access, a DNS name and a certificate.
2. Lays down the ground rules that apply throughout:
   - never ask for secrets in chat;
   - explain each step before running it;
   - stop and ask when something fails that the skills don't cover;
   - keep a short running log of what was done, for the user.
3. Tells the agent to clone the repository on the machine it runs on (a shallow clone is fine) and continue with `.agents/skills/twill-deploy/SKILL.md`. Agents that load skills automatically will find them. Others read the file directly.

### `twill-deploy`

1. **Choose the path.** Ask two questions:
   - Server with a domain, or this computer?
   - Which AI apps will you use?

   If the answers include ChatGPT and the own-computer path, say ChatGPT needs the server path and let the user choose again.
2. **Check the target.**
   - The target shell works.
   - OS and architecture.
   - RAM: at least 8 GiB total, with 6 GiB available to Docker (README).
   - Free disk space: the builder measures this from the test host.
   - On the server path: the DNS name resolves to the server's public IP. Ports 80 and 443 aren't needed until step 10.
3. **Install prerequisites** from `references/platforms.md`:
   - git, Docker Engine, Compose 2.x or later, and buildx 0.17 or later;
   - `docker` group membership, then a fresh login;
   - persistent `vm.max_map_count`.

   On macOS and Windows, check Docker Desktop, Colima or OrbStack is running and has at least 6 GiB of memory, and tell the user how to raise it if not.
4. **Get the code** on the target: `git clone`. If a checkout exists, stop and ask before touching it.
5. **Prepare `local.env`.**
   - Ask for the AWS region and the model family (Claude or OpenAI on Bedrock). Explain both in plain words, and that the user's Bedrock account must have access to the chosen models.
   - `references/bedrock.md` gives verified IDs per region prefix (`us.`, `eu.`, `apac.`), checked against AWS documentation when the skill is written. A family not yet tested end to end is marked as such.
   - Start from the template for that family.
   - The agent generates the Postgres password, the SLA secret and the S3 emulator keys itself.
   - It fills in region, model IDs and hostname from the user's answers.
   - It leaves the two Bedrock key lines for the user, explains how to create them (`references/bedrock.md`), and waits for "done".
   - On the server path, the file is prepared on the user's computer and copied over (`chmod 600` on both).
6. **Harden before building:** remove the `delete-test-user` route as the README says.
7. **Build.** If the keys aren't in yet, build with placeholder credentials so the 8 minutes overlap with the user getting them. Run the build in the background and report progress.
8. **Prepare `data/opensearch`** (uid 1000 on Linux), then start with `docker compose --env-file local.env up -d`, with no `compose.override.yaml` yet.
   - Apache stays on `127.0.0.1`, so on the server path Twill is not reachable from outside while sign-up is open.
   - Check that all services are healthy. On any failure, look it up in `references/troubleshooting.md` first.
9. **Hand over** to `twill-first-setup`, which runs while Twill is still private. Return here afterwards for step 10.
10. **Server path only: go public** (`references/https.md`), after `twill-first-setup` has written `block-signup.conf`:
    - Ask the user for the certificate and key files (on their computer) and copy them to `data/apache/tls/` (`chmod 600` for the key).
    - Generate `data/apache/tls.conf` from `templates/tls.conf.head` plus the checked-out `settings/httpd.conf` vhost body, changed to `*:443` with the SSL lines added.
    - Write `compose.override.yaml` from the server template. It includes the block-signup mount, so sign-up is closed from the first public moment.
    - Recreate `twill-apache`.
    - Tell the user exactly which ports and sources to open in their firewall or security group (see "open questions").
    - Verify:
      - HTTP redirects to HTTPS.
      - The home page loads at `https://<host>`.
      - `POST /api/register` returns 403 from outside.
      - `/.well-known/oauth-protected-resource` reports `https://<host>`.
11. **Hand over** to `twill-connect-apps`.

### `twill-first-setup`

1. **Give the user a private way in.**
   - Own computer: `http://localhost`.
   - Server, with the agent on the user's computer: the agent starts an SSH tunnel (`ssh -N -L 8080:127.0.0.1:80 <host>`) in the background, and the user opens `http://localhost:8080`.
   - Server, with the agent running on the server: the agent gives the user that one-line tunnel command to run on their own computer.
2. **First account and workspace.** Ask the user to sign up (email is off by default, so the account works immediately) and to create a workspace with the **Personal** template. Explain that the assistant skill is written for it, and that other templates still work over MCP, just without a skill. The first LLM-backed action in the workspace also confirms Bedrock works.
3. **Other accounts.** Ask whether anyone else needs an account now. If so, the user creates it through the same private address with a temporary password, and that person changes it after their first sign-in.
4. **Workspace ID.** Ask the user to paste the workspace's browser address. Take the ID from `/w/<id>`.
5. **Close sign-up:**
   - Write `data/apache/block-signup.conf`.
   - Own computer: write `compose.override.yaml` from the local template and recreate `twill-apache`. Check that `POST /api/register` returns 403 and that sign-in still works.
   - Server: the public override written in deploy step 10 includes the block, so this happens as Twill goes public. Close the tunnel and return to deploy step 10.

   On the server path, Twill never becomes public without the block. On the own-computer path it's strongly recommended.
6. **Adding people later:** explain the README's two options, with and without email.
7. Then `twill-connect-apps`, with the MCP address.

### `twill-connect-apps`

1. Build the MCP address: `<origin>/scripts/llm-api/tools/mcp.php?workspace=<id>`. The origin is `https://<host>` on the server path and `http://localhost` on the own-computer path.
2. For each app the user chose (`references/apps.md`):
   - **Codex:** add an HTTP MCP server with that URL (`codex mcp add …`), sign in through the browser when asked, then check with a simple call such as `get_current_datetime`.
   - **Claude Code:** `claude mcp add --transport http twill <url>`, authenticate through `/mcp`, same check.
   - **Claude Desktop / claude.ai:**
     - Server path: walk the user through adding a custom connector with the URL. One connector per workspace; suggest a name like "Twill – Personal".
     - Own-computer path: add an `mcp-remote` entry to `claude_desktop_config.json`. The agent edits the file after showing the change. Node.js is required.
   - **ChatGPT (server path only):** walk the user through adding a custom MCP connector, and state the plan limits.
3. **Install the assistant skill** into each app:
   - Codex and Claude Code: the agent copies `skills/twill-assistant/` into the user-level skills folder.
   - Claude Desktop / claude.ai and ChatGPT: the agent builds `twill-assistant.zip` with the folder at the top level, then walks the user through the upload. It mentions turning on code execution in Claude, and that ChatGPT desktop and web each need their own upload.
4. **Test:** ask the user to open a new chat and ask *"What's open in my Twill?"*. Expect the skill to load and the tools to be called. Explain what an empty workspace looks like, and how to add first content: upload a document in the web app, or tell the assistant something to save.
5. **User guide:** `<!-- USER-GUIDE-URL: to be filled in -->`. Until the URL exists, the skill says a guide is coming and points to the README.
6. **Close with a summary:**
   - what was installed and where;
   - the URLs;
   - which files hold secrets;
   - how to restart Twill;
   - when the certificate expires (server path);
   - how to rerun this skill to connect another app or workspace.

### How we'll know it works

- **Server path:** a fresh agent session (ideally Codex, plus Claude Code) follows the skills from the entry URL on a fresh Linux machine, with no help beyond answering the agent's questions. Every place it hesitates, improvises or asks something the skills should have answered gets fixed in the skills.
- **Own-computer path:** the same, on a Mac with Docker. This also verifies `doc2pdf` under emulation on Apple Silicon.
- **MCP connection** to Codex, Claude Code and Claude Desktop is verified on both paths, and to ChatGPT if an eligible account is available.

## Calls made, for you to check

- **Assistant skill location and name.** The folder is `skills/twill-assistant/`, as you said. The file is currently at `skills/SKILL.md`, next to an empty `skills/twill-assistant-tools/`. Because the spec requires `name` to match the folder, I'll set `name: twill-assistant` in its frontmatter and leave the rest of the file untouched.
- **Skill folders.** The three deploy skills live in `.agents/skills/` with symlinks in `.claude/skills/`, not in `skills/`. `skills/` holds skills meant for end users' apps.
- **Personal template only** for the assistant skill.
- **The server stays private until sign-up is closed.**
  - Twill first starts with Apache on `127.0.0.1`. Accounts and the workspace are created through an SSH tunnel, and the public override, which includes the sign-up block, goes on only afterwards.
  - Rejected alternatives: limiting the firewall to the user's IP for the first run, which means two console changes for the user; and accepting a public window with sign-up open, where any account a stranger creates in that window survives the block.
- **The agent asks for the model family and region.** Neither family is pushed as the default. IDs per region prefix are verified when the skill is written, and an untested family is labelled.
- **Minimal `local.env` templates per model family,** rather than `local.env.example` with lines uncommented. This follows the tested approach: fewer lines for a non-expert to read.
- **No AWS console automation.** The agent explains the IAM steps in `references/bedrock.md`, and the user does them in the AWS console.
- **The README stays the reference.** The skills link to its sections and don't restate them, except where the test showed the README is missing something.

## Open questions (for the owner)

1. **Who can reach the server once sign-up is closed.** The choice is between two options:
   - an allow-list: the user's IP plus the published IP ranges of the hosted apps they chose;
   - open to the internet, which contradicts SECURITY.md and the README warning.

   This also decides whether those two documents change.
2. **Built-in sign-up control.** README says the Apache block is temporary: "a better one will be available in a few days". Is it coming before these skills ship?
3. **Test resources.**
   - Which fresh Linux VM, DNS name and certificate to use.
   - Which AWS keys.
   - Whether the Mac with Colima covers the own-computer path.
   - Whether a ChatGPT Business account is available.
   - Whether to test from a branch before main.
   - Whether to test Windows (WSL 2).
   - twill.contextminds.com is assumed off limits, since it holds migrated user data.

## Left to the builder

- Exact wording and order inside each `SKILL.md`, and how to split detail into `references/`.
- Current menu paths and commands for each app, checked against current documentation at build time: `codex mcp add`, Claude connectors and skill upload, ChatGPT connectors and skills, `mcp-remote` configuration.
- Disk-space requirement, measured on the test host.
- Whether the Linux own-computer path needs anything beyond the Docker Engine 28 note in the README.
- A short "updating Twill later" note, including regenerating `tls.conf`.

## Later

- `webUrl` in MCP tool results, and the skill text that tells agents to use it.
- User-guide URL.
- Assistant skills for the other templates.
- Fixes for the upstream issues these skills work around: the unused-family variables, the MCP origin default, the test-user route, and OpenSearch directory ownership. Once fixed, the matching skill steps get simpler.
