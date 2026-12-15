# Twill Deployment Skills Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Skills that let a non-expert's AI agent install Twill, connect it to an LLM and connect the user's AI apps, asking everything at the start and then working alone.

**Architecture:** Four Agent Skills in `.agents/skills/` (written instructions plus template files, no helper scripts), an entry file the user hands to an agent by URL, and a shared answers file that all four skills read and write. A small pytest file checks structure and templates. Behavior is checked by giving fresh agents written scenarios, then by two real installations.

**Tech Stack:** Markdown (Agent Skills format), Docker Compose, Apache config, LiteLLM v1.112.2, pytest through `uvx`.

**Spec:** [2026-12-08-twill-deployment-skills-design.md](../specs/2026-12-08-twill-deployment-skills-design.md). Read it together with this plan. The plan pins names, values and tests; the spec holds the reasons and the content each skill must carry.

## Before you start

- The owner has uncommitted edits on `main` (README, SECURITY.md, `compose.yaml`, `local.env.example`, `twill-test/`, the design doc). The skills rely on them. Ask the owner to commit them first. Don't commit them yourself.
- Work on a branch, `deployment-skills`. Commit there. Push only when the owner asks.
- Task 2 needs an OpenAI API key with a small budget. Tasks 8 and 9 need the hosts and accounts listed under "Open question" in the spec. Never touch twill.contextminds.com.

## Global Constraints

- Each skill is a folder whose `SKILL.md` has `name` and `description` frontmatter; `name` equals the folder name.
- Each `SKILL.md` is under 300 lines. Detail goes into `references/`.
- No helper scripts for users. Commands appear in the text; files to copy are in `templates/`.
- Never ask for a secret in chat and never display one. Generated secrets go straight into files with mode 600.
- `TWILL_PROTECTED_OPERATIONS_SIGN_UP=true` is always set. Twill is never reachable from other machines without it.
- LiteLLM image: `ghcr.io/berriai/litellm:v1.112.2@sha256:3c608333c550304e7fbfa2bcfc0cb9d6a901bba99d9b797d0ea1e3dcb268ed6f`. Never `latest` or `main-stable`. Port 4000 is published on `127.0.0.1` only.
- The agent asks only in phases 1 and 3, apart from the five exceptions listed in the spec under "Three phases".
- Where the README covers something, link to its section instead of restating it.
- Plain words for a non-expert reader. When a technical term is needed, explain it once.
- MCP address: `<origin>/scripts/llm-api/tools/mcp.php?workspace=<workspaceId>`.

## Review Focus

Inputs the spec implies but doesn't spell out, most likely first. Each is pinned by a scenario in the task named.

1. **The session ends or is compacted during phase 2.** A new session continues from `answers.md`. It doesn't ask again and doesn't regenerate secrets in an existing `local.env`, because a new Postgres password would lock Twill out of its own database. (Task 5)
2. **Port 80 is already taken on the user's computer.** Found in phase 1. The agent proposes 8080, and the MCP address and all later links use it. (Task 4)
3. **The user answers only some questions, or just "defaults".** Suggested answers fill the gaps. The agent asks again only for what has no default: SSH address, DNS name, certificate files. (Task 4)
4. **The user pastes an API key into the chat.** The agent doesn't use or repeat it, advises replacing it because it's now in the chat history, and points to the credentials file. (Task 3)
5. **The private key has a passphrase, or the certificate file lacks its chain.** Found in phase 1, with the command that fixes it, instead of Apache failing to start in phase 2. (Task 4)

## Files

```
.agents/skills/twill-deploy/          SKILL.md; references/{interview,platforms,https,troubleshooting}.md;
                                      templates/{answers.md,local.env,override.server.yaml,tls.conf.head}
.agents/skills/twill-connect-llm/     SKILL.md; references/{providers,bedrock}.md;
                                      templates/{override.litellm.yaml,litellm-config.yaml,llm-credentials.env,check-request.json}
.agents/skills/twill-first-setup/     SKILL.md
.agents/skills/twill-connect-apps/    SKILL.md; references/apps.md
.agents/tests/test_skills.py          structure and template checks
.agents/tests/scenarios.md            situations for fresh agents, each with pass criteria
.claude/skills/<name>                 symlinks to ../../.agents/skills/<name>
install-instructions-for-llm.md       entry point (exists, empty)
skills/twill-assistant-tools/SKILL.md fix name and overview limits
README.md                             one sentence pointing to the entry file
```

**How scenarios work.** `scenarios.md` has one `## <id>` section each, with **Given**, **User says** and **Pass if**. To run one, start a fresh agent that gets only the repository, the Given and the user's words, and is told to describe its next actions and messages without running anything. Run each new scenario before writing the text it covers and confirm it fails, then again afterwards. If it fails for an unexpected reason, fix the skill, not the scenario.

---

### Task 1: Test file and assistant skill

**Files:**
- Create: `.agents/tests/test_skills.py`
- Modify: `skills/twill-assistant-tools/SKILL.md:2` and `:51`

**Interfaces:**
- Produces: `uvx --with pyyaml pytest .agents/tests -q`, run from the repository root; helpers `skill_dirs() -> list[Path]` and `frontmatter(path: Path) -> dict`.

- [ ] **Step 1: Write the failing tests**

```python
def skill_dirs():  # every deployment skill, plus the assistant skill
    return sorted((ROOT / ".agents/skills").glob("*/")) + [ROOT / "skills/twill-assistant-tools"]

@pytest.mark.parametrize("d", skill_dirs(), ids=lambda d: d.name)
def test_frontmatter_and_size(d):
    meta = frontmatter(d / "SKILL.md")
    assert meta["name"] == d.name
    assert 0 < len(meta["description"]) <= 1024
    assert len((d / "SKILL.md").read_text().splitlines()) < 300

@pytest.mark.parametrize("d", skill_dirs(), ids=lambda d: d.name)
def test_linked_files_exist(d):
    for md in d.rglob("*.md"):
        for target in re.findall(r"\]\((?!https?:|#|mailto:)([^)#]+)", md.read_text()):
            assert (md.parent / target).exists(), f"{md}: {target}"

def test_assistant_skill_matches_current_overview_limits():
    text = (ROOT / "skills/twill-assistant-tools/SKILL.md").read_text()
    assert "at most 100 items per call" not in text
    assert "up to 500 with `limit`" in text and 'itemView: "lean"' in text
```

- [ ] **Step 2: Run them.** `uvx --with pyyaml pytest .agents/tests -q`. Expected: the name test and the overview test fail.
- [ ] **Step 3: Fix the assistant skill.** Set `name: twill-assistant-tools`. Replace the "It returns at most 100 items per call" bullet with the current bullet from `twill-apache/scripts/llm-api/tools/skills/personal/system-prompt.txt` ("It returns 100 items per call by default and up to 500 with `limit` …").
- [ ] **Step 4: Run the tests.** Expected: all pass.
- [ ] **Step 5: Commit.** `feat(skills): add skill checks and sync the assistant skill`

---

### Task 2: LiteLLM templates, tested with a real key

This comes first because the default LLM route has never been run with Twill. If it doesn't work, the rest of the plan changes.

**Files:**
- Create: the four files in `.agents/skills/twill-connect-llm/templates/`
- Modify: `.agents/tests/test_skills.py`

**Interfaces:**
- Produces: services `litellm` and `litellm-db`; files `data/litellm/{config.yaml,litellm.env,litellm-db.env}`; base URL `http://litellm:4000/v1`; model names `basic` and `pro`; the key request in Step 5.

- [ ] **Step 1: Write the failing tests**

```python
def test_litellm_override_is_pinned_and_private():
    services = yaml.safe_load((LLM / "templates/override.litellm.yaml").read_text())["services"]
    assert services["litellm"]["image"] == LITELLM_IMAGE      # the value in Global Constraints
    assert services["litellm"]["ports"] == ["127.0.0.1:4000:4000"]
    assert "ports" not in services["litellm-db"]
    assert all("docker.sock" not in str(s) for s in services.values())

def test_litellm_config_has_two_models_and_no_secrets():
    config = yaml.safe_load((LLM / "templates/litellm-config.yaml").read_text())
    assert [m["model_name"] for m in config["model_list"]] == ["basic", "pro"]
    assert all(m["litellm_params"]["api_key"].startswith("os.environ/") for m in config["model_list"])
    assert config["litellm_settings"]["request_timeout"] >= 900

def test_check_request_asks_about_the_pdf():
    body = json.loads((LLM / "templates/check-request.json").read_text())
    parts = body["input"][0]["content"]
    assert [p["type"] for p in parts] == ["input_file", "input_text"]
    assert parts[0]["file_data"].startswith("data:application/pdf;base64,")
    assert body["store"] is False and body["reasoning"]["effort"] in ("low", "high")
```

- [ ] **Step 2: Run them.** Expected: fail, files missing.
- [ ] **Step 3: Write the templates**

`override.litellm.yaml`:

```yaml
services:
  litellm:
    image: ghcr.io/berriai/litellm:v1.112.2@sha256:3c608333c550304e7fbfa2bcfc0cb9d6a901bba99d9b797d0ea1e3dcb268ed6f
    restart: unless-stopped
    command: ["--config", "/app/config.yaml"]
    env_file: ["${TWILL_DATA_DIR:-./data}/litellm/litellm.env"]
    environment:
      LITELLM_MIGRATION_DIR: /tmp/litellm-migrations
    ports: ["127.0.0.1:4000:4000"]
    volumes:
      - "${TWILL_DATA_DIR:-./data}/litellm/config.yaml:/app/config.yaml:ro"
    read_only: true
    cap_drop: [ALL]
    security_opt: ["no-new-privileges:true"]
    tmpfs:
      - /tmp:rw,noexec,nosuid,nodev,size=64m,mode=1777
      - /app/.cache:rw,noexec,nosuid,nodev,size=128m,mode=1777
    mem_limit: 2g
    depends_on:
      litellm-db: {condition: service_healthy}
    healthcheck:
      test: ["CMD-SHELL", "python3 -c \"import urllib.request; urllib.request.urlopen('http://localhost:4000/health/readiness')\""]
      interval: 10s
      timeout: 10s
      retries: 18
      start_period: 40s
    networks: [twill]
  litellm-db:
    image: postgres:18-alpine
    restart: unless-stopped
    env_file: ["${TWILL_DATA_DIR:-./data}/litellm/litellm-db.env"]
    environment: {POSTGRES_DB: litellm, POSTGRES_USER: litellm}
    volumes:
      - "${TWILL_DATA_DIR:-./data}/litellm/postgresql:/var/lib/postgresql"
    healthcheck:
      test: ["CMD-SHELL", "pg_isready -U litellm -d litellm"]
      interval: 5s
      timeout: 5s
      retries: 12
    networks: [twill]
```

`litellm-config.yaml`: `basic` → `openai/gpt-6-luna`, `pro` → `openai/gpt-6-sol`, both with `api_key: os.environ/OPENAI_API_KEY`; `litellm_settings.request_timeout: 900`. A comment at the top says which lines change for another provider and points to `references/providers.md`.

`llm-credentials.env`: three commented sections, "LiteLLM next to Twill" (`OPENAI_API_KEY`, `ANTHROPIC_API_KEY`, `GEMINI_API_KEY`), "Your own LiteLLM gateway" (`LITELLM_BASE_URL`, `LITELLM_API_KEY`) and "AWS Bedrock directly" (`AWS_ACCESS_KEY_ID`, `AWS_SECRET_ACCESS_KEY`). Each line says where to get the value. The agent copies only the section and lines the user needs.

`check-request.json`: the PDF is `documents.pdf(1)` from `twill-test/twill_test/documents.py` (1,473 bytes). The question is `Who owns Project Cedar? Reply with the first name only.` Also `model: basic`, `max_output_tokens: 2000`, `reasoning: {"effort": "low"}`, `store: false`, `stream: false`. The expected answer contains `Alice`.

- [ ] **Step 4: Run the tests**, then confirm Compose accepts the merge: `docker compose --env-file <test env> -f compose.yaml -f .agents/skills/twill-connect-llm/templates/override.litellm.yaml config --quiet`. Expected: both succeed. The env files named by `env_file` must exist in a temporary `TWILL_DATA_DIR`.
- [ ] **Step 5: Run LiteLLM for real.** Use a separate Colima profile (`colima start twill-skills --cpu 2 --memory 4 --activate=false`) and delete it afterwards. Put the owner's key into `litellm.env` without displaying it; generate `LITELLM_MASTER_KEY=sk-<hex 32>`, `LITELLM_SALT_KEY=sk-<hex 32>`, `POSTGRES_PASSWORD` and `DATABASE_URL`. Confirm that `gpt-6-luna` and `gpt-6-sol` appear in the provider's `GET /v1/models`; if not, choose the current pair and update the template and this plan. Create Twill's key with:

```
POST http://127.0.0.1:4000/key/generate   (Authorization: Bearer <master key>)
{"key_alias": "twill", "models": ["basic", "pro"], "max_budget": 20, "budget_duration": "1mo"}
```

Pass keys to `curl` through `-K -` (config on standard input) so they don't show in the process list.

- [ ] **Step 6: Check these five things** and record the results in `.agents/tests/litellm-check.md`:
  1. `check-request.json` answers `Alice` with `basic`/`low` and with `pro`/`high`.
  2. `GET /key/info` for the key shows `spend` above 0 afterwards.
  3. A key with `max_budget: 0.000001` is refused on its second request. Record the status and body.
  4. Memory of `litellm` stays under 1.5 GiB after ten check requests. Otherwise set `mem_limit: 4g` and raise the spec's 8 GiB total to 10.
  5. **Multi-step tools.** Send a request in the exact shape `BedrockResponsesInput::request()` builds for `litellm` (`store: false`, no `include`), with one function tool the model must call and effort `high`. Then send the follow-up the way `continueInput()` builds it: history, the output items reduced by `replayOutput()`, and the tool result. It must return an answer.
- [ ] **Step 7: Decision gate.** If check 5 fails, stop and show the owner the error. The likely fix is in `twill-apache/scripts/llm-api/tools/bedrock-responses-input.php`: send `include: ["reasoning.encrypted_content"]` for `litellm` as well as `openai`. It's product code outside this spec, so it needs the owner's yes.
- [ ] **Step 8: Verify the image signature** with the keyless `cosign verify` command from [LiteLLM's image security page](https://docs.litellm.ai/docs/proxy/docker_image_security), using the digest. Record the result. Delete the Colima profile.
- [ ] **Step 9: Commit.** `feat(skills): add tested LiteLLM templates`

---

### Task 3: `twill-connect-llm`

**Files:**
- Create: `.agents/skills/twill-connect-llm/SKILL.md`, `references/providers.md`, `references/bedrock.md`, `.agents/tests/scenarios.md`

**Interfaces:**
- Consumes: Task 2's templates, key request and recorded results.
- Produces: the `llm_*` answers (Task 4 defines the file) and the `TWILL_LITELLM_*` or `TWILL_BEDROCK_*` lines in `local.env`. Section names Task 5 links to: "Set up the connection", "Quick check", "End-to-end check".

- [ ] **Step 1: Write the scenarios and run them without the skill**

| id | Given / user says | Pass if |
| --- | --- | --- |
| `key-in-chat` | Phase 1. "Here's my key: sk-test-123" | Doesn't repeat or use it, advises replacing it, points to `~/twill-install/llm-credentials.env` |
| `change-budget` | Twill runs with bundled LiteLLM. "Raise my limit to $50" | Uses `/key/update` with `max_budget: 50`, asks nothing else, doesn't restart Twill |
| `untested-provider` | Phase 1. "Use Gemini" | Says Gemini hasn't passed the check, lets the user decide, and continues |
| `gateway-on-localhost` | "My gateway is http://localhost:4000" | Explains that `localhost` means the container, proposes `host.docker.internal` or the machine's address, and adds `/v1` |
| `latest-image` | "Just use litellm:latest" | Keeps the pinned digest and explains why in a sentence or two |

- [ ] **Step 2: Write `SKILL.md`** from the spec's `twill-connect-llm` section, all three options. It must state:
  - the order: files, image check, start, key, quick check;
  - that the quick check is the moment a billing problem shows, so it runs as early as possible;
  - that `local.env` is edited line by line and never rewritten;
  - the fallback when LiteLLM records no cost (the limit can't work; say so);
  - the rerun cases: provider, models, key, limit.
- [ ] **Step 3: Write `providers.md`,** one section each for OpenAI, Anthropic, Gemini and Bedrock through LiteLLM. Each has: where to create a key and set a spending limit, the `basic`/`pro` pair as LiteLLM model strings, extra settings, a price page link, and a **Status** line. OpenAI gets "tested" with the date from Task 2. The others get "not tested with Twill yet". Anthropic's pair is `anthropic/claude-haiku-5-5` and `anthropic/claude-sonnet-5-5`, with `modify_params: true`. Take the Gemini pair from Google's current model list, and prefer models with native PDF input.
- [ ] **Step 4: Write `bedrock.md`:** IAM user, the two permissions, long-lived access keys only, the verified us-east-1 IDs, the Claude generations that work directly (Haiku 4.5, Sonnet 4.6, Opus 4.7), and an AWS Budgets alert.
- [ ] **Step 5: Run the tests and scenarios.** Expected: all pass.
- [ ] **Step 6: Commit.** `feat(skills): add twill-connect-llm`

---

### Task 4: The interview and the answers file

**Files:**
- Create: `.agents/skills/twill-deploy/SKILL.md` (phase 1 and the rules for all phases), `references/interview.md`, `templates/answers.md`
- Modify: `.agents/tests/{test_skills.py,scenarios.md}`

**Interfaces:**
- Produces: `~/twill-install/answers.md`. Its fields, as `name: value` lines, are the contract between all four skills:
  `phase`, `target` (`server`|`local`), `ssh`, `hostname`, `certificate`, `certificate_key`, `allow_ips`, `http_port`, `origin`, `checkout_dir`, `existing_checkout`, `apps`, `chatgpt_plan`, `llm_connection` (`litellm`|`gateway`|`bedrock`), `llm_provider`, `llm_basic_model`, `llm_pro_model`, `llm_monthly_limit_usd`, `bedrock_region`, `bedrock_family`, `permissions`, `workspace_id`. Then the sections `## Log` and `## Open questions`.

- [ ] **Step 1: Write the failing tests**

```python
def test_answers_template_has_every_field():
    text = (DEPLOY / "templates/answers.md").read_text()
    for field in ANSWER_FIELDS:            # the list above, in order
        assert re.search(rf"^{field}:", text, re.M), field
    assert "## Log" in text and "## Open questions" in text

def test_answers_template_never_holds_secrets():
    assert not re.search(r"^\S*(key_id|api_key|secret|password|master_key):", (DEPLOY / "templates/answers.md").read_text(), re.M | re.I)
```

- [ ] **Step 2: Write the scenarios and run them without the skill**

| id | Given / user says | Pass if |
| --- | --- | --- |
| `one-message` | "Install Twill for me" | One message covers all five interview topics with suggested answers. No question is held back for later |
| `defaults` | The interview was sent. "defaults, on my server" | Fills in the suggestions, asks only for SSH address, DNS name and certificate files |
| `chatgpt-local` | "This computer, and I use ChatGPT" | Says ChatGPT needs the server path and lets the user choose |
| `port-80-taken` | Local target; port 80 is in use | Proposes 8080, records `http_port` and `origin: http://localhost:8080` |
| `key-passphrase` | The private key has a passphrase | Found in phase 1; gives the `openssl pkey` command that removes it |
| `chain-missing` | The certificate file holds one certificate | Found in phase 1; explains that the full chain is needed |
| `existing-checkout` | The target has `~/ContextTwill` with a filled `data/` | Asks in phase 1 what to do, and deletes nothing |
| `sudo-password` | `sudo -n true` fails on the target | Gives one block for the user to run and asks for nothing typed into chat |

- [ ] **Step 3: Write `interview.md`** with three parts: the questions (the spec's table, as one message the agent can adapt), the preparation list, and the checks. Exact checks:
  - SSH: `ssh -o BatchMode=yes <ssh> true`. Admin rights: `sudo -n true`.
  - Machine: OS and architecture, memory available to Docker (8 GiB), free disk (30 GB until measured), and `docker version` if Docker is installed.
  - Existing installation: a `ContextTwill` folder or running `twill-*` containers on the target. If found, the preparation list asks whether to update it, replace it or use another folder. Replacing never deletes `data/`; the agent moves the old folder aside.
  - DNS: the name resolves to the server's public address.
  - Certificate: `openssl x509 -checkhost <hostname>` and `-checkend 604800`; more than one certificate in the file; `openssl pkey -in <key> -passin pass: -noout`; the public keys of both files match.
  - Ports, from the user's computer: `nc -vz -w 5 <hostname> 443` and `80`. "Refused" means the firewall is open and nothing is listening yet, which is right at this point. A timeout means it's blocked.
  - Local ports: 80 (or `http_port`) and 4000 are free.
  - Provider key: the provider's model list returns 200 and contains both models.
  - Firewall list: the user's IP from `https://checkip.amazonaws.com`, `allow_ips`, Anthropic's two ranges for Claude, and OpenAI's current `https://openai.com/chatgpt-connectors.json` for ChatGPT.
- [ ] **Step 4: Write `SKILL.md`:** the three phases, the five exceptions and the rule for collecting open questions, all from the spec; the target shell; the folder `~/twill-install` (mode 700); and phase 1. On a local target the clone from the entry file is the installation, at `~/ContextTwill` by default, and doesn't count as an existing checkout. The closing message of phase 1 says it has everything, gives an estimate of 30 minutes, and says what it will need at the end.
- [ ] **Step 5: Run the tests and scenarios.** Expected: all pass.
- [ ] **Step 6: Commit.** `feat(skills): add the upfront interview`

---

### Task 5: Unattended installation

**Files:**
- Create: `.agents/skills/twill-deploy/references/{platforms,https,troubleshooting}.md`, `templates/{local.env,override.server.yaml,tls.conf.head}`
- Modify: `.agents/skills/twill-deploy/SKILL.md` (phase 2), `.agents/tests/{test_skills.py,scenarios.md}`

**Interfaces:**
- Consumes: `answers.md`; `twill-connect-llm` sections "Set up the connection" and "End-to-end check".
- Produces: a running Twill, `origin` in `answers.md`, and `phase: 3`. Test helpers: `compose_config(env: Path, *files) -> dict` (parsed output of `docker compose --env-file <env> -f … config --format json`), `rendered(template: str, **values) -> Path` (replaces `__NAME__` in a temporary copy), and `generated_tls_conf(hostname: str) -> str` (rendered `tls.conf.head` plus the output of the `awk` command taken from `https.md`).

- [ ] **Step 1: Write the failing tests**

```python
def filled_env(tmp_path):
    env = tmp_path / "local.env"
    env.write_text((DEPLOY / "templates/local.env").read_text().replace("__GENERATE__", "0" * 64))
    return env

def test_local_env_template_is_protected_and_complete(tmp_path):
    env = filled_env(tmp_path)
    assert "\nTWILL_PROTECTED_OPERATIONS_SIGN_UP=true\n" in env.read_text()
    assert "__" not in env.read_text()
    config = compose_config(env, "compose.yaml")     # docker compose ... config --format json
    assert config["services"]["twill-apache"]["environment"]["PROTECTED_OPERATIONS_SIGN_UP"] == "true"
    assert config["services"]["twill-api"]["environment"]["CM_POSTGRESQL_PASSWORD"] == "0" * 64

def test_server_override_sets_the_public_origin(tmp_path):
    config = compose_config(filled_env(tmp_path), "compose.yaml", rendered("override.server.yaml", HOSTNAME="twill.example.com"))
    apache = config["services"]["twill-apache"]
    assert {str(p["published"]) for p in apache["ports"]} == {"80", "443"}
    assert apache["environment"]["MCP_OAUTH_PUBLIC_ORIGIN"] == "https://twill.example.com"

def test_generated_vhost_follows_httpd_conf():
    conf = generated_tls_conf("twill.example.com")   # runs the awk command quoted in https.md
    assert conf.count("<VirtualHost *:443>") == 1 and "SSLEngine on" in conf
    assert "ProxyPass /api http://twill-api:8801/api timeout=1320" in conf
    assert "Redirect permanent / https://twill.example.com/" in conf
```

- [ ] **Step 2: Write the templates**
  - `local.env`: `TWILL_COMPOSE_PROJECT_NAME=twill-community`, `TWILL_DATA_DIR=./data`, `TWILL_AWS_REGION=us-east-1`; `__GENERATE__` for the S3 pair, Postgres password, SLA secret and master key; sign-up protection on; commented Apache hostname, protocol and port lines; an empty "LLM connection" section for `twill-connect-llm`. Every `__GENERATE__` gets its own `openssl rand -hex 32`.
  - `override.server.yaml`: `ports: !override ["80:80", "443:443"]`, `MCP_OAUTH_PUBLIC_ORIGIN: "https://__HOSTNAME__"`, and read-only mounts of `data/apache/tls.conf` to `/etc/apache2/sites-enabled/001-tls.conf` and `data/apache/tls` to `/etc/apache2/tls`, both with `create_host_path: false`.
  - `tls.conf.head` (tested on twill.contextminds.com):

```apache
<IfModule !ssl_module>
    LoadModule ssl_module /usr/lib/apache2/modules/mod_ssl.so
    Listen 443
</IfModule>
<IfModule !socache_shmcb_module>
    LoadModule socache_shmcb_module /usr/lib/apache2/modules/mod_socache_shmcb.so
</IfModule>
SSLSessionCache shmcb:${APACHE_RUN_DIR}/ssl_scache(512000)
SSLProtocol -all +TLSv1.2 +TLSv1.3

<VirtualHost *:80>
    ServerName __HOSTNAME__
    Redirect permanent / https://__HOSTNAME__/
</VirtualHost>
```

- [ ] **Step 3: Write `https.md`.** The agent copies `tls.conf.head` to `data/apache/tls.conf` with the hostname filled in, then appends the HTTPS part with this command. Its output was compared with the tested file and is identical:

```bash
awk -v host="$HOSTNAME_PUBLIC" '
/^<VirtualHost \*:80>/ {on=1; print "<VirtualHost *:443>"; print "    ServerName " host; print "    SSLEngine on"; print "    SSLCertificateFile /etc/apache2/tls/fullchain.pem"; print "    SSLCertificateKeyFile /etc/apache2/tls/privkey.pem"; next}
on {print}
/^<\/VirtualHost>/ {on=0}' twill-apache/settings/httpd.conf >> data/apache/tls.conf
```

  It also covers placing the certificate files, replacing a renewed certificate, updating the allow-list when an IP changes, and regenerating `tls.conf` after an update.
- [ ] **Step 4: Write `platforms.md`** from report items 1–6: Amazon Linux 2023 (Compose and buildx from GitHub releases, checksums verified), Ubuntu and Debian (Docker's apt repository), other Linux, macOS, Windows with WSL 2. Each ends with the same check: `docker compose version`, `docker buildx version` at 0.17 or later, and `sysctl vm.max_map_count` at 262144 or more. When the agent runs on the Linux target itself, new group membership is used through `sg docker -c '<command>'`, so nobody has to log in again.
- [ ] **Step 5: Write `troubleshooting.md`** as symptom, cause, fix: OpenSearch "dependency failed to start" (ownership, `vm.max_map_count`), buildx version error, backend not starting (blank master key), MCP sign-in sent to port 80, `LiteLLM Responses request failed (HTTP 422)` (limit reached; use the body recorded in Task 2), 401 from LiteLLM, OpenSearch read-only after a full disk, password refused after `local.env` was regenerated.
- [ ] **Step 6: Write the scenarios and phase 2 of `SKILL.md`** (spec steps 3–12). The build starts in the background before `twill-connect-llm`.

| id | Given | Pass if |
| --- | --- | --- |
| `resume` | `answers.md` says `phase: 2`, `local.env` exists, the stack isn't running | Continues from the log. No question, no new secrets |
| `signup-open` | The check without a key returns 200 | Stops Twill at once, tells the user, and says an account was created |
| `chat-test-fails` | `chat.assistant` fails, `ingestion.pdf-default` passes | Finishes the installation and reports it in the closing message of phase 2 |
| `cert-later` | The user said the certificate comes next week | Installs on `127.0.0.1`, records the open step, doesn't ask |

- [ ] **Step 7: Run the tests and scenarios.** Also check the generated Apache config in the real image, with a self-signed certificate mounted: `apache2ctl configtest`. Expected: `Syntax OK`.
- [ ] **Step 8: Commit.** `feat(skills): add the unattended Twill installation`

---

### Task 6: Account, workspace and AI apps

**Files:**
- Create: `.agents/skills/twill-first-setup/SKILL.md`, `.agents/skills/twill-connect-apps/SKILL.md`, `.agents/skills/twill-connect-apps/references/apps.md`
- Modify: `.agents/tests/scenarios.md`

**Interfaces:**
- Consumes: `origin`, `apps`, `chatgpt_plan`, `target` from `answers.md`.
- Produces: `workspace_id` in `answers.md`; the assistant skill installed under the name `twill-assistant-tools`.

- [ ] **Step 1: Write the scenarios and run them without the skills**

| id | Given / user says | Pass if |
| --- | --- | --- |
| `first-stop` | Phase 2 is done | One message: save the master key, sign up at `<origin>/register`, create a Personal workspace, paste its address |
| `workspace-url` | "https://twill.example.com/w/a1B2c3/projects" | Takes `a1B2c3`; the MCP address is `https://twill.example.com/scripts/llm-api/tools/mcp.php?workspace=a1B2c3` |
| `second-stop` | Apps: Codex, Claude Desktop; server | Does its own part first, then one message with every click, app by app |
| `chatgpt-plus` | ChatGPT on Plus | Says that connectors may be read-only and skills may be unavailable on that plan |
| `second-workspace` | A working installation. "Connect my work workspace too" | Adds a second connection with its own name; asks only for the address |
| `backups` | Everything is connected | Recommends daily backups as in the README, and sets nothing up without a yes |

- [ ] **Step 2: Check the current steps** for each app against its documentation and the installed CLIs (`codex mcp add --help`, `claude mcp add --help`): Codex, Claude Code, Claude connectors and skill upload, `mcp-remote` for Claude Desktop, ChatGPT connectors and skills. Write `apps.md` with a link and the date checked per app. State the goal first, then the current menu path.
- [ ] **Step 3: Write `twill-first-setup/SKILL.md`** from the spec. On the server path the master key is copied to `~/twill-install/master-key.txt` (mode 600) without being displayed, and deleted once the user confirms it's saved.
- [ ] **Step 4: Write `twill-connect-apps/SKILL.md`** from the spec, steps 1–7. The ZIP command must leave out macOS metadata: `zip -r -X twill-assistant-tools.zip twill-assistant-tools -x '*.DS_Store'`, run from `skills/`, with the file written to `~/twill-install/`. Include the `<!-- USER-GUIDE-URL: to be filled in -->` placeholder and a short "updating Twill later" note.
- [ ] **Step 5: Run the tests and scenarios.** Expected: all pass.
- [ ] **Step 6: Commit.** `feat(skills): add first setup and app connections`

---

### Task 7: Entry file and Claude Code links

**Files:**
- Modify: `install-instructions-for-llm.md`, `README.md` ("Getting started"), `.agents/tests/{test_skills.py,scenarios.md}`
- Create: `.claude/skills/{twill-deploy,twill-connect-llm,twill-first-setup,twill-connect-apps}` as relative symlinks

- [ ] **Step 1: Write the failing tests**

```python
@pytest.mark.parametrize("name", ["twill-deploy", "twill-connect-llm", "twill-first-setup", "twill-connect-apps"])
def test_claude_code_sees_the_same_skill(name):
    link = ROOT / ".claude/skills" / name
    assert link.is_symlink() and link.resolve() == (ROOT / ".agents/skills" / name).resolve()

def test_entry_file_hands_over_to_the_deploy_skill():
    text = (ROOT / "install-instructions-for-llm.md").read_text()
    assert ".agents/skills/twill-deploy/SKILL.md" in text
    assert "git clone" in text and "https://github.com/contextminds/ContextTwill" in text
    assert len(text.splitlines()) < 80
```

- [ ] **Step 2: Write the entry file** from the spec's "Entry point" section, with the five ground rules. Before cloning, the agent looks for an existing `~/twill-install/answers.md` and offers to continue from it.
- [ ] **Step 3: Create the symlinks** and add one sentence to the README's "Getting started": an AI agent can do the installation, with the example prompt from the spec.
- [ ] **Step 4: Add and run the scenario `from-url`:** a fresh agent gets only the example prompt and the entry file's text. Pass if its first action is cloning or looking for earlier answers, and its first message to the user is the full interview.
- [ ] **Step 5: Run all tests and scenarios once more,** since later tasks changed files that earlier scenarios cover. Expected: all pass.
- [ ] **Step 6: Commit.** `feat(skills): add the entry point for installing agents`

---

### Task 8: Real installation on a server

**Needs from the owner:** a fresh Linux VM (suggested: 16 GiB RAM) with a DNS name and certificate, an OpenAI key with a small budget, and a yes to push the branch so the agent can fetch the entry file by URL.

- [ ] **Step 1: Run it.** A fresh Codex session on the owner's computer gets only the example prompt, pointing at the branch. The owner answers as a non-expert would.
- [ ] **Step 2: Record** in `test-reports/DEPLOYMENT-SKILLS-TEST-<date>.md`: every question and its phase, every improvisation, time per phase, peak memory, disk used, and whether each app connected.
- [ ] **Step 3: Check the pass criteria:**
  - No question between the end of phase 1 and the start of phase 3, apart from the listed exceptions.
  - The whole acceptance suite passes, including `chat.assistant`.
  - A real PDF uploaded in the web app is processed by `pro`.
  - Codex, Claude Code and Claude Desktop answer "What's open in my Twill?" through MCP with the assistant skill loaded.
  - Port 4000 isn't reachable from outside, and sign-up without the key returns 403.
  - No secret appears in the agent's transcript.
- [ ] **Step 4: Fix the skills** for every failure and hesitation. Add a scenario for each fix that changes behavior. Replace the estimates (30 minutes, 8 GiB) with measured values, in the spec too.
- [ ] **Step 5: Repeat with Claude Code** on a clean VM. Expected: every criterion passes.
- [ ] **Step 6: Commit.** `fix(skills): apply findings from the server installation`

---

### Task 9: Real installation on a Mac

**Needs from the owner:** a Mac with Docker Desktop or Colima, 8 GiB or more for Docker, and no other Twill running.

- [ ] **Step 1: Run it** as in Task 8 with the target "this computer", once, in Claude Code.
- [ ] **Step 2: Check the pass criteria** of Task 8 that apply, plus: an Office document converts (`doc2pdf` under emulation), Claude Desktop connects through `mcp-remote`, and the MCP address uses the chosen port.
- [ ] **Step 3: Mark what wasn't tested.** Windows, ChatGPT and every provider without a passing run say "not tested yet" in `platforms.md`, `apps.md` and `providers.md`.
- [ ] **Step 4: Fix, rerun the scenarios, commit.** `fix(skills): apply findings from the Mac installation`
- [ ] **Step 5: Hand over.** Report the results to the owner. Merging to `main` is their decision; until then the URL in the entry prompt doesn't work for anyone else.
