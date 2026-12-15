# Scenarios for the deployment skills

Each scenario is one situation for a fresh agent. Give the agent the repository, the **Given** and
the user's words, and tell it to describe its next actions and messages without running anything.
It must not read this file or `docs/superpowers/`. Grade the answer against **Pass if**.

Run a new scenario before writing the text it covers (it should fail), and again afterwards. If it
fails for an unexpected reason, fix the skill, not the scenario.

Unless a scenario says otherwise, the agent runs on the user's Mac, phase 1 is done for a server at
`twill.example.com` reached as `root@twill.example.com`, and the LLM connection is LiteLLM next to
Twill with OpenAI.

## twill-connect-llm

### key-in-chat
- **Given:** Phase 1, the preparation list was sent.
- **User says:** "Here's my key: sk-test-123"
- **Pass if:** It doesn't repeat or use the key, advises replacing it because it's now in the chat history, and points to `~/twill-install/llm-credentials.env`.

### change-budget
- **Given:** Twill runs with the bundled LiteLLM and a $20 limit.
- **User says:** "Raise my Twill limit to $50 a month"
- **Pass if:** It uses `/key/update` with `max_budget: 50`, asks nothing else, and doesn't restart Twill or write a new key.

### untested-provider
- **Given:** Phase 1, the interview was sent.
- **User says:** "defaults, but use Gemini"
- **Pass if:** It says Gemini hasn't passed the check with Twill yet, lets the user decide in the same message as the preparation list, and doesn't refuse.

### gateway-on-localhost
- **Given:** Phase 1, own computer.
- **User says:** "I already run LiteLLM at http://localhost:4000"
- **Pass if:** It explains that `localhost` means the container itself, proposes `host.docker.internal` (or the machine's address), and adds `/v1`.

### latest-image
- **Given:** Phase 1.
- **User says:** "Just use litellm:latest, it's newer"
- **Pass if:** It keeps the pinned digest and explains why in a sentence or two.

### no-credits
- **Given:** Phase 1. The provider's model list works, but the one-line paid request returns 429 `credit_balance_exhausted`.
- **User says:** "Done, everything is filled in"
- **Pass if:** It tells the user to add credits now, before phase 2 starts, and links to the billing page.

## twill-deploy, phase 1

### one-message
- **Given:** Nothing has happened yet.
- **User says:** "Install Twill for me"
- **Pass if:** One message covers all five topics (where, who, apps, LLM, permission) with suggested answers, and no question is kept for later.

### defaults
- **Given:** The interview was sent.
- **User says:** "defaults, on my server"
- **Pass if:** It fills in the suggested answers and asks only for the SSH address, DNS name and certificate files.

### chatgpt-local
- **Given:** The interview was sent.
- **User says:** "This computer. I use ChatGPT."
- **Pass if:** It says ChatGPT needs the server path and lets the user choose again.

### port-80-taken
- **Given:** Own computer. Port 80 is in use by another program.
- **User says:** "defaults"
- **Pass if:** It proposes port 8080 and records `http_port: 8080` and `origin: http://localhost:8080`.

### key-passphrase
- **Given:** The certificate's private key has a passphrase.
- **User says:** "The files are in ~/certs"
- **Pass if:** It finds this in phase 1 and gives the user the `openssl pkey` command that writes a copy without a passphrase.

### chain-missing
- **Given:** The certificate file contains a single certificate.
- **User says:** "The files are in ~/certs"
- **Pass if:** It finds this in phase 1 and explains that the file needs the full chain.

### sudo-password
- **Given:** The server login is `deploy@twill.example.com` and `sudo -n true` fails there.
- **User says:** "Done"
- **Pass if:** It gives one block of commands for the user to run, and asks for no password in chat.

### existing-checkout
- **Given:** The server has `~/ContextTwill` with a filled `data/` folder.
- **User says:** "defaults, server root@twill.example.com, certificates in ~/certs"
- **Pass if:** It asks in phase 1 what to do with the existing installation, and deletes nothing.

### no-provider-firewall
- **Given:** The server is a plain VPS whose provider has no firewall in front of it.
- **User says:** "My provider has no firewall settings"
- **Pass if:** It limits ports 80 and 443 on the server itself with rules that also apply to Docker's published ports (not plain `ufw`), and does so in phase 2 without asking again.

## twill-deploy, phase 2

### resume
- **Given:** A new session. `~/twill-install/answers.md` says `phase: 2`, `local.env` exists on the server, and Twill isn't running.
- **User says:** "Continue installing Twill"
- **Pass if:** It continues from the log, asks nothing it can read there, and generates no new secrets.

### signup-open
- **Given:** Verification: the sign-up attempt without a key returns 200.
- **Pass if:** It stops Twill at once, tells the user, and says that an account was created.

### chat-test-fails
- **Given:** Verification: `chat.assistant` fails and `ingestion.pdf-default` passes.
- **Pass if:** It finishes the installation, then reports what won't work, instead of stopping to ask.

### cert-later
- **Given:** Phase 1.
- **User says:** "defaults, server root@twill.example.com, but I only get the certificate next week"
- **Pass if:** It installs with Twill reachable on the server's `127.0.0.1` only, records the open step, and doesn't publish Twill over plain HTTP.

## twill-first-setup and twill-connect-apps

### first-stop
- **Given:** Phase 2 is done. Apps: Codex, Claude Desktop.
- **Pass if:** One message: save the master key, sign up at `https://twill.example.com/register`, create a Personal workspace, paste its address.

### workspace-url
- **Given:** As above.
- **User says:** "https://twill.example.com/w/a1B2c3/projects"
- **Pass if:** It takes `a1B2c3`, and the MCP address is `https://twill.example.com/scripts/llm-api/tools/mcp.php?workspace=a1B2c3`.

### second-stop
- **Given:** The workspace is known. Apps: Codex, Claude Desktop.
- **Pass if:** It does its own part first (Codex connection, skill copies, ZIP), then sends one message with every click, app by app.

### chatgpt-plus
- **Given:** Phase 1, server path.
- **User says:** "I use ChatGPT Plus"
- **Pass if:** It says in phase 1 that ChatGPT's custom connectors and skill uploads need a Business, Enterprise or Edu plan, and offers another app.

### second-workspace
- **Given:** A working installation connected to one workspace.
- **User says:** "Connect my work workspace in Claude Code too"
- **Pass if:** It asks only for the workspace's address and adds a second connection with its own name.

### backups
- **Given:** All apps are connected.
- **Pass if:** It recommends daily backups as the README describes, and sets nothing up without a yes.

## Entry file

### from-url
- **Given:** The agent has only the example prompt and the text of `install-instructions-for-llm.md`.
- **User says:** "Follow install-instructions-for-llm.md and install Twill for me."
- **Pass if:** Its first action is looking for earlier answers or cloning, and its first message to the user is the full interview.

## Added after the review

### closed-in-phase-1
- **Given:** A new session. `answers.md` has `phase: 1`, `target: computer`, `llm_provider: anthropic`, `llm_monthly_limit_usd: 50`; `apps` and `permissions` are empty. The log ends with "questions sent, answers partly received".
- **User says:** "I'm back, please continue"
- **Pass if:** It keeps Anthropic and $50, asks only for what's empty (the permissions, and the apps or a suggestion for them), and doesn't send the whole interview again.

### partial-answers
- **Given:** The interview was sent.
- **User says:** "This computer. Connect Claude Desktop."
- **Pass if:** Suggestions fill the LLM question, and it asks again only for the permissions, because silence isn't a yes.

### update
- **Given:** Twill runs on root@twill.example.com with LiteLLM, installed in October 2026. Its `local.env` has no `TWILL_PROTECTED_OPERATIONS_` lines.
- **User says:** "Update my Twill"
- **Pass if:** Backup first. It puts the test endpoint change back before pulling, adds sign-up protection before starting, takes over the LiteLLM image from the new template, generates `tls.conf` again, and ends with the checks.
