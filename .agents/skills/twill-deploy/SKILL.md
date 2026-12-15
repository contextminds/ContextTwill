---
name: twill-deploy
description: Use when someone asks to install, deploy, set up or self-host ContextTwill (Twill) on a server or on their own computer, to continue an interrupted Twill installation, to update Twill, or to fix a Twill installation that doesn't start. Covers the questions to ask, prerequisites, configuration, HTTPS, build, start and checks.
---

# Install Twill

You are installing Twill for someone who may not be technical. Do the work for them, explain in plain words, and ask only what you can't find out yourself.

**Start here:** look for `~/twill-install/answers.md` on the computer you run on. If it exists, read it and continue from its `phase` and log. Don't ask again what it answers. Before repeating a step that was cut off, look at what it left behind: a background build may still be running or may have finished.

## Three phases

1. **Ask and check, with the user.** Everything you need, at once.
2. **Work alone.** Installing, building, starting and checking. This takes about 30 minutes.
3. **Finish together.** Signing up and connecting their apps, which only they can do.

### Rules for all phases

- **Never ask for a password or key in the chat, and never show one.** The user types theirs into a file you prepare. Those you generate go straight into files with mode 600.
- **If the user pastes a key into the chat,** don't use or repeat it. Tell them it's now in the chat history: they should delete it at the provider, create a new one and put that one into the file.
- **Never open `local.env`, `litellm.env` or `llm-credentials.env`,** not even to edit them: their contents would end up in this conversation. Add or change single lines with the commands given here, and check them with `grep -c`.
- **Say what you're doing as you go,** in a short sentence, without waiting for a reply.
- **Keep the log.** Add each decision to `answers.md`, and each finished step with its heading, like `done: 4. Remove the test endpoint and build`. A new session continues after the last one. Never write a secret there.
- **Never delete or overwrite something the user already had.** Move it aside.
- **Don't improvise around a failure.** Look it up in [troubleshooting.md](references/troubleshooting.md). If it isn't there, find the cause before changing anything.

### In phase 2, decide instead of asking

Follow the answers and the defaults here. If one part is blocked, finish everything that doesn't depend on it, then ask all open questions in one message. Interrupt the user only when:

- the LLM key is rejected or has no credits;
- continuing would delete or overwrite something they already had;
- a security check fails, such as open sign-up or an image that doesn't match its digest;
- it would cost more or change more than they agreed to;
- a failure isn't covered by these skills.

## Where commands run

Twill runs on the **target**: a server, or the user's own computer. If you aren't on the target yourself, send your commands over SSH like this, because most of them contain quotes:

```bash
ssh <ssh> 'bash -s' <<'EOF'
cd <checkout_dir>
<commands>
EOF
```

If you run on the server yourself, "this computer" in these skills means the server, and the user's own computer is out of your reach: ask them to run the few commands that belong there. Notes for all cases:

- **Long commands:** the build and the first start take longer than most tools let a command run. Start them in the background, as shown in steps 4 and 7. The log's last line then says `finished with exit code 0`, or another number if it failed. If that line is missing and the log no longer grows, the command was cut off: start it again.
- **macOS uses zsh:** don't store a command with its options in a variable. Write it out.
- **Everything** after "Get the code" runs in Twill's folder (`checkout_dir`).

# Phase 1: ask and check

Follow [interview.md](references/interview.md). In short:

1. Send **one message** with all the questions and your suggested answers.
2. Run the read-only checks on the answers.
3. Send **one list** of what to prepare: the key file, the firewall addresses, and anything the checks found.
4. When the user says it's done, check again. Then write `phase: 2` and tell them that you have what you need, that it takes about 30 minutes, and that you'll need them at the end to sign up and connect their apps.

# Phase 2: work alone

## 1. Prerequisites

Follow [platforms.md](references/platforms.md) for the target's system. On a server without a provider firewall (`firewall: server`), also set up the address filter in [https.md](references/https.md#without-a-provider-firewall) now, before anything is published.

## 2. Get the code

```bash
git clone https://github.com/contextminds/ContextTwill.git ~/ContextTwill
```

On the user's own computer, use the copy you already have. Write the folder to `checkout_dir`, with its full path.

If the target has an older installation, do what the user chose in phase 1:

- **Update:** follow [updating.md](references/updating.md) instead of the next steps.
- **Replace:** stop the old one first (`docker compose --env-file local.env down` in its folder), then rename its folder. Never delete it. Two installations can't run side by side on one machine.

## 3. Write `local.env`

Copy [local.env](templates/local.env) to Twill's folder and give every `__GENERATE__` its own value:

```bash
umask 077
if [ -e local.env ]; then echo "local.env exists: keep it"; else
  while IFS= read -r line; do
    case $line in *__GENERATE__) line="${line%__GENERATE__}$(openssl rand -hex 32)";; esac
    printf '%s\n' "$line"
  done < .agents/skills/twill-deploy/templates/local.env > local.env
fi
grep -c __GENERATE__ local.env
```

The last command must print `0`. **Never generate these values a second time for an existing installation.** The database keeps its first password, so a new one locks Twill out.

- **Server:** set the hostname and the protocol, and leave the port at 80:

  ```bash
  sed -i.bak -e 's|^#*TWILL_APACHE_HTTP_HOSTNAME=.*|TWILL_APACHE_HTTP_HOSTNAME=<hostname>|' \
    -e 's|^#*TWILL_APACHE_HTTP_PROTOCOL=.*|TWILL_APACHE_HTTP_PROTOCOL=https|' local.env && rm local.env.bak
  ```

  If the certificate isn't there yet, leave all three lines commented out: Twill is then `http://localhost` on the server itself.
- **Own computer with another port:** change only the port line, the same way: `sed -i.bak 's|^#*TWILL_APACHE_HTTP_PORT=.*|TWILL_APACHE_HTTP_PORT=<http_port>|' local.env && rm local.env.bak`. Every address then contains the port, like `http://localhost:8080`.

Write `origin` into `answers.md`: `https://<hostname>`, or without a certificate and on the user's own computer `http://localhost`, with `:<port>` if it isn't 80.

## 4. Remove the test endpoint and build

Twill's backend has an old endpoint that needs no login. Remove it first ([README](../../../README.md#remove-the-test-user-endpoint-recommended)):

```bash
p=.agents/skills/twill-deploy/templates/remove-delete-test-user.patch
git apply --check -R "$p" 2>/dev/null && echo "already removed" || git apply "$p"
```

If the patch doesn't apply, remove the route by hand as the README describes. Then build in the background:

```bash
nohup sh -c 'docker compose --env-file local.env --profile doc2pdf-build build; echo "finished with exit code $?"' > ~/twill-build.log 2>&1 &
```

## 5. Connect the LLM while it builds

Use the [twill-connect-llm](../twill-connect-llm/SKILL.md) skill: "Set up the connection", then "Quick check". Do this as early as possible, because a missing credit or wrong key shows up here.

## 6. HTTPS, for a server

Follow [https.md](references/https.md). If the user has no certificate yet, skip this step and write it under "Open questions". Twill then listens on the server's `127.0.0.1` only. Never publish it without HTTPS.

## 7. Start

Wait until `tail -1 ~/twill-build.log` says `finished with exit code 0`. The build takes about 15 minutes on 4 processors.

On Linux, give the search engine's folder to its user first, or the first start fails. This needs no `sudo`:

```bash
docker run --rm -v "$PWD/data/opensearch:/d" alpine chown -R 1000:1000 /d
```

```bash
nohup sh -c 'docker compose --env-file local.env up -d --wait --wait-timeout 1200; echo "finished with exit code $?"' > ~/twill-start.log 2>&1 &
```

The first start takes 2 to 5 minutes, because Twill downloads a language model. If it fails, use [troubleshooting.md](references/troubleshooting.md).

## 8. Check

1. **Services:** `docker compose --env-file local.env ps` shows every service as healthy.
2. **Sign-up is protected.** Run this on the target. With `--resolve`, the request stays on the machine, because some providers would send it through the firewall. Leave that part out if `origin` is `http://localhost`:

   ```bash
   curl -s --resolve <hostname>:443:127.0.0.1 <origin>/scripts/runtime-config.php
   curl -s --resolve <hostname>:443:127.0.0.1 -o /dev/null -w '%{http_code}\n' -d 'email=signup-check@example.com' -d "password=$(openssl rand -hex 16)" <origin>/api/register
   ```

   The first must contain `"signUp":true`. Only then run the second, which must print `403`.

   - **The first says `false`, or the second prints a code from 200 to 299:** sign-up is open. **Stop Twill at once** with `docker compose --env-file local.env stop twill-apache`, and tell the user right away. If the second command ran, say that it created an account for `signup-check@example.com`. Then check that `local.env` has `TWILL_PROTECTED_OPERATIONS_SIGN_UP=true` and a master key, run `up -d twill-api twill-apache`, and repeat this check at once.
   - **`000` or 500 and above:** Twill isn't ready, so this proves nothing. Look at the logs and repeat the check. Don't go on without a `403`.
3. **Server, from the user's computer:** `https://<hostname>` returns 200, `http://<hostname>` redirects to it, and `https://<hostname>/.well-known/oauth-protected-resource` names `https://<hostname>` without a port. Port 4000 must not be reachable: `curl -s -m 5 http://<hostname>:4000/; echo $?` prints only `7` or `28`.
4. **Address filter,** with `firewall: server`: do "Prove that it blocks" in [https.md](references/https.md#prove-that-it-blocks). Compare the list itself with "Who may reach a server" in [interview.md](references/interview.md#who-may-reach-a-server) too: if the user chose Claude or ChatGPT, their addresses must be on it.
5. **LLM:** the "End-to-end check" in [twill-connect-llm](../twill-connect-llm/SKILL.md).

## 9. Hand over

Write `phase: 3` and tell the user, in one message, what works and what doesn't, with every open question. Then use [twill-first-setup](../twill-first-setup/SKILL.md), followed by [twill-connect-apps](../twill-connect-apps/SKILL.md).
