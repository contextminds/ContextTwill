# Twill deployment skills: design

Date: 2026-12-08. Revised: 2026-12-15 for built-in sign-up protection and LiteLLM (commit `ba652e0` and the README, SECURITY.md and `local.env.example` edits that follow it). Status: approved 2026-12-15, with scheduled backups and the upfront interview added at the owner's request.

## Intent

A person who is not an ops engineer should be able to tell their AI coding agent (Codex, Claude Code or similar) "install Twill" and end up with:

1. Twill running, either on a server with their own domain or on their own computer.
2. Twill connected to an LLM, by default through a LiteLLM gateway installed next to it.
3. Their account and first workspace in place, with sign-up protected by a key only they have.
4. Their AI apps connected to Twill's MCP endpoint for that workspace.
5. The Twill personal-assistant skill installed in each of those apps.
6. A pointer to the user guide. The URL doesn't exist yet, so this is a placeholder for now.

The agent explains every choice and setting in plain words and asks only for what it can't work out itself. It asks everything at the start, then works without interrupting the user until their own hands are needed.

Why: the 2026-12-02 test on twill.contextminds.com (`test-reports/DEPLOYMENT-TEST-2026-12-02.md`) showed that the README is enough for an expert agent, but only after about twenty workarounds a non-expert couldn't find. These skills put those workarounds where the agent will read them.

## Goals

- One entry point the user can hand to any agent as a URL.
- **Ask once, then work alone.** The agent gathers every answer, file and permission upfront and checks them while the user is still there. It interrupts later only when it can't be avoided.
- Both deployment paths, chosen by the agent asking at the start:
  - **Server**: a Linux machine with a DNS name the user controls, served over HTTPS by Twill's own Apache, using a certificate the user supplies.
  - **Own computer**: Docker on macOS, Windows (WSL 2) or Linux, served at `http://localhost`.
- A guided LLM connection. The agent asks how Twill should reach its LLM, in this order:
  1. **LiteLLM installed next to Twill (default).** The user brings one API key from an LLM provider.
  2. **A LiteLLM gateway the user already has.** The user brings its address and a key.
  3. **AWS Bedrock directly,** without a gateway.
- Every known roadblock from the test report handled up front, not discovered by failure.
- Connecting these AI apps:

  | App | Server path | Own-computer path |
  | --- | --- | --- |
  | Codex | yes | yes |
  | Claude Code | yes | yes |
  | Claude Desktop / claude.ai | custom connector | Claude Desktop only, through a local `mcp-remote` bridge |
  | ChatGPT | custom connector | not supported (told plainly) |

- Installing `skills/twill-assistant-tools` into each connected app.
- Skills usable by Codex (`.agents/skills/`) and Claude Code (`.claude/skills/`), following the Agent Skills format: a folder with `SKILL.md` that has `name` and `description` frontmatter.

## Non-goals

- Item links into the web app (`webUrl` in MCP results). This comes later, as a server change.
- The user-guide URL. A marked placeholder for now.
- Assistant skills for workspace templates other than Personal.
- Obtaining or renewing TLS certificates. The user brings `fullchain` and private-key files; the skill says what it needs and where they go.
- Caddy, Traefik or any other extra reverse proxy.
- Running LiteLLM as a shared gateway for other applications. The bundled one serves Twill only.
- AWS S3, Lambda, SMTP and other optional integrations. The skill mentions they exist and points to the README.
- Helper scripts. The skills are written instructions with template files (the user's choice).
- Upgrades. A short "updating later" note at most.
- Backup tooling. The agent recommends scheduled backups and points to the README, but the skills ship no backup script.

## Anti-goals

These would make it a failure even if Twill ends up running:

- The agent asks for API keys or other secrets in chat, or prints them back. The user types their secrets into a file. Secrets the agent generates go straight into files without being displayed.
- Twill is reachable from other machines while sign-up protection is off.
- LiteLLM is installed from a floating tag such as `latest`, or is reachable from other machines.
- The user runs up an LLM bill they didn't expect, because nobody told them Twill itself has no usage limit.
- The agent edits the user's account settings in Claude or ChatGPT itself. Uploads and connector setup in those apps are the user's clicks, guided by the agent.
- The skills drift from the README until they contradict it. Where they overlap, the skill cites the README section and adds only what the README lacks.
- An agent silently "improvises" around a failure the skill doesn't cover. The skills tell it to stop, explain, and ask.
- The user comes back after half an hour to find the agent waiting on a question it could have asked at the start.

## Constraints (facts the design rests on)

### Sign-up protection

- **`TWILL_PROTECTED_OPERATIONS_SIGN_UP=true` is set in `local.env.example`, not in Compose.** `compose.yaml` falls back to `false` (`compose.yaml:156`). An env file that leaves the line out starts Twill with open sign-up and no warning, so the skill's template must contain it.
- **`TWILL_PROTECTED_OPERATIONS_MASTER_KEY` must be non-blank** while protection is on, or the backend doesn't start. Twill doesn't limit attempts, so the key must be long and random (`openssl rand -hex 32`).
- **The first account** is created at `<origin>/register` with the master key. The sign-in page shows no sign-up link.
- **Other people** are invited from a workspace's team member list. With email off, the owner copies the invitation link and sends it privately. The invitee sets their own password and needs no master key.
- **The acceptance tests** use the master key from `local.env`, so protection stays on while they run.
- **SECURITY.md, as revised, still says to run Twill only on trusted networks,** because accounts have no LLM usage limit. Sign-up protection "does not make ContextTwill safe to expose to the public internet".

### LLM connection

- **`TWILL_BEDROCK_MODEL_FAMILY` selects the connection:** `claude` (the default), `openai` or `litellm`. The first two are direct Bedrock. The skill must set it to `litellm` explicitly.
- **Only the selected family needs settings.** The `unused.*` placeholder IDs from the test are no longer needed.
- **The build needs nothing from the user.** `docker compose config` passes with only the region, S3 emulator keys, Postgres password and SLA secret set, all of which the agent can fill in. `TWILL_AWS_REGION` is still required with LiteLLM, where it only serves the S3 emulator.
- **What Twill needs from LiteLLM:**
  - `TWILL_LITELLM_BASE_URL` ending in `/v1`, reachable from inside Twill's containers.
  - `TWILL_LITELLM_API_KEY` with access to both models.
  - Two model names, `basic` and `pro` unless changed with `TWILL_LITELLM_BASIC_MODEL_ID` and `TWILL_LITELLM_PRO_MODEL_ID`.
- **How Twill uses the two models** (`bedrock-model-config.php`):

  | Model | Used for | Reasoning effort |
  | --- | --- | --- |
  | `basic` | classifying questions, informational answers, document dates, document compression | `low` |
  | `pro` | the default chat model, deliverables, knowledge extraction from documents | `low` for default chat, `high` for the rest |

- **Twill calls only `POST /v1/responses`.** It sends base64 PDFs as `input_file`, function tools, and both streaming and non-streaming requests. It waits up to 900 seconds, so LiteLLM's timeout must not be shorter.
- **LiteLLM passes `/v1/responses` through natively for OpenAI and translates it for Anthropic, Bedrock Claude and Gemini** ([Responses API](https://docs.litellm.ai/docs/response_api)). Its documentation doesn't say whether PDF `input_file` items survive the translation.
- **Multi-step tool use is a risk on every provider, and is not yet verified:**
  - Twill replays only a fixed set of fields between tool calls (`BedrockResponsesInput::replayOutput`). Claude and Gemini attach signatures to their reasoning that LiteLLM expects back ([reasoning docs](https://docs.litellm.ai/docs/reasoning_content)). LiteLLM's `modify_params` setting avoids the resulting error for Claude.
  - For OpenAI models, Twill requests `reasoning.encrypted_content` on the direct Bedrock route but not through LiteLLM, while still replaying reasoning items with `store: false`. OpenAI may reject that.
- **Two acceptance tests cover part of this end to end:**
  - `chat.assistant` covers tool use with `pro`, the default chat model.
  - `ingestion.pdf-default` covers PDF input, but with `basic`, because the tests request that model explicitly (`scenarios.py:462`). Real uploads use `pro` with `high` effort, so that case needs its own check.

### LiteLLM itself

- **It was compromised twice in 2026.** On October 21, version 1.107.0 and the image tags `latest`, `main-latest` and `main-stable` carried malware that steals credentials, including LLM provider keys. The malicious image had a valid signature ([LiteLLM's incident report](https://docs.litellm.ai/blog/security-incident-oct-21-2026)). In March, two PyPI versions were affected.
- **LiteLLM's own quickstart Compose file uses `main-stable`,** so the skill can't send users to it.
- **A high-severity flaw published on 2026-12-05 affects versions before 1.112.2** (and 1.108.25 on the older line): any key holder can make the proxy send requests to arbitrary hosts ([GHSA-mr5r-2ffj-28wp](https://github.com/BerriAI/litellm/security/advisories/GHSA-mr5r-2ffj-28wp)).
- **Images can be pinned by digest and checked with keyless cosign** ([image security](https://docs.litellm.ai/docs/proxy/docker_image_security)). A signature alone proves only that LiteLLM's pipeline built the image.
- **Virtual keys, budgets and spend tracking need a Postgres database.** Without one, clients use the master key and `max_budget` isn't enforced ([quick start](https://docs.litellm.ai/docs/proxy/docker_quick_start)).
- **A key over its budget gets HTTP 422 `budget_exceeded`** ([budget errors](https://docs.litellm.ai/docs/proxy/budget_exceeded_errors)). Twill then reports "LiteLLM Responses request failed (HTTP 422)".
- **Health checks:** `/health/liveliness` and `/health/readiness` are free. `/health` sends a real, paid request to every model.
- **Memory:** LiteLLM suggests starting load tests at 4 GiB per worker. What one worker needs for a few Twill users is not documented and has to be measured.

### Direct Bedrock

- **Working IDs** in us-east-1 are the inference-profile IDs `us.openai.gpt-6-sol` and `us.openai.gpt-6-luna`, not bare `openai.*` IDs (report item 8). This is the only combination tested end to end so far.
- **Direct Claude** is written for Haiku 4.5, Sonnet 4.6 and Opus 4.7. The 5.5 generation rejects the parameters it sends (item 9).
- **The IAM user needs** `bedrock:InvokeModel` and `bedrock:InvokeModelWithResponseStream` (item 11). Only long-lived access keys work (item 10).

### MCP and OAuth

- **MCP address:** `<origin>/scripts/llm-api/tools/mcp.php?workspace=<workspaceId>`. Every tool runs in that workspace (`mcp.php:197`, `tool-service.php:371`). OAuth accepts a resource whose only query parameter is `workspace` (`oauth-authorization.php:39`). The README's MCP section doesn't mention the parameter.
- **The workspace ID** is in the web app's address after creating a workspace: `/w/<workspaceId>`.
- **OAuth origin:**
  - It comes from `MCP_OAUTH_PUBLIC_ORIGIN`, which `settings.php` copies into `mcp_oauth_public_origin`.
  - Plain `http` is accepted only for `localhost`, `127.0.0.1` and `[::1]`, and default ports are dropped (`oauth-http.php:25`).
  - So the server path must be HTTPS with `MCP_OAUTH_PUBLIC_ORIGIN=https://<host>` set explicitly. `compose.yaml`'s default would give `https://<host>:80`.
- **OAuth redirect URIs** must be `https`, or `http` on a loopback host (`oauth-clients.php:5`). Local clients and `mcp-remote` qualify.
- **Workspace templates:** board, clinic-rules-compliance-2, personal, product-dev and school. The assistant skill is the Personal template's in-app system prompt, adapted for outside apps, so the agent recommends the Personal template.

### Host and deployment

- **`DELETE /api/delete-test-user`** needs no login and is guarded by a public password. The README says to remove the route from `SecretService.scala` before building. It's still present (`SecretService.scala:22`).
- **`twill-doc2pdf` is pinned to `linux/amd64`.** It runs under emulation on Apple Silicon, so it's slower but should work. Not yet verified.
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
- **The bare IP is still served over HTTP** by the default vhost (item 16). The firewall allow-list covers it.
- **`data/`, `local.env` and `compose.override.yaml` are in `.gitignore`,** so LiteLLM's files can live under `data/litellm/`.
- **Backups:**
  - All of Twill's data is under the data folder, so a snapshot of it plus a PostgreSQL dump is enough. `local.env` and `compose.override.yaml` sit outside it and are needed too.
  - A plain copy of a running Twill isn't a snapshot. PostgreSQL and OpenSearch files can be inconsistent, and the backend overwrites graph files in place.
  - Copying the folder of a stopped Twill worked for the 2026-12-02 migration. On 2026-12-14, a dump plus a copy with services stopped took about 95 seconds of downtime. Restoring from the dump hasn't been tested.

### Outside apps

- **Claude Desktop, claude.ai and ChatGPT connect from their providers' clouds.** The server must accept their published IP ranges. On the own-computer path they can't reach `localhost`.
  - Anthropic lists `160.79.104.0/21` and `153.61.208.0/20` ([IP addresses](https://platform.claude.com/docs/en/api/ip-addresses)).
  - OpenAI publishes a JSON list for ChatGPT connectors that changes over time ([IP egress ranges](https://developers.openai.com/api/docs/guides/ip-addresses)).
- **Claude skills** are uploaded as a ZIP whose top level is the skill folder (Claude's help page allows 200 characters for the description, and ours is longer, so `apps.md` has a short one to fall back on), via Customize → Skills → "+" → Upload, and they appear in both web and desktop. They require code execution to be turned on. Menu names change often, so the skill describes the goal and names the current path as a hint.
- **ChatGPT skills** are available on Business, Enterprise, Edu and Healthcare plans. Desktop and web need separate uploads. Custom MCP connectors need Business, Enterprise or Edu too, and on Business only an admin can create them (checked 2026-12-15). The skill says so in the interview.
- **Codex** loads skills from `.agents/skills/` (repository) and `~/.agents/skills/` (user). Claude Code loads them from `.claude/skills/` and `~/.claude/skills/`.
- **Agent Skills spec:** `name` must match the folder name ([specification](https://agentskills.io/specification)).

## Approaches considered

**How the skills do the work**

| Option | Trade-off | Decision |
| --- | --- | --- |
| Written skills plus template files | Agents adapt to whatever machine they find, and there's no new code to maintain. Weaker agents may improvise. | **Chosen** |
| Skills plus helper scripts (`preflight.sh`, `make-env.sh`, …) | Repeatable and testable, but the scripts must cope with every distribution and with macOS and Windows shells, and they become product code. | Rejected |

**How Twill reaches its LLM**

| Option | Trade-off | Decision |
| --- | --- | --- |
| LiteLLM as the default, with an existing gateway and direct Bedrock as alternatives | Works with most LLM providers, and can cap spending. Adds two containers and a dependency with a poor security record this year. | **Chosen** (the user's decision) |
| Direct Bedrock as the default | Fewer parts, and tested. Needs an AWS account with IAM setup, which is the hardest step for a non-expert. | Kept as the third option |

**How the bundled LiteLLM is set up**

| Option | Trade-off | Decision |
| --- | --- | --- |
| With its own small Postgres | Allows a virtual key with a monthly budget, which is the only spending cap available, since Twill has none. One more container. | **Chosen** |
| Config file only, no database | Simplest, but Twill would hold LiteLLM's master key, and nothing would limit spending. | Rejected |
| A database inside Twill's Postgres | Saves a container, but mixes a third-party tool into Twill's data and backups. | Rejected |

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

### How secrets move

- **Secrets the agent generates** (Postgres, SLA, S3 emulator, Twill master key, LiteLLM master, salt and virtual keys) are written directly into files on the target, never displayed.
- **Secrets the user brings** (a provider key, a gateway key, or AWS keys) go into one small file the agent prepares, `~/twill-install/llm-credentials.env`, with only the lines needed and a comment on where to get each value. The user fills it in during the interview.
- **On the server path,** that file is on the computer the agent runs on. When the agent works over SSH, it copies the file over with `scp`, moves the values into place, and deletes both copies. The user then never edits files on a server.
- **The Twill master key** is the one generated secret the user needs. On their own computer, the agent names the line in `local.env`. On the server path, it saves the key to a file on the user's computer without showing it. Either way, it asks the user to store the key in a password manager, and the extra file is then deleted.

### Three phases

1. **Ask and check, with the user.** One message asks everything. The agent runs read-only checks on the answers, then sends one list of what to prepare: the credentials file, the firewall addresses, and anything the checks found missing or wrong. When the user says it's done, the agent checks again. Then it says it has what it needs, about how long it will take, and what it will need at the end.
2. **Work alone.** Prerequisites, build, LLM connection, HTTPS, start and verification.
3. **Finish together.** What only the user can do, because it needs a running Twill or their own accounts: signing up, creating the workspace, signing in from their AI apps, and uploading the skill.

**During phase 2 the agent doesn't ask; it decides and records.**

- It follows the answers and the defaults in the skills, and notes each decision in the log.
- If one part is blocked, it finishes every part that doesn't depend on it, then asks all open questions in one message.
- It interrupts only when:
  - the LLM key is rejected or has no billing;
  - continuing would delete or overwrite something the user already had;
  - a security check fails, such as open sign-up or an image that doesn't match its digest;
  - it would cost more or change more than the user agreed to;
  - a failure isn't covered by the skills.

**What the interview asks** (`references/interview.md`). Every question has a suggested answer where one exists, so the user can reply "defaults" to most of it:

| Topic | Questions | Suggested answer |
| --- | --- | --- |
| Where | Server or this computer? For a server: SSH address, DNS name, and where the certificate and key files are | This computer, unless others need access or ChatGPT is wanted |
| Who | For a server: the IP addresses of everyone who will use Twill | The user's own, which the agent looks up |
| AI apps | Which of the four? For ChatGPT, which plan? | The app the agent runs in, plus Claude Desktop or ChatGPT if used |
| LLM | Connection, provider, the two models, monthly limit. For a gateway: model names. For Bedrock: region and model family | LiteLLM, OpenAI, the suggested pair, $20 a month |
| Permission | One yes for: installing software with administrator rights, the paid test calls, installing the assistant skill into Codex or Claude Code, and changing Claude Desktop's configuration | Yes |

**What the user prepares in the same phase:**

- The LLM key in `llm-credentials.env`.
- For a server: firewall ports 80 and 443 opened to the list the agent gives them.
- On macOS or Windows: Docker Desktop, Colima or OrbStack running with enough memory.
- If `sudo` asks for a password, the one block of commands that needs it. The agent can't type passwords.
- Approval for the agent's commands. Codex and Claude Code may ask before running commands, which would also interrupt the work. The agent says which kinds are coming (`docker`, `git`, `ssh`, `scp`), so the user can allow those for the session.

**What the agent checks before the user leaves:** SSH and `sudo`, OS, memory and disk, whether Docker is present, an existing checkout, DNS, whether the certificate covers the name, matches its key and is still valid, whether the ports are reachable, and whether the LLM provider accepts the key for a paid request.

**The answers file.** Answers and decisions, never secrets, go into `~/twill-install/answers.md` on the computer the agent runs on. All four skills read it first, so nothing is asked twice, and a new session can continue after an interruption. A skill started on its own asks only for what the file lacks.

### Files

```
install-instructions-for-llm.md          entry point, read by URL
.agents/skills/
  twill-deploy/
    SKILL.md                             the three phases, prerequisites, local.env, build, start, verify
    references/
      interview.md                       every question, what the user prepares, and the checks before they leave
      platforms.md                       per-OS prerequisites (AL2023, Ubuntu/Debian, other Linux, macOS, Windows/WSL)
      https.md                           server path: DNS, certificate files, generating tls.conf, MCP origin, firewall allow-list
      troubleshooting.md                 known failures, with symptoms and fixes
    templates/
      answers.md                         the answers file, with every field the four skills use
      local.env                          the required settings, sign-up protection on, LLM lines left for twill-connect-llm
      override.server.yaml               ports, MCP origin, TLS mounts
      tls.conf.head                      mod_ssl loading, Listen 443, redirect vhost; the agent appends the 443 vhost
  twill-connect-llm/
    SKILL.md                             the three options, setup, checks; can be rerun to change provider, key or budget
    references/
      providers.md                       per provider: where to get a key, suggested basic/pro models, LiteLLM settings, test status
      bedrock.md                         IAM user and permissions, model access, IDs per region
    templates/
      override.litellm.yaml              litellm and litellm-db services, image pinned by digest
      litellm-config.yaml                basic and pro, keys read from the environment
      llm-credentials.env                the user's keys, one section per connection option
      check-request.json                 small request with a one-page PDF, for the quick check
  twill-first-setup/
    SKILL.md                             first account, workspace (Personal), inviting others
  twill-connect-apps/
    SKILL.md                             MCP address, per-app connection, assistant-skill install, user-guide pointer, backup advice
    references/
      apps.md                            per-app steps: Codex, Claude Code, Claude Desktop/claude.ai, ChatGPT
.claude/skills/                          symlinks to the four folders above, for Claude Code
skills/twill-assistant-tools/
  SKILL.md                               the user's assistant skill, for outside apps
```

The two `override.*.yaml` files are fragments. The agent merges the ones it needs into a single `compose.override.yaml`, the file the README already uses for local changes.

Each `SKILL.md` stays short (under about 300 lines) and points to `references/` for detail, so agents load only what the current step needs.

### Entry point: `install-instructions-for-llm.md`

The user's prompt is, for example: *"Follow https://github.com/contextminds/ContextTwill/blob/main/install-instructions-for-llm.md and install Twill for me."* The file:

1. States what will happen, about how long it takes (the builder measures this in the test runs), and what the user will need:
   - an API key from an LLM provider, with billing set up, or one of the two alternatives;
   - for the server path, a Linux server with SSH access, a DNS name and a certificate.
2. Says plainly that LLM use costs money, that Twill has no usage limit of its own, and that the default setup adds a monthly cap.
3. Lays down the ground rules that apply throughout:
   - never ask for secrets in chat, and never display them;
   - ask everything at the start, then work without interrupting (see "Three phases");
   - say what each step does as it runs, without waiting for a reply;
   - stop and ask when something fails that the skills don't cover;
   - keep a short running log in `~/twill-install/answers.md`.
4. Tells the agent to clone the repository on the machine it runs on (a shallow clone is fine) and continue with `.agents/skills/twill-deploy/SKILL.md`. Agents that load skills automatically will find them. Others read the file directly.

### `twill-deploy`

1. **Ask everything** (phase 1), following `references/interview.md`. If the user wants ChatGPT on their own computer, say ChatGPT needs the server path and let them choose again.
2. **Check everything** (phase 1). As well as the checks above:
   - RAM available to Docker: 6 GiB for Twill (README), plus the bundled LiteLLM. Until measured, the skill asks for 8 GiB in total.
   - Free disk space: the builder measures this from the test host.

   Phase 2 starts here.
3. **Install prerequisites** from `references/platforms.md`:
   - git, Docker Engine, a current Compose, and buildx 0.17 or later;
   - `docker` group membership, then a fresh login;
   - persistent `vm.max_map_count`.

   On macOS and Windows this was settled in phase 1.
4. **Get the code** on the target: `git clone`. An existing checkout was found in phase 1, and the user said what to do with it.
5. **Write `local.env`** from the template (`chmod 600`). The agent generates every secret in it, including the master key, and sets the hostname and protocol. `TWILL_PROTECTED_OPERATIONS_SIGN_UP=true` is always present. The region is `us-east-1` unless the user chose Bedrock.
6. **Harden before building:** remove the `delete-test-user` route as the README says.
7. **Build in the background.** It needs nothing from the user, so it overlaps with the next two steps.
8. **Connect the LLM:** run `twill-connect-llm`.
9. **Server path only: prepare HTTPS** (`references/https.md`):
   - Copy the certificate and key files to `data/apache/tls/` (`chmod 600` for the key).
   - Generate `data/apache/tls.conf` from `templates/tls.conf.head` plus the checked-out `settings/httpd.conf` vhost body, changed to `*:443` with the SSL lines added.
   - Merge `override.server.yaml` into `compose.override.yaml`.

   The firewall was opened in phase 1. If the user said then that the certificate or DNS name isn't ready, leave this step out. Twill starts on `127.0.0.1` only, and the agent returns here later.
10. **Start.** Prepare `data/opensearch` (uid 1000 on Linux), then `docker compose --env-file local.env up -d`. On any failure, look it up in `references/troubleshooting.md` first.
11. **Verify:**
    - All services are healthy.
    - `/scripts/runtime-config.php` reports `signUp: true`. Then a sign-up attempt without the key returns 403. If it doesn't, stop Twill at once: sign-up is open, and the attempt has created an account.
    - Server path: the home page loads at `https://<host>`, HTTP redirects to HTTPS, and `/.well-known/oauth-protected-resource` reports `https://<host>`.
    - LLM: the end-to-end check in `twill-connect-llm`.
12. **Prepare the handover:** build the skill ZIP if a chat app needs it, and collect any open questions. Then start phase 3 with `twill-first-setup` and `twill-connect-apps`.

**Firewall allow-list (server path).** This follows SECURITY.md. The allowed sources are:
- the user's own IP, and those of other people who will use Twill;
- Anthropic's published ranges, if the user connects Claude;
- OpenAI's published list, if the user connects ChatGPT. It changes, so the skill says it needs refreshing.

If the hosting provider has no firewall, the agent enforces the same list on the server. `ufw` and `firewalld` don't filter ports published by Docker, so `twill-firewall.service` adds rules to Docker's own `DOCKER-USER` chain and restores them after a restart. Only incoming connections are filtered, and Twill is published on IPv4 only.

The skill explains how to update the rule when the user's IP changes. If the user wants Twill open to everyone, the agent explains SECURITY.md's warning and leaves that decision and change to them.

### `twill-connect-llm`

The choices and the key come from the interview (phase 1), and everything from "Write the files" on runs in phase 2. Run on its own, the skill asks only for what `answers.md` lacks.

**Option 1: LiteLLM next to Twill (default)**

1. **Pick a provider.** Suggest OpenAI first, because LiteLLM passes Twill's requests through to it without translation. Offer Anthropic, Google Gemini and AWS Bedrock as well. `references/providers.md` states which ones have passed the end-to-end check, and the agent says so when one hasn't.
2. **Pick the two models.** Propose a pair from `references/providers.md`: a cheaper, faster one as `basic` and a stronger one as `pro`. Explain what each does and roughly what it costs, with a link to the provider's price page. Both should read PDFs natively.
3. **Set a monthly limit.** Ask how much the user wants to spend per month at most. Explain that Twill stops answering and processing documents when the limit is reached, and how to raise it.
4. **Get the provider key.** Walk the user through creating a key in the provider's console, with billing set up, and suggest a spending limit there too. The user puts the key in `llm-credentials.env`. The agent checks it at once: the provider's free model list shows whether the key works and both models are available to it, and one tiny paid request shows whether the account has credits. The model list alone isn't enough, because it also works on an account without credits. Phase 2 still runs the quick check as early as it can.
5. **Write the files** under `data/litellm/`:
   - `litellm.env` (`chmod 600`): generated master key, salt key and database password, plus the provider key.
   - `config.yaml`: `basic` and `pro`, with `os.environ/…` references and no secrets.
   - Merge `override.litellm.yaml` into `compose.override.yaml`. It adds `litellm` and `litellm-db` on Twill's network. Twill reaches LiteLLM at `http://litellm:4000/v1`. Port 4000 is published on `127.0.0.1` only, for the admin page.
6. **Check the image** before the first start. The template pins one release by digest. If cosign is available, verify the signature too. The agent never swaps in another tag or a newer version on its own.
7. **Start LiteLLM** (`docker compose --env-file local.env up -d litellm-db litellm`) and wait for `/health/readiness`.
8. **Create Twill's key:** a virtual key limited to `basic` and `pro`, with the monthly budget. Write it straight into `local.env` together with `TWILL_BEDROCK_MODEL_FAMILY=litellm` and the base URL.
9. **Quick check:** send each model one `/v1/responses` request with Twill's key, using the prepared request file. It contains a one-page PDF and asks for a fact from it, with the effort Twill uses: `low` for `basic`, `high` for `pro`. This catches a wrong key, missing billing, a wrong model name or a model that can't read PDFs, before Twill starts. Then confirm that LiteLLM recorded a cost above zero. If it doesn't know a model's price, the budget can't work, and the agent says so.

**Option 2: an existing LiteLLM gateway**

1. The user puts the gateway's address and a key in `llm-credentials.env`, and tells the agent the two model names.
2. The agent checks that the address ends in `/v1` and is reachable from inside a container. `localhost` there means the container itself, so a gateway on the same machine needs another address.
3. Run the same quick check, then write the settings to `local.env`. Suggest a budget on that key.

**Option 3: AWS Bedrock directly**

1. Ask for the region and the model family (OpenAI or Claude on Bedrock).
2. Walk the user through the IAM user, its permissions and model access (`references/bedrock.md`). The two AWS keys go through `llm-credentials.env`.
3. Write the family, the keys and the verified model IDs to `local.env`. Suggest an AWS Budgets alert, since this route has no cap. There is no quick check here; the end-to-end check below is the first real call.

**End-to-end check, for all three options, once Twill runs**

For LiteLLM, the quick check covered the models. This one covers Twill's use of them. Run two of Twill's own acceptance tests: `--test chat.assistant --test ingestion.pdf-default`. They make real, paid calls, which the user agreed to in the interview. They create and remove their own accounts and data. If one fails, the agent finishes the rest of the installation, then says what won't work (the assistant, or document processing) and offers another model or provider.

**Rerunning** the skill on a working installation changes the provider, models, key or budget, and repeats the checks.

### `twill-first-setup`

Steps 1 to 3 are one message, so the user does them in one go and comes back with the address.

1. **First account.** Help the user find their master key, then send them to `<origin>/register` to sign up with it. Email is off by default, so the account works immediately.
2. **First workspace.** Ask them to create one with the **Personal** template. Explain that the assistant skill is written for it, and that other templates still work over MCP, just without a skill.
3. **Workspace ID.** Ask the user to paste the workspace's browser address. Take the ID from `/w/<id>`.
4. **Other people.** If the interview named anyone else, explain inviting them from the workspace's team member list: copy the invitation link and send it privately, because whoever opens it first sets the password. On the server path, their IP is already on the allow-list. Recommend invitations over sharing the master key.
5. Continue with `twill-connect-apps`.

### `twill-connect-apps`

The agent does its own part for every app first. Then one message lists everything the user has to click, app by app.

1. Build the MCP address: `<origin>/scripts/llm-api/tools/mcp.php?workspace=<id>`. The origin is `https://<host>` on the server path and `http://localhost` on the own-computer path.
2. For each app the user chose (`references/apps.md`):
   - **Codex:** add an HTTP MCP server with that URL (`codex mcp add …`), sign in through the browser when asked, then check with a simple call such as `get_current_datetime`.
   - **Claude Code:** `claude mcp add --transport http twill <url>`, authenticate through `/mcp`, same check.
   - **Claude Desktop / claude.ai:**
     - Server path: walk the user through adding a custom connector with the URL. One connector per workspace; suggest a name like "Twill – Personal".
     - Own-computer path, Claude Desktop only: add an `mcp-remote` entry to `claude_desktop_config.json`. The agent edits the file after showing the change. Node.js is required.
   - **ChatGPT (server path only):** walk the user through adding a custom MCP connector, and state the plan limits.
3. **Install the assistant skill** into each app:
   - Codex and Claude Code: the agent copies `skills/twill-assistant-tools/` into the user-level skills folder.
   - Claude Desktop / claude.ai and ChatGPT: the agent builds `twill-assistant-tools.zip` with the folder at the top level, then walks the user through the upload. It mentions turning on code execution in Claude, and that ChatGPT desktop and web each need their own upload.
4. **Test:** ask the user to open a new chat and ask *"What's open in my Twill?"*. Expect the skill to load and the tools to be called. Explain what an empty workspace looks like, then have the user add first content by uploading a real document in the web app. This is also the first full run of document processing with `pro`.
5. **User guide:** `<!-- USER-GUIDE-URL: to be filled in -->`. Until the URL exists, the skill says a guide is coming and points to the README.
6. **Recommend scheduled backups.** Explain that nothing is backed up by default, and recommend a daily schedule, following the README's Backups section: a PostgreSQL dump plus a snapshot of the data folder, together with `local.env` and `compose.override.yaml`. Suggest the hosting provider's disk snapshots on the server path, and stopping Twill briefly for the copy where snapshots aren't available. Advise keeping a copy on another machine. Offer to help set it up, and change nothing without the user's yes.
7. **Close with a summary:**
   - what was installed and where;
   - the URLs, including LiteLLM's admin page (`http://localhost:4000/ui`, on the server path through an SSH tunnel the agent explains);
   - the monthly LLM limit and how to change it;
   - which files hold secrets;
   - whether backups are scheduled, and where they go;
   - how to restart Twill;
   - when the certificate expires (server path);
   - how to rerun the skills to connect another app or workspace, or to change the LLM.

### How we'll know it works

- **Server path:** a fresh agent session (ideally Codex, plus Claude Code) follows the skills from the entry URL on a fresh Linux machine, with no help beyond answering the agent's questions. The session's questions are counted: none between the end of phase 1 and the start of phase 3, unless one of the listed exceptions applies. Every place it hesitates, improvises or asks something the skills should have answered gets fixed in the skills.
- **Own-computer path:** the same, on a Mac with Docker. This also verifies `doc2pdf` under emulation on Apple Silicon.
- **LLM connection:** bundled LiteLLM with OpenAI must pass the end-to-end check before release. Every other provider is listed as "not tested" until it passes.
- **Budget:** a key with a very small limit is actually refused, and Twill's error is the one `troubleshooting.md` describes.
- **MCP connection** to Codex, Claude Code and Claude Desktop is verified on both paths, and to ChatGPT if an eligible account is available.

## Calls made, for you to check

- **LiteLLM gets its own Postgres,** so that Twill's key can have a monthly budget. The alternative is simpler but has no spending cap.
- **LiteLLM is pinned to one release by digest,** chosen by us when the skills are written and changed only by a commit to this repository. Someone has to bump it when LiteLLM publishes security fixes.
- **OpenAI is the suggested provider** for the bundled LiteLLM, for technical reasons only: its route needs no translation. The user can pick another.
- **The server is limited to an allow-list.** You hadn't answered this one, but SECURITY.md was just revised and still says not to expose Twill to the public internet, so the skill follows it.
- **No private first stage, and no SSH tunnel to create accounts.** Sign-up needs the master key from the first start, so the earlier two-stage start is gone, and so are `block-signup.conf` and temporary passwords for other people.
- **Workspace creation stays open** to signed-in users, as in `local.env.example`.
- **Two messages at the start:** the questions, then one list of what to prepare, because the credentials file and the firewall addresses depend on the answers. Phase 3 also takes two: one for the account and workspace, one for the apps, because the apps need the workspace's address.
- **$20 a month** as the suggested LLM limit. It's only a starting point; we have no usage data yet.
- **A separate `twill-connect-llm` skill,** so the user can change provider or budget later without touching the deployment.
- **Assistant skill.** It stays at `skills/twill-assistant-tools/`, where you committed it. Two edits are needed:
  - `name: twill-personal-assistant` becomes `twill-assistant-tools`, to match the folder.
  - The overview limits are out of date. The skill says 100 items at most, but the tool now returns up to 500, with a lean view above 100. The paragraph gets the new text from the in-app Personal prompt.
- **Personal template only** for the assistant skill.
- **Skill folders.** The four deployment skills live in `.agents/skills/` with symlinks in `.claude/skills/`. `skills/` holds skills meant for end users' apps.
- **The README stays the reference.** The skills link to its sections and don't restate them, except where the test showed the README is missing something.

## Open question (for the owner)

**Test resources:**
- A fresh Linux VM with a DNS name. Suggested: a new EC2 instance as `twill-test.contextminds.com`, covered by the existing wildcard certificate until 2027-01-12, with 16 GiB of RAM because of the bundled LiteLLM.
- An OpenAI API key with a small budget for the default path, and optionally an Anthropic key. The existing AWS keys cover direct Bedrock.
- Whether the Mac with Colima (16 GiB) covers the own-computer path.
- Whether a ChatGPT Business account is available, and a Windows machine. Without them, those parts ship marked as untested.
- Whether to test from a branch before main.
- twill.contextminds.com is a fresh machine since 2026-12-15, set aside by the owner for this test.

## Left to the builder

- Exact wording and order inside each `SKILL.md`, and how to split detail into `references/`.
- The LiteLLM release and digest to pin: past the October incident, at least a week old, with every published security fix, and signed with the current keyless scheme.
- Container hardening for LiteLLM, starting from its own Compose file (read-only root, dropped capabilities), and its timeout settings.
- The exact request that creates a virtual key with both a model list and a budget. The documentation shows the two separately.
- Suggested `basic` and `pro` models per provider, and the LiteLLM settings each needs (`modify_params`, `drop_params`), checked by test.
- Current menu paths and commands for each app, checked against current documentation: `codex mcp add`, Claude connectors and skill upload, ChatGPT connectors and skills, `mcp-remote` configuration.
- Memory and disk requirements, measured on the test host with LiteLLM running.
- Whether the Linux own-computer path needs anything beyond the Docker Engine 28 note in the README.
- A short "updating Twill later" note, including regenerating `tls.conf`.

## Later

- `webUrl` in MCP tool results, and the skill text that tells agents to use it.
- User-guide URL.
- Assistant skills for the other templates.
- Upstream fixes that would simplify the skills:
  - the MCP origin default for HTTPS;
  - the `delete-test-user` route;
  - OpenSearch directory ownership;
  - `compose.yaml` defaulting sign-up protection to off;
  - encrypted reasoning on the LiteLLM route, if the `chat.assistant` check shows it's needed;
  - the `?workspace=` parameter missing from the README's MCP section.
