# AWS Bedrock directly

Twill can call Bedrock without LiteLLM. Use this only if the user needs it: it takes more setup, and nothing limits the spending.

## What the user does in AWS

1. **Create an IAM user** for Twill, without console access: IAM > Users > Create user.
2. **Give it two permissions:** `bedrock:InvokeModel` and `bedrock:InvokeModelWithResponseStream`. `bedrock:ListInferenceProfiles` is optional and lets you look up model IDs.
3. **Create an access key** for that user and put both parts into `llm-credentials.env`. Only these long-lived keys work. Roles, SSO and temporary keys don't, because Twill doesn't pass on session tokens.
4. **Check model access** for the chosen models in the Bedrock console, in the chosen region.
5. **Set an alert** in AWS Budgets, because Twill and Bedrock won't stop by themselves.

## What goes into `local.env`

Copy `llm-credentials.env` to `data/litellm/` in Twill's folder (`mkdir -p` it first), and move the two keys over without opening either file:

```bash
sed -n -e 's/^AWS_ACCESS_KEY_ID=\(.\)/TWILL_BEDROCK_ACCESS_KEY_ID=\1/p' \
  -e 's/^AWS_SECRET_ACCESS_KEY=\(.\)/TWILL_BEDROCK_SECRET_ACCESS_KEY=\1/p' data/litellm/llm-credentials.env >> local.env
sed -i.bak 's/^TWILL_AWS_REGION=.*/TWILL_AWS_REGION=<region>/' local.env && rm local.env.bak data/litellm/llm-credentials.env
grep -cE '^TWILL_BEDROCK_(ACCESS_KEY_ID|SECRET_ACCESS_KEY)=.' local.env
```

It must print `2`. Then add one of these:

**OpenAI models (tested in `us-east-1`):**

```dotenv
TWILL_BEDROCK_MODEL_FAMILY=openai
TWILL_BEDROCK_GPT_LUNA_MODEL_ID=us.openai.gpt-6-luna
TWILL_BEDROCK_GPT_SOL_MODEL_ID=us.openai.gpt-6-sol
```

Use these inference-profile IDs. The bare `openai.*` IDs don't work. Other regions have other prefixes: look them up with `aws bedrock list-inference-profiles`.

**Claude models (not tested in this setup):** set `TWILL_BEDROCK_MODEL_FAMILY=claude` and the IDs of Haiku 4.5, Sonnet 4.6 and Opus 4.7 for `TWILL_BEDROCK_HAIKU_MODEL_ID`, `TWILL_BEDROCK_SONNET_MODEL_ID` and `TWILL_BEDROCK_OPUS_MODEL_ID`. Don't use the 5.5 models here: they refuse some of the settings Twill sends.
