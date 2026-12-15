# Twill installation

Answers and decisions for the agent that installs Twill. Never write keys, passwords or other
secrets here. A later session reads this file to continue without asking again.

phase: 1
target:
ssh:
hostname:
certificate:
certificate_key:
allow_ips:
firewall:
http_port: 80
origin:
checkout_dir: ~/ContextTwill
existing_checkout:
apps:
chatgpt_plan:
llm_connection: litellm
llm_provider: openai
llm_gateway_url:
llm_basic_model:
llm_pro_model:
llm_monthly_limit_usd: 20
bedrock_region:
bedrock_family:
permissions:
workspace_id:

## Open questions

## Log

- phase 1 started
