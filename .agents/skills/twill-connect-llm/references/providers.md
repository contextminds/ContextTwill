# LLM providers for LiteLLM next to Twill

The `model` lines go into `data/litellm/config.yaml`, under `basic` and `pro`. The key goes into `data/litellm/litellm.env`.

"Tested" means both models passed the quick check and Twill passed the end-to-end check. "Not tested with Twill yet" means it may work: say so, let the user decide, and rely on the two checks. LiteLLM translates Twill's requests for every provider except OpenAI, and documents and multi-step tool use are where that can go wrong.

Prices are in US dollars per million tokens (input / output), from LiteLLM v1.112.2's price list, December 2026. Check the provider's page before quoting them.

## OpenAI (suggested)

- **Status:** tested with Twill on 2026-12-15
- **Key:** <https://platform.openai.com/api-keys>. The account needs credits: <https://platform.openai.com/settings/organization/billing/>. A ChatGPT subscription doesn't include them.
- **Spending limit:** <https://platform.openai.com/settings/organization/limits>
- **Models:** `basic`: `openai/gpt-6-luna` ($0.10 / $0.50). `pro`: `openai/gpt-6-sol` ($2 / $10).
- **Key line:** `api_key: os.environ/OPENAI_API_KEY`
- **Prices:** <https://openai.com/api/pricing/>

## Anthropic

- **Status:** not tested with Twill yet
- **Key:** <https://platform.claude.com/settings/keys>. Credits and limits: <https://platform.claude.com/settings/billing>. A Claude subscription doesn't include them.
- **Models:** `basic`: `anthropic/claude-haiku-5-5` ($0.10 / $0.50). `pro`: `anthropic/claude-sonnet-5-5` ($2 / $10).
- **Key line:** `api_key: os.environ/ANTHROPIC_API_KEY`
- **Extra setting:** `modify_params: true` under `litellm_settings`. Without it, Claude can refuse the second step of a tool call.
- **Prices:** <https://claude.com/pricing#api>

## Google Gemini

- **Status:** not tested with Twill yet
- **Key:** <https://aistudio.google.com/apikey>. Turn on billing for the key's project there.
- **Models:** `basic`: `gemini/gemini-3.5-flash-lite` ($0.30 / $2.50). `pro`: `gemini/gemini-4-argon` ($2 / $10).
- **Key line:** `api_key: os.environ/GEMINI_API_KEY`
- **Prices:** <https://ai.google.dev/gemini-api/docs/pricing>

## AWS Bedrock through LiteLLM

- **Status:** not tested with Twill yet. The same models are tested without LiteLLM: see [bedrock.md](bedrock.md).
- **Key:** an IAM user's access key, set up as in [bedrock.md](bedrock.md). In `litellm.env`, use `AWS_ACCESS_KEY_ID`, `AWS_SECRET_ACCESS_KEY` and `AWS_REGION_NAME`.
- **Models:** `basic`: `bedrock/us.openai.gpt-6-luna` ($0.11 / $0.55). `pro`: `bedrock/us.openai.gpt-6-sol` ($2.20 / $11). Remove the `api_key` lines.

## Check the key

Do this in phase 1, from the computer that has `llm-credentials.env`. Put in the two models the user chose, without the part before `/`. For each model, the first request is free and the second costs a tiny fraction of a cent. Only codes and error names are printed, never the key.

**OpenAI:**

```bash
cd ~/twill-install && umask 077
sed -n 's/^OPENAI_API_KEY=\(.*\)/header = "Authorization: Bearer \1"/p' llm-credentials.env > .check
for m in gpt-6-luna gpt-6-sol; do
  curl -s -o .out -w "$m listed: %{http_code}\n" -K .check "https://api.openai.com/v1/models/$m"
  curl -s -o .out -w "$m paid: %{http_code}\n" -K .check -H 'Content-Type: application/json' \
    -d "{\"model\":\"$m\",\"input\":\"Say OK\",\"max_output_tokens\":16}" https://api.openai.com/v1/responses
  grep -oE '"(code|type)": *"[a-z_]+"' .out | grep -iE 'error|credit|quota|key|limit'
done; rm -f .check .out
```

**Anthropic:**

```bash
cd ~/twill-install && umask 077
{ sed -n 's/^ANTHROPIC_API_KEY=\(.*\)/header = "x-api-key: \1"/p' llm-credentials.env; echo 'header = "anthropic-version: 2023-06-01"'; } > .check
for m in claude-haiku-5-5 claude-sonnet-5-5; do
  curl -s -o .out -w "$m listed: %{http_code}\n" -K .check "https://api.anthropic.com/v1/models/$m"
  curl -s -o .out -w "$m paid: %{http_code}\n" -K .check -H 'Content-Type: application/json' \
    -d "{\"model\":\"$m\",\"max_tokens\":16,\"messages\":[{\"role\":\"user\",\"content\":\"Say OK\"}]}" https://api.anthropic.com/v1/messages
  grep -oE '"message": *"[^"]*"' .out
done; rm -f .check .out
```

**Gemini:**

```bash
cd ~/twill-install && umask 077
sed -n 's/^GEMINI_API_KEY=\(.*\)/header = "x-goog-api-key: \1"/p' llm-credentials.env > .check
for m in gemini-3.5-flash-lite gemini-4-argon; do
  curl -s -o .out -w "$m listed: %{http_code}\n" -K .check "https://generativelanguage.googleapis.com/v1beta/models/$m"
  curl -s -o .out -w "$m paid: %{http_code}\n" -K .check -H 'Content-Type: application/json' \
    -d '{"contents":[{"parts":[{"text":"Say OK"}]}]}' "https://generativelanguage.googleapis.com/v1beta/models/${m}:generateContent"
  grep -oE '"status": *"[A-Z_]+"' .out
done; rm -f .check .out
```

| Code | Tell the user |
| --- | --- |
| 200 for both requests | The key works |
| 401 or 403, or at Google 400 for both requests | The key is wrong, incomplete or restricted. Create a new one |
| 404 | This account can't use that model. Choose another pair |
| `listed` is 200, but `paid` is 429 or 400 | Usually no credits or billing: OpenAI says `credit_balance_exhausted` or `insufficient_quota`, the others say it in words. Add credits on the billing page now, before you start working alone |
