# Assistant Model Selection Specification

## Purpose

Governs which model serves a given assistant turn, and how extended thinking is configured alongside it. It covers automatic selection, explicit per-request override, how a selection the provider rejects fails visibly, and how the requested and resolved configuration are reported to clients.

## Requirements

### Requirement: The request selects the model that serves the turn

The chat endpoint (`/scripts/llm-api/tools/aws-claude-tools.php`) SHALL resolve the serving model from the request's `m` parameter over four outcomes: **auto** classifies the latest request and chooses the configured family's information or deliverable model; **alias** selects a case-insensitive `haiku`, `sonnet`, `opus`, `gpt_sol`, `gpt_luna`, `litellm_basic`, or `litellm_pro`; **explicit id** passes any other syntactically valid value verbatim as a model identifier; **default** uses the configured family's default chat model when `m` is absent or empty.

Explicit aliases SHALL override the default family and SHALL bypass classification. Opaque Bedrock IDs SHALL NOT be checked against an allowlist. A value longer than 200 characters or with characters other than letters, digits and `.`, `_`, `:`, `/`, `-` SHALL be rejected before any model call. The two LiteLLM selectors SHALL use the corresponding gateway alias, independent of the default family. `litellm:basic` and `litellm:pro` SHALL resolve to the same aliases. An unknown alias starting with `litellm_` or `litellm:` SHALL yield the typed selection error. An exact match to a configured GPT model ID SHALL select its GPT adapter. Other opaque IDs SHALL be sent to Bedrock Converse unchanged.

#### Scenario: An alias selects a model the endpoint owns
- **WHEN** a request sets `m=GPT_SOL` with Claude as the configured default family
- **THEN** the configured `gpt_sol` model serves the turn without classification

#### Scenario: An unrecognised identifier is passed through
- **WHEN** a request supplies a syntactically valid opaque Bedrock identifier that matches no configured model
- **THEN** the identifier is passed unchanged to Converse without an allowlist check

#### Scenario: A configured GPT ID uses Responses
- **WHEN** an explicit ID exactly matches `BEDROCK_GPT_LUNA_MODEL_ID`
- **THEN** the request uses the Responses API with that ID

#### Scenario: An absent parameter keeps the default
- **WHEN** a request omits or empties `m`
- **THEN** the family's default chat model serves it without a classifier call

#### Scenario: A malformed value is refused before the call
- **WHEN** `m` exceeds the permitted length or character set
- **THEN** the endpoint refuses the turn with a typed error and makes no model call

#### Scenario: A qualified selector chooses the gateway
- **WHEN** a request sets `m=litellm_pro` with Claude as the configured default family
- **THEN** the configured LiteLLM pro model serves the turn without classification

### Requirement: An explicit model bypasses automatic selection

When `m` names a model — by alias or by identifier — the endpoint SHALL NOT perform the automatic model classification: no classifier turn is issued, and the classifier's outcome cannot override the selection.

#### Scenario: No classifier turn on an explicit selection

- **WHEN** a request names a model by alias or identifier
- **THEN** no classification call is made and the named model serves the turn regardless of what the classifier would have chosen

#### Scenario: Automatic routing still classifies

- **WHEN** a request sets `m` to `auto`
- **THEN** the classifier runs and its choice serves the turn

### Requirement: Extended thinking follows the selection and is overridable

Bedrock SHALL use the boolean `thinking` control to select family-specific reasoning parameters. Claude SHALL use adaptive thinking when thinking is on, with alias defaults of false for Haiku and true for Sonnet and Opus. Default Bedrock chat without `m` SHALL use thinking false. The `gpt_sol` alias SHALL default to true and `gpt_luna` to false. An explicit opaque Bedrock ID SHALL default to false. A matching GPT ID SHALL use that logical GPT model's mapping. Other opaque Bedrock IDs SHALL be treated like Claude models.

For `gpt_sol`, true/false SHALL map to reasoning effort high/low. For `gpt_luna`, true/false SHALL map to high/none. GPT requests SHALL NOT carry Claude adaptive-thinking fields or a sampling temperature. Turning thinking off for `gpt_sol` therefore lowers its effort and doesn't disable reasoning.

For explicit selections, a parseable `thinking` parameter SHALL override the selection's default, including literal false-valued strings. With absent/empty `m` or `m=auto`, the override SHALL be ignored. Auto information and deliverable SHALL use true and true for Claude, and false and true for OpenAI and LiteLLM. Default chat, classification and document-date inference SHALL use false. Explicit `litellm_basic` and `litellm_pro` selectors SHALL default to false and true respectively. LiteLLM SHALL send `reasoning.effort` as `high` for true and `low` for false, and PHP SHALL report the requested effort in selection diagnostics.

#### Scenario: An alias turn takes its model's thinking default
- **WHEN** an explicit Sonnet or Opus alias has no thinking override
- **THEN** adaptive thinking is enabled without temperature

#### Scenario: An alias for a model without extended thinking does not enable it
- **WHEN** an explicit Haiku alias has no thinking override
- **THEN** adaptive thinking remains disabled

#### Scenario: Thinking can be turned off on an alias
- **WHEN** `m=gpt_sol&thinking=false`
- **THEN** `gpt_sol` uses low effort and no Claude thinking fields or temperature

#### Scenario: Thinking can be turned on for an unknown model
- **WHEN** an opaque unknown ID is selected with `thinking=true`
- **THEN** adaptive thinking is requested, and a rejection by the provider is reported

#### Scenario: A false-valued parameter is not read as true
- **WHEN** `m=gpt_luna&thinking=false`
- **THEN** `gpt_luna` uses effort `none` rather than `high`

#### Scenario: Automatic routing keeps its own configuration
- **WHEN** `m=auto` and a thinking override are both supplied
- **THEN** the chosen family's role-specific setting applies and the override is ignored

#### Scenario: Both GPT models support an explicit true
- **WHEN** either GPT alias is selected with `thinking=true`
- **THEN** the model uses high effort

#### Scenario: LiteLLM accepts an explicit thinking override
- **WHEN** a caller selects `litellm_pro` with `thinking=false`
- **THEN** PHP sends low effort to the gateway and reports the requested effort in debug diagnostics

### Requirement: A selection the provider rejects fails visibly

A named model that the provider rejects — unknown, unavailable in the region, or not entitled to the account — SHALL surface as the endpoint's typed error line for that turn. The endpoint SHALL NOT silently substitute a different model for a model the caller named, because a caller that believes it pinned a model would otherwise attribute another model's output to its selection. The rejection SHALL be recorded in the server log with the requested value.

#### Scenario: An unavailable model is reported, not substituted

- **WHEN** a request names a model the provider rejects
- **THEN** the turn ends with a typed error naming the failure, and no other model answers in its place

#### Scenario: The rejected selection is logged

- **WHEN** a named model is rejected by the provider
- **THEN** the server log records the requested value alongside the failure

### Requirement: Debug turns state the requested and the resolved configuration

On a request with `debug` enabled, the endpoint SHALL emit a model-selection diagnostic naming the value requested, the model resolved, which outcome applied, and whether extended thinking was enabled. The diagnostic SHALL NOT appear on a non-debug turn.

#### Scenario: A client checks that its selection took effect

- **WHEN** a debug-enabled request names a model
- **THEN** the stream carries a diagnostic naming the requested value, the resolved model, the outcome, and the thinking setting

#### Scenario: The routed model is named on an automatic turn

- **WHEN** a debug-enabled request sets `m` to `auto`
- **THEN** the diagnostic names the branch the classifier chose and the model it resolved to

### Requirement: Model selection is documented in the API contract

`twill-test/contracts/php-endpoints.yaml` SHALL document the `m` and `thinking` request parameters, the aliases, how configured and unknown IDs are handled, the role defaults of each family, the reasoning settings, how a rejected model is reported, and the configuration for direct Bedrock and LiteLLM. `m` and `thinking` SHALL be read from the request parameters, not from the JSON body.

#### Scenario: The endpoint contract describes the parameters
- **WHEN** an implementer reads the chat endpoint's contract
- **THEN** explicit and default selection, configuration and thinking settings are specified

### Requirement: The frontend asks for automatic selection

Twill's own frontend SHALL send `m=auto` with every turn. A client that omits `m` SHALL get the configured family's default chat model without classification. The configured family SHALL NOT change which parameter a client sends.

#### Scenario: A question from the assistant page
- **WHEN** a member sends a question on the assistant page
- **THEN** the request carries `m=auto` and the classifier chooses the model

#### Scenario: A client omits the parameter
- **WHEN** another client sends a turn without `m`
- **THEN** the default chat model answers and no classifier call is made

### Requirement: The configured family selects the model for every role

`BEDROCK_MODEL_FAMILY` SHALL accept `claude`, `openai`, or `litellm` case-insensitively, with absent or empty meaning `claude`. Any other value SHALL produce a configuration error before a model is called. It SHALL select the following roles:

| Role | claude | openai | litellm |
| --- | --- | --- | --- |
| Default chat without `m` | Sonnet | `gpt_sol` | pro |
| Auto classifier | Haiku | `gpt_luna` | basic |
| Auto information answer | Sonnet | `gpt_luna` | basic |
| Auto deliverable answer | Opus | `gpt_sol` | pro |
| Document-date inference | Haiku | `gpt_luna` | basic |
| Document compression | Haiku | `gpt_luna` | basic |
| Document extraction | Sonnet | `gpt_sol` | pro |

For document compression and extraction, PHP SHALL pass the alias to `twill-ml`, which calls the model.

The classifier SHALL answer `information` or `deliverable`. A provider failure or any other answer SHALL select the active family's information branch; it SHALL NOT switch to another family. When any other call fails, no other model SHALL take its place.

#### Scenario: Claude is the default family
- **WHEN** `BEDROCK_MODEL_FAMILY` is absent
- **THEN** all roles use the Claude column

#### Scenario: One setting switches the default family
- **WHEN** `BEDROCK_MODEL_FAMILY` is `openai`
- **THEN** every role uses the OpenAI column, while explicit aliases can still select Claude

#### Scenario: Routing failure stays within the selected family
- **WHEN** the OpenAI classifier fails or returns neither supported label
- **THEN** `gpt_luna` answers

#### Scenario: Automatic selection stays in LiteLLM
- **WHEN** the configured family is `litellm` and `m=auto`
- **THEN** `basic` classifies and serves information requests, and `pro` serves deliverable requests

### Requirement: Model configuration uses one operator-managed region

All direct PHP Bedrock model calls SHALL use one global `AWS_REGION`, with `eu-central-1` as the default when absent or empty.

PHP SHALL resolve the Claude and GPT model IDs from the lowercase settings corresponding to `BEDROCK_HAIKU_MODEL_ID`, `BEDROCK_SONNET_MODEL_ID`, `BEDROCK_OPUS_MODEL_ID`, `BEDROCK_GPT_SOL_MODEL_ID`, and `BEDROCK_GPT_LUNA_MODEL_ID`. The built-in settings in `settings.php` SHALL supply Claude IDs and empty GPT IDs, and an environment variable SHALL override the built-in setting. In an installation, `compose.yaml` SHALL always pass these variables from the `TWILL_BEDROCK_*_MODEL_ID` settings in `local.env`, so an ID left empty there counts as missing.

An empty or whitespace-only value after applying these overrides SHALL count as missing configuration. PHP SHALL report invalid or missing configuration for the selected real model through the operation's error response without substituting a model ID. LiteLLM SHALL use its effective gateway URL and tier settings.

Operators SHALL supply region-compatible IDs, including any required inference-profile prefix. PHP SHALL NOT discover compatible regions, add per-model region variables, repair IDs, or silently reroute to a different model/region. Duplicate configured IDs assigned conflicting logical-model settings SHALL be refused as ambiguous before inference.

#### Scenario: Unused GPT models need no configuration
- **WHEN** a request selects Claude and no GPT IDs are configured
- **THEN** it runs without looking up GPT configuration or constructing a GPT client

#### Scenario: Only the selected GPT ID is required
- **WHEN** a request selects `gpt_luna`, its ID is configured and the ID of `gpt_sol` is absent
- **THEN** `gpt_luna` answers in `AWS_REGION`

#### Scenario: The environment overrides the built-in model ID
- **WHEN** `BEDROCK_SONNET_MODEL_ID` is set to a valid ID other than the built-in one and a request selects Sonnet
- **THEN** PHP sends the ID from the environment to Bedrock

#### Scenario: Missing selected ID fails visibly
- **WHEN** a real request selects a configured model alias whose effective ID is empty or whitespace-only, including an explicit blank override of a built-in ID
- **THEN** PHP reports a configuration error that identifies the model ID setting before invoking the selected model

#### Scenario: Incompatible region and model are not repaired
- **WHEN** the provider rejects the configured ID in `AWS_REGION`
- **THEN** the configured ID and region remain unchanged and the normal failure response is used
