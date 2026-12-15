# Extraction Service Specification

## Purpose

`twill-ml` is the service that turns documents into knowledge graphs, compresses long documents, and finds similar items. This spec covers what all its operations share: the interface, the choice of language models, the embedding model, and the services it depends on. The operations have their own specs, whose names start with `extraction-`.

## Requirements

### Requirement: gRPC interface

`twill-ml` SHALL offer its operations as the gRPC service `MlService`, defined in `twill-api/core-proto/src/main/protobuf/services/ml.proto`. It SHALL listen on the port from `API_PORT`, 9905 by default. Only other Twill services call it. In a Twill installation the port SHALL NOT be published outside the Compose network.

The operations that use a language model take a JSON object with options as text. `twill-ml` SHALL ignore options it doesn't know and numbers it can't read, and SHALL treat a text that isn't a JSON object as an empty one.

#### Scenario: The backend calls an operation

- **WHEN** the backend sends a valid request defined by the contract
- **THEN** `twill-ml` processes it and returns the response defined by the contract

#### Scenario: Options can't be read

- **WHEN** a request has an empty options text or one that isn't a JSON object
- **THEN** the operation runs with the default options

### Requirement: Choice of the language model

The options `llm_model` and `llm_mapping_model` SHALL accept these aliases, in any letter case:

| Alias | Model |
| --- | --- |
| `haiku`, `sonnet`, `opus` | Claude on AWS Bedrock |
| `gpt_sol`, `gpt_luna` | OpenAI on AWS Bedrock, through the Responses API |
| `litellm_basic`, `litellm_pro` | a model behind the LiteLLM gateway, see [litellm-gateway](../litellm-gateway/spec.md) |
| `mock` | the local mock, see [extraction-llm-mock](../extraction-llm-mock/spec.md) |

`llm_mapping_model` applies to the confirmation of mappings and `llm_model` to everything else. Without `llm_mapping_model`, the mapping SHALL use `llm_model`. When a request names no model, or an unknown one, `twill-ml` SHALL use `litellm_basic` if `BEDROCK_MODEL_FAMILY` is `litellm`, and `haiku` otherwise.

When a model rejects a request or the call fails, the operation SHALL fail. It SHALL NOT continue with another model or with the mock.

#### Scenario: Extraction and mapping use different models

- **WHEN** the options contain `"llm_model": "SONNET"` and `"llm_mapping_model": "haiku"`
- **THEN** the mapping is confirmed by Haiku, and all other steps use Sonnet

#### Scenario: No model is named

- **WHEN** a request names no model and `BEDROCK_MODEL_FAMILY` is `claude` or `openai`
- **THEN** the operation uses Haiku

#### Scenario: The model call fails

- **WHEN** the selected model rejects the request
- **THEN** the operation reports the failure and calls no other model

### Requirement: Bedrock model IDs

The model ID of each Bedrock alias SHALL come from `BEDROCK_HAIKU_MODEL_ID`, `BEDROCK_SONNET_MODEL_ID`, `BEDROCK_OPUS_MODEL_ID`, `BEDROCK_GPT_SOL_MODEL_ID`, or `BEDROCK_GPT_LUNA_MODEL_ID`. The value is a model ID or an inference profile ID and SHALL be sent unchanged. There is no default. A missing ID SHALL only matter to calls of that model.

Calls SHALL go to the region from `AWS_REGION`, with the AWS credentials of the process. Claude and OpenAI models on Bedrock need no other key. The operator chooses model IDs that are available in the region; `twill-ml` doesn't look for another region.

#### Scenario: A model ID is missing

- **WHEN** an operation selects `gpt_sol` and `BEDROCK_GPT_SOL_MODEL_ID` is empty
- **THEN** the operation fails with an error that names the variable

#### Scenario: An unused model has no ID

- **WHEN** an operation selects `sonnet` and `BEDROCK_OPUS_MODEL_ID` is empty
- **THEN** the operation runs

### Requirement: Thinking

Each step that uses a language model has an option that turns thinking on, named in the spec of the operation. `twill-ml` SHALL translate it for each model:

| Model | Thinking on | Thinking off |
| --- | --- | --- |
| Claude with the mode `adaptive` | adaptive thinking, effort `medium` | adaptive thinking, effort `low` |
| Claude with the mode `extended` | extended thinking with a budget of up to 4,000 tokens | no thinking |
| Claude with the mode `none` | no thinking | no thinking |
| `gpt_sol`, `litellm_basic`, `litellm_pro` | effort `high` | effort `low` |
| `gpt_luna` | effort `high` | effort `none` |

The mode of a Claude model SHALL come from `BEDROCK_HAIKU_THINKING_MODE`, `BEDROCK_SONNET_THINKING_MODE`, or `BEDROCK_OPUS_THINKING_MODE`. The default is `extended` for Haiku and `adaptive` for Sonnet and Opus. Any other value SHALL make calls of that model fail with an error that names the variable. Extended thinking needs an output limit above 1,024 tokens; with a lower one the call SHALL fail.

#### Scenario: Thinking with an adaptive model

- **WHEN** a step with thinking on uses Sonnet in the mode `adaptive`
- **THEN** the request asks for adaptive thinking with the effort `medium`

#### Scenario: Thinking off with GPT Luna

- **WHEN** a step with thinking off uses `gpt_luna`
- **THEN** the request has the reasoning effort `none`

#### Scenario: Unknown thinking mode

- **WHEN** `BEDROCK_HAIKU_THINKING_MODE` is `on` and an operation uses Haiku
- **THEN** the operation fails with an error that names the variable and the allowed values

### Requirement: Documents and text as model input

`twill-ml` SHALL send a PDF to the model unchanged, as a document block to Claude and as a PDF file input to the other models. It SHALL NOT extract the text of a PDF or turn its pages into images. Documents and instructions SHALL keep their order in the request. Content that the request format of the selected model can't carry SHALL make the call fail instead of being left out.

#### Scenario: A PDF goes to an OpenAI model

- **WHEN** an operation with a PDF uses `gpt_sol`
- **THEN** the request contains the original bytes of the PDF as a file, in the same order relative to the instructions as for Claude

### Requirement: Output limit and incomplete answers

The output limit of an operation SHALL be sent to the model unchanged. For models that count reasoning as output, it covers the reasoning as well as the answer. The answer SHALL contain only the text of the model, without its reasoning. An empty answer is valid.

When the model stops at the output limit, `twill-ml` SHALL log a warning and use the answer it got. When an OpenAI or LiteLLM response fails or is incomplete for any other reason, the operation SHALL fail. `twill-ml` SHALL log the token usage of each call when the model reports it.

#### Scenario: The answer reaches the output limit

- **WHEN** a model stops because of the output limit
- **THEN** the operation continues with the text it got, and the log contains a warning

#### Scenario: A response is blocked by a content filter

- **WHEN** an OpenAI or LiteLLM response is incomplete because of a content filter
- **THEN** the operation fails with an error that gives the reason

### Requirement: Local multilingual embeddings

`twill-ml` SHALL compute text embeddings itself, with the SentenceTransformer model `paraphrase-multilingual-MiniLM-L12-v2`. No text SHALL leave the installation for this.

The model SHALL be kept in the folder `emb-model`, which is `data/ml/emb-model` on the host of an installation. When the folder is empty at the first use, `twill-ml` SHALL download the model and save it there. When it isn't empty, `twill-ml` SHALL load the model from it without using the network, also if it holds another model.

#### Scenario: First use

- **WHEN** an operation first needs embeddings and `emb-model` is empty
- **THEN** the model is downloaded and saved in the folder

#### Scenario: Later use

- **WHEN** the service restarts and `emb-model` holds a model
- **THEN** the model is loaded from the folder without the network

#### Scenario: The folder holds an incomplete model

- **WHEN** `emb-model` isn't empty and its files can't be loaded
- **THEN** the operation fails, and the files are neither replaced nor downloaded again

### Requirement: Services it depends on

`twill-ml` SHALL read documents from the S3 bucket `MAIN_S3_BUCKET_NAME`, at `S3_ENDPOINT` when it is set. It SHALL keep embeddings in the OpenSearch index `resource_embeddings` at `OPENSEARCH_HOSTNAME`, and read the details and related items of existing items from the data service of the backend at `DATASERVICE_HOSTNAME`. Both the search and the data service get the user, their permissions, and the scope of the request, so that an operation sees only what the user can see.

#### Scenario: An operation needs details of an item

- **WHEN** an extraction step needs the names and notes of an item in the knowledge base
- **THEN** `twill-ml` asks the data service for them, with the user and permissions from the request
