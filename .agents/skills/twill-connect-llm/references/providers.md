# LLM providers for LiteLLM next to Twill

The `model` lines go into `data/litellm/config.yaml`, under `basic` and `pro`. The key goes into `data/litellm/litellm.env`.

"Tested" means both models passed the quick check and Twill passed the end-to-end check. "Not tested with Twill yet" means it may work: say so, let the user decide, and rely on the two checks. LiteLLM translates Twill's requests for every provider except OpenAI, and documents and multi-step tool use are where that can go wrong.

Prices are in US dollars per million tokens (input / output), from LiteLLM v1.112.2's price list, December 2026. Check the provider's page before quoting them.

## OpenAI (suggested)

- **Status:** not tested with Twill yet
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

Do this in phase 1, from the computer that has `llm-credentials.env`. Each command prints only the HTTP code, never the key. The second request of each pair costs a tiny fraction of a cent.

**OpenAI:**

```bash
cd ~/twill-install
sed -n 's/^OPENAI_API_KEY=\(.*\)/header = "Authorization: Bearer \1"/p' llm-credentials.env > .check && chmod 600 .check
for m in gpt-6-luna gpt-6-sol; do curl -s -o .out -w "$m list %{http_code}\n" -K .check "https://api.openai.com/v1/models/$m"; done
for m in gpt-6-luna gpt-6-sol; do curl -s -o .out -w "$m paid %{http_code}\n" -K .check -H 'Content-Type: application/json' -d "{\"model\":\"$m\",\"input\":\"Say OK\",\"max_output_tokens\":16}" https://api.openai.com/v1/responses; done
grep -o '"code": *"[^"]*"' .out; rm -f .check .out
```

**Anthropic:** the same, with the headers `x-api-key` and `anthropic-version: 2023-06-01`, and `{"model":"…","max_tokens":16,"messages":[{"role":"user","content":"Say OK"}]}` to `https://api.anthropic.com/v1/messages`.

**Gemini:** the same, with the header `x-goog-api-key`, and `{"contents":[{"parts":[{"text":"Say OK"}]}]}` to `https://generativelanguage.googleapis.com/v1beta/models/<model>:generateContent`.

| Code | Tell the user |
| --- | --- |
| 200 | The key works |
| 401 or 403 | The key is wrong, incomplete or restricted. Create a new one |
| 404 | This account can't use that model. Choose another pair |
| 429 | Usually no credits (`credit_balance_exhausted`, `insufficient_quota`). Add credits on the billing page now, before you start working alone |
