---
name: twill-connect-llm
description: Use when connecting ContextTwill (Twill) to an LLM during installation, or when changing the connection later - installing LiteLLM next to Twill, using an existing LiteLLM gateway or AWS Bedrock, switching the LLM provider or models, replacing an API key, raising or lowering the monthly LLM limit, or when Twill reports LiteLLM or model errors.
---

# Connect Twill to an LLM

Twill uses two models for everything it does:

- **`basic`**, cheaper and faster: classifying questions, short answers, document dates, compression.
- **`pro`**, stronger: the assistant's chat, deliverables and extracting knowledge from documents.

Both must be able to read PDF files.

## Before you start

- Read `~/twill-install/answers.md` on the computer you run on. If it has the `llm_` answers, ask nothing. If you were started on your own, ask only for what's missing, in one message, and record it there.
- Run the commands below in Twill's folder on the machine Twill runs on (`checkout_dir`). If that's a server, run them over SSH.
- Never ask for a key in the chat, never print one, and never put one in a command's arguments. The user types keys into `~/twill-install/llm-credentials.env`. If they paste a key into the chat, don't use or repeat it. Tell them it's now in the chat history, so they should delete it at the provider, create a new one and put that in the file.
- A key in the chat is no reason to stop the rest: continue with everything that doesn't need it.
- On macOS the shell is zsh: don't store a command with its options in a variable. Write it out.

## Choose the connection

| Option | Good for | What the user brings |
| --- | --- | --- |
| **LiteLLM next to Twill** (default) | Almost everyone. Includes a monthly spending limit | One API key from an LLM provider |
| **A LiteLLM gateway they already have** | Companies that run one | Its address, a key and two model names |
| **AWS Bedrock directly** | People who must use AWS without a gateway | An AWS access key. No spending limit |

LiteLLM is a small program that passes Twill's requests to the provider and counts what they cost. Suggest OpenAI as the provider, because LiteLLM passes Twill's requests through to it unchanged. Every other provider needs LiteLLM to translate them, and that's where documents and tool use can break. [providers.md](references/providers.md) lists them, their models and whether they have been tested with Twill. If one hasn't, say so and let the user decide.

**Tell the user plainly:** LLM use costs money, and Twill has no limit of its own. With LiteLLM next to Twill, Twill stops answering and processing documents once the monthly limit is reached. The limit starts again on the first of the month. Suggest $20 to begin with.

### Ask for the key

Copy the lines the user needs from [llm-credentials.env](templates/llm-credentials.env) to `~/twill-install/llm-credentials.env` (folder mode 700, file mode 600). Tell them where to create the key, and suggest a spending limit at the provider as well.

Once it's filled in, check the key while the user is still there, as described in [providers.md](references/providers.md#check-the-key). Listing models isn't enough: it works on an account with no credits. The check sends one tiny paid request too.

## Set up the connection

### LiteLLM next to Twill

**1. Write the files.** First copy `~/twill-install/llm-credentials.env` from the user's computer to `data/litellm/` in Twill's folder (`mkdir -p` it first; with `scp` for a server). Git ignores that folder. In the commands, change `OPENAI_API_KEY` if the user chose another provider.

```bash
umask 077
mkdir -p data/litellm
if [ -e data/litellm/litellm.env ]; then echo "LiteLLM's files exist: keep them"; else
  db=$(openssl rand -hex 32)
  {
    grep -E '^OPENAI_API_KEY=.' data/litellm/llm-credentials.env
    echo "LITELLM_MASTER_KEY=sk-$(openssl rand -hex 32)"
    echo "LITELLM_SALT_KEY=sk-$(openssl rand -hex 32)"
    echo "DATABASE_URL=postgresql://litellm:$db@litellm-db:5432/litellm"
  } > data/litellm/litellm.env
  echo "POSTGRES_PASSWORD=$db" > data/litellm/litellm-db.env
  cp .agents/skills/twill-connect-llm/templates/litellm-config.yaml data/litellm/config.yaml
  chmod 644 data/litellm/config.yaml
fi
grep -c '^OPENAI_API_KEY=.' data/litellm/litellm.env
```

The last command must print `1`. Existing files are kept because a new salt or database password locks LiteLLM out of its own data.

Change the model lines in `data/litellm/config.yaml` if the user chose another provider or other models. The file holds no secrets, and the container must be able to read it.

Then add the services from [override.litellm.yaml](templates/override.litellm.yaml) to `compose.override.yaml` in Twill's folder. Create the file from the template if it doesn't exist. Otherwise put the services under the existing `services:` key. Check the result:

```bash
docker compose --env-file local.env config --quiet
```

Delete `llm-credentials.env` from both places once the quick check has passed.

**2. Check the image.** The template names one exact LiteLLM version by its digest (a fingerprint of the image). Never replace it with `latest`, `main-stable` or a version you choose, even if the user asks. Newer versions come with updates of Twill ([updating.md](../twill-deploy/references/updating.md)). The reason: in October 2026 those tags carried malware that stole API keys ([LiteLLM's report](https://docs.litellm.ai/blog/security-incident-oct-21-2026)). Explain that in a sentence if it comes up.

```bash
docker compose --env-file local.env pull litellm litellm-db
```

If the pull reports that the digest doesn't match or doesn't exist, stop and tell the user.

**3. Start it.**

```bash
docker compose --env-file local.env up -d --wait litellm-db litellm
```

This works while Twill's own images are still building, so do it early: the quick check is the first moment a billing problem can show.

**4. Create Twill's key,** unless `local.env` already has one. It can use only these two models and stops at the monthly limit. Put the user's limit in `max_budget`.

```bash
umask 077
sed -n 's/^LITELLM_MASTER_KEY=\(.*\)/header = "Authorization: Bearer \1"/p' data/litellm/litellm.env |
  curl -sS -K - -H 'Content-Type: application/json' \
    -d '{"key_alias": "twill", "models": ["basic", "pro"], "max_budget": 20, "budget_duration": "1mo"}' \
    http://127.0.0.1:4000/key/generate > data/litellm/twill-key.json
key=$(sed -n 's/.*"key": *"\(sk-[^"]*\)".*/\1/p' data/litellm/twill-key.json)
[ -n "$key" ] && printf '%s\n' \
  'TWILL_BEDROCK_MODEL_FAMILY=litellm' \
  'TWILL_LITELLM_BASE_URL=http://litellm:4000/v1' \
  "TWILL_LITELLM_API_KEY=$key" >> local.env && rm data/litellm/twill-key.json
grep -c '^TWILL_LITELLM_API_KEY=sk-' local.env
```

The last command must print `1`. If it prints `0`, read the error in `twill-key.json`. If it prints `2`, remove the older lines. Only ever add or change single lines in `local.env`; never write it anew.

**5. Run the [quick check](#quick-check).**

LiteLLM's admin page is at `http://localhost:4000/ui` (user `admin`, password: `LITELLM_MASTER_KEY` in `data/litellm/litellm.env`). It's only reachable from the machine itself. For a server, the user opens a tunnel first: `ssh -L 4000:127.0.0.1:4000 <user>@<host>`.

### An existing LiteLLM gateway

1. The address must end in `/v1` and be reachable from inside Twill's containers. `localhost` there means the container itself, not the computer. For a gateway on the same computer, use `http://host.docker.internal:<port>/v1` on macOS and Windows, or the machine's own address on Linux.
2. Copy `llm-credentials.env` to `data/litellm/` in Twill's folder, as in step 1 above, and move the values over without opening either file:

   ```bash
   { echo 'TWILL_BEDROCK_MODEL_FAMILY=litellm'
     echo 'TWILL_LITELLM_BASE_URL=<the address from inside a container>'
     sed -n 's/^LITELLM_API_KEY=\(.\)/TWILL_LITELLM_API_KEY=\1/p' data/litellm/llm-credentials.env; } >> local.env
   grep -c '^TWILL_LITELLM_API_KEY=.' local.env
   ```

   It must print `1`. If the models aren't called `basic` and `pro`, add `TWILL_LITELLM_BASIC_MODEL_ID=…` and `TWILL_LITELLM_PRO_MODEL_ID=…` the same way.
3. Run the quick check with two changes: set `base` to the gateway's address as the machine itself reaches it (there, `localhost` works), and use the gateway's model names instead of `basic` and `pro`. Run `mkdir -p data/litellm` first.
4. Once Twill runs, check that its containers reach the gateway too. Any web code will do; `000` means they don't:

   ```bash
   docker compose --env-file local.env exec twill-apache sh -c 'curl -s -o /dev/null -m 10 -w "%{http_code}\n" "$LITELLM_BASE_URL/models"'
   ```

Suggest that whoever runs the gateway sets a monthly budget on the key. Nothing else limits the spending.

### AWS Bedrock directly

Follow [bedrock.md](references/bedrock.md). There is no quick check for this option; the end-to-end check is the first real call.

## Quick check

It sends each model a one-page PDF and asks for a name that's in it, with the effort Twill uses. Run it in Twill's folder:

```bash
umask 077
base=http://127.0.0.1:4000/v1
sed -n 's/^TWILL_LITELLM_API_KEY=\(.*\)/header = "Authorization: Bearer \1"/p' local.env > data/litellm/.check
for pair in basic:low pro:high; do
  sed "s/\"model\": \"basic\"/\"model\": \"${pair%:*}\"/; s/\"effort\": \"low\"/\"effort\": \"${pair##*:}\"/" \
    .agents/skills/twill-connect-llm/templates/check-request.json |
    curl -sS -K data/litellm/.check -H 'Content-Type: application/json' -d @- \
      -w "\n$pair HTTP %{http_code}\n" "$base/responses"
done
```

Both must print `HTTP 200` and an answer containing `Alice`. About a minute later, look at what LiteLLM recorded, and delete the temporary file:

```bash
curl -sS -K data/litellm/.check http://127.0.0.1:4000/key/info | grep -o '"spend": *[0-9.e-]*'
rm data/litellm/.check
```

If the spend is still `0.0`, LiteLLM doesn't know this model's price. The monthly limit then can't work. Tell the user, and suggest a limit at the provider instead.

| Result | Meaning |
| --- | --- |
| 401 | Wrong key. `Invalid API key` is Twill's key; an error naming the provider is the provider's key |
| 403 | The key may not use this model |
| 404, or "model not found" | Wrong model name in `config.yaml` |
| 429 with `credit_balance_exhausted` or `insufficient_quota` | No credits at the provider. Only the user can fix this, so ask now |
| 200 without `Alice` | The model didn't read the PDF. Choose another one |

## End-to-end check

Once Twill runs, use two of its own tests. They make real, paid calls, which the user agreed to, and clean up after themselves:

```bash
docker compose --env-file local.env --profile test build twill-test > ~/twill-test-build.log 2>&1
docker compose --env-file local.env --profile test run --rm --no-deps twill-test --test chat.assistant --test ingestion.pdf-default
```

`chat.assistant` covers the assistant using Twill's tools. `ingestion.pdf-default` covers reading a document. Both must say `PASS`. If a line called `coverage` says `FAIL`, ignore that line only: it's about the tests that weren't selected.

If one fails, read the reason in its output and in the logs of `twill-ml` and `twill-apache`. If it isn't a mistake you can fix, don't stop: finish the installation, then tell the user what won't work (the chat inside Twill, or reading documents) and offer another model or provider.

## Change something later

| Change | How |
| --- | --- |
| Monthly limit | The command below. Nothing needs restarting |
| Provider key | The user types it into a new `llm-credentials.env`. Copy that to `data/litellm/`, run the commands below, then the quick check |
| Provider or models | Change `data/litellm/config.yaml` and, for a new provider, its key line. Then `docker compose --env-file local.env up -d --force-recreate --wait litellm`, the quick check and the end-to-end check |
| Connection option | Change the lines in `local.env`, then `docker compose --env-file local.env up -d twill-ml twill-apache`, then the end-to-end check |

To replace the provider key, here OpenAI's:

```bash
umask 077
e=data/litellm/litellm.env
{ grep -v '^OPENAI_API_KEY=' $e; grep -E '^OPENAI_API_KEY=.' data/litellm/llm-credentials.env; } > $e.new &&
  mv $e.new $e && rm data/litellm/llm-credentials.env
docker compose --env-file local.env up -d --wait litellm
```

To change the limit, set the new one in the first line:

```bash
limit=50
master=$(sed -n 's/^LITELLM_MASTER_KEY=//p' data/litellm/litellm.env)
key=$(sed -n 's/^TWILL_LITELLM_API_KEY=//p' local.env)
printf 'header = "Authorization: Bearer %s"\ndata = "{\\"key\\": \\"%s\\", \\"max_budget\\": %s}"\n' "$master" "$key" "$limit" |
  curl -sS -K - -H 'Content-Type: application/json' http://127.0.0.1:4000/key/update | grep -o '"max_budget": *[0-9.]*'
```

It must print the new limit. What was spent this month still counts. If the new limit is higher than the one at the provider, mention that one too.

Record the change in `~/twill-install/answers.md`.
