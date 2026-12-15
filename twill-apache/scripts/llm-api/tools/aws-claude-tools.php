<?php
/**
 * Bedrock assistant API with tools: Claude Converse and GPT Responses.
 *
 * Legacy callable names are retained for include-only consumers. Model policy
 * lives in BedrockModelConfig; adapters share the existing tool/envelope layer.
 *
 * Usage:
 * - Send a POST request with a JSON body containing:
 *   - messages: Array of message objects with role and content
 *   - tools: (Optional) Array of tool definitions
 *   - toolsToUse: (Optional) Array of tool names from the tool catalog (tool-defs.template.json
 *     expanded per workspace by ToolDefsBuilder) to send to Bedrock
 *   - systemPrompt: (Optional) Replaces the workspace system prompt for this
 *     turn (assistant-system-prompt capability). Non-empty string only; empty,
 *     null or non-string values fall back to the workspace prompt. Framing
 *     only: tool availability and authentication are unaffected. ${clientName}
 *     and ${customization.clientName} are substituted as in the workspace prompt.
 *
 *
 * The script will:
 * 1. Stream Claude's responses directly to the client
 * 2. Detect when Claude wants to use a tool
 * 3. Execute the tool and send the result back to Claude
 * 4. Continue the conversation until a final response is received
 */

$aws_claude_tools_include_only = defined('AWS_CLAUDE_TOOLS_INCLUDE_ONLY') && AWS_CLAUDE_TOOLS_INCLUDE_ONLY;
if (!$aws_claude_tools_include_only) {
    header("Access-Control-Allow-Origin: *");
    header("Access-Control-Allow-Headers: Authorization");
    header("Content-Type: text/plain; charset=UTF-8");
    header("Cache-Control: no-cache");

    // Guarantee the response body is always valid newline-delimited JSON: keep PHP
    // from injecting HTML warnings/notices into the stream (they still reach the
    // error log), and convert an otherwise-uncatchable fatal into a final
    // {"error": …} line via the shutdown handler. error_log/log_errors are
    // untouched. Registered before the requires so a fatal during bootstrap is
    // reported as JSON too.
    ini_set('display_errors', '0');
    ini_set('html_errors', '0');
    register_shutdown_function('emitFatalStreamError');
}

require_once('../../cm_sla_and_caching.php');
require_once('../../docmap-api/document_mapper.php');
require_once('../../settings.php');
require '../../vendor/autoload.php';
require_once(__DIR__ . '/tool-service.php');
require_once(__DIR__ . '/llm-mock.php');
require_once(__DIR__ . '/bedrock-invocation.php');
require_once(__DIR__ . '/bedrock-responses-conversation.php');

use Aws\BedrockRuntime\BedrockRuntimeClient;
use Aws\Exception\AwsException;

define('CLAUDE_MODEL_HAIKU_ROUTER', (new BedrockModelConfig())->bedrockModelId('haiku'));
define('CLAUDE_MODEL_SONNET_INFORMATION', (new BedrockModelConfig())->bedrockModelId('sonnet'));
define('CLAUDE_MODEL_OPUS_DELIVERABLE', (new BedrockModelConfig())->bedrockModelId('opus'));
define('CLAUDE_BEDROCK_REGION', getenv('AWS_REGION') ?: 'eu-central-1');

// assistant-turn-trace: this instance's error_log goes to CloudWatch, which
// truncates a single message at around 7900 characters. A conversation record
// longer than the threshold is written as numbered parts, so a lost part is
// visible as a gap rather than a silent shortening. 7500 leaves margin —
// a boundary landing early costs nothing, one landing late costs a record.
define('BM_LOG_CHUNK_BYTES', (int) (getenv('BM_LOG_CHUNK_BYTES') ?: 7500));

function createBedrockClient($region = null) {
    return new BedrockRuntimeClient([
        'version' => 'latest',
        'region'  => $region ?? (new BedrockModelConfig())->region()
    ]);
}

function createToolsS3Client($settings) {
    return createS3Client([
        'version' => 'latest',
        'region'  => $settings['aws_region'] ?? 'us-east-1'
    ]);
}

if (!$aws_claude_tools_include_only) {
    if($_SERVER['REQUEST_METHOD']=='OPTIONS') {
        http_response_code(200);
        exit;
    }

    // Any failure in request handling below becomes a typed {"error": …} line
    // rather than a truncated stream or an HTML error page. Failures surfacing
    // after streaming has begun keep HTTP 200 (headers already sent) and rely on
    // the trailing error line; pre-stream failures still set a 4xx/5xx status.
    try {
        $request_body = file_get_contents('php://input');
        $request_data = json_decode($request_body, true);
        $messages = isset($request_data['messages']) ? $request_data['messages'] : $request_data;
        $attachments = isset($request_data['attachments']) ? $request_data['attachments'] : [];
        // Debug output is enabled per-request (debug: true in the body) or for the
        // whole environment via $settings['debug']. FILTER_VALIDATE_BOOLEAN because
        // settings.php stores the flag as the STRINGS 'true'/'false' — a plain truth
        // test reads 'false' as true and would stream full request payloads from
        // production.
        $debug = (isset($request_data['debug']) && $request_data['debug'])
            || (isset($settings['debug'])
                && filter_var($settings['debug'], FILTER_VALIDATE_BOOLEAN));

        $model = CLAUDE_MODEL_SONNET_INFORMATION;
        $model_options = [];
        $customization = null;

        if (is_array($messages) && count($messages) > 0) {
            if (isset($messages[0]['role']) && $messages[0]['role'] == "system") {
                $messages = array_slice($messages, 1);
            }
        }

        $sla = null;

        if(!empty($messages)) {
            $sla = new CMSLAClient('gpt3');
            $userId = $sla->getUserId();

            if(!$userId) {
                http_response_code(400);
                emitStreamError('Only signed in users can use this service; provide a valid token.');
                exit;
            }

            $customization = WorkspaceCustomization::forWorkspace(
                $sla->getBackendClient(), $request_data['workspace'] ?? null);
            $tools = getToolsForRequest($request_data, $customization);
            $system_prompt = loadSystemPrompt($request_data, $customization);

            // assistant-model-selection: `m` is a real selector, not a boolean
            // opt-in to auto routing. $_REQUEST stays the source so today's
            // callers are unaffected.
            //
            // The syntactic guard runs here, BEFORE resolveModelForRequest() and
            // BEFORE any Bedrock call or log write of the payload — and the call
            // below is deliberately left UNWRAPPED (no try/catch): a failure
            // originating inside the auto-classifier route ($autoResolver, e.g. a
            // plain InvalidArgumentException from the AWS SDK's own request
            // validation) must still reach the outer catch (\Throwable) as a
            // logged 500, exactly as before this capability existed, rather than
            // being mislabelled as a bad `m`. Only a syntactically malformed `m`
            // — checked with the identical guard resolveModelForRequest() itself
            // uses — is answered with the 400 below.
            $mParam = isset($_REQUEST['m']) ? $_REQUEST['m'] : null;
            if ($mParam !== null && $mParam !== '' && !isSyntacticallyValidModelId($mParam)) {
                // The offending value is logged server-side only; the client
                // response deliberately never echoes it back.
                logForRequest('modelSelection: refused malformed m parameter: ' . json_encode($mParam));
                http_response_code(400);
                emitStreamError('Invalid model parameter');
                exit;
            }

            // The requestId echo lives here — below BOTH guards above — on
            // purpose (finding I1): this endpoint streams with output
            // buffering off, so the first byte written commits the response
            // headers. Echoing before either guard made the guard's own
            // http_response_code() a silent no-op, turning a 400 refusal into
            // a 200 that just happened to carry an error line too. The id
            // itself is still requestId()'s first call for this request when
            // execution reaches here, same value a log write would produce.
            if ($debug) {
                echo json_encode(['debug' => ['requestId' => requestId()]]);
                echo "\n";
                flush();
            }

            if (llmMockEnabled()) {
                logForRequest('LLM mock enabled for PHP chat endpoint');
                if ($debug) {
                    echo json_encode(['debug' => ['modelSelection' => [
                        'requested' => $mParam,
                        'resolved' => 'mock',
                        'mode' => 'mock',
                        'thinking' => false,
                    ]]]) . "\n";
                    flush();
                }
                emitMockClaudeTurn($request_data, $debug, [
                    'sla' => $sla,
                    'workspace' => $request_data['workspace'] ?? null,
                    'settings' => $settings,
                    'customization' => $customization,
                ], $tools);
                exit;
            }

            $preparedMessages = null;
            $responsesInput = null;
            if ($mParam === 'auto' && (new BedrockModelConfig())->family() !== 'claude') {
                // Reject unsupported initial inputs before spending classifier tokens.
                // Reuse this adapter so preflight does not consume a single-use stream twice.
                $preparedMessages = structureMessagesForBedrock($messages, $attachments, true);
                $responsesInput = new BedrockResponsesInput();
                $responsesInput->messages($preparedMessages);
            }
            list($model, $model_options, $modelSelection, $selection) = resolveModelForRequest(
                $mParam,
                requestedThinking(),
                function () use ($request_data, $messages) {
                    return selectModelForAutoRequest($request_data, $messages);
                }
            );

            if ($debug) {
                echo json_encode(['debug' => ['modelSelection' => $modelSelection]]);
                echo "\n";
                flush();
            }

            $preparedMessages = $preparedMessages ?? structureMessagesForBedrock($messages, $attachments, $selection['adapter'] === 'responses');
            processClaudeConversation($preparedMessages, $system_prompt, $tools, $model, $sla, $model_options, $responsesInput, $selection);

            // Disabled SLA because inacessible
        //    if ($sla->validateSlaAndIncrement(1)) {
        //        // Process the conversation with Claude API via AWS Bedrock
        //        processClaudeConversation(structureMessagesForBedrock($messages), $system_prompt, $tools, $model, $sla, $model_options);
        //    } else {
        //        $sla->dieWith402();
        //    }
        } else {
            http_response_code(400);
            emitStreamError('missing param messages');
            exit;
        }
    } catch (\Throwable $t) {
        logForRequest('Aws Claude unhandled error: ' . $t->getMessage());
        if (!headers_sent()) {
            http_response_code(500);
        }
        emitStreamError('Internal error: ' . $t->getMessage());
    }
}

function loadSystemPrompt($request_data, $customization = null) {
    $c = $customization instanceof WorkspaceCustomization
        ? $customization : WorkspaceCustomization::defaults();

    $clientName = $c->companyName() ?: $c->framing()['clientNameFallback'];
    if (isset($request_data['clientName']) && is_scalar($request_data['clientName'])) {
        $clientName = (string) $request_data['clientName'];
    }

    // assistant-system-prompt: an optional caller-supplied prompt REPLACES the
    // workspace prompt for this turn. Framing only — tool availability stays
    // governed solely by toolsToUse/the workspace catalog and authentication is
    // unchanged. Empty, null or non-string values fall back to the workspace
    // prompt rather than blanking it, and a `role: system` first message stays
    // stripped and unpromoted (this field is the only system-prompt channel).
    if (isset($request_data['systemPrompt'])
            && is_string($request_data['systemPrompt'])
            && trim($request_data['systemPrompt']) !== '') {
        return str_replace(
            ['${clientName}', '${customization.clientName}'],
            $clientName,
            $request_data['systemPrompt']
        );
    }

    $promptFile = SkillCatalog::skillsDir($c->typeId()) . '/system-prompt.txt';
    if (!is_file($promptFile)) {
        $promptFile = SkillCatalog::skillsDir(null) . '/system-prompt.txt';
    }
    $systemPrompt = @file_get_contents($promptFile);
    if ($systemPrompt === false) {
        logForRequest('Unable to load system prompt from ' . $promptFile);
        return null;
    }

    // ${customization.clientName} handled defensively for older prompt files
    return str_replace(['${clientName}', '${customization.clientName}'], $clientName, $systemPrompt);
}

function getToolsForRequest($request_data, $customization = null) {
    if (isset($request_data['toolsToUse'])) {
        $toolsToUse = $request_data['toolsToUse'];
        if (!is_array($toolsToUse)) {
            $toolsToUse = [$toolsToUse];
        }

        $allowedTools = [];
        foreach ($toolsToUse as $toolName) {
            if (is_string($toolName) && $toolName !== '') {
                $allowedTools[$toolName] = true;
            }
        }

        $tools = [];
        foreach (loadToolDefinitions($customization) as $tool) {
            if (isset($tool['name']) && isset($allowedTools[$tool['name']])) {
                $tools[] = $tool;
            }
        }

        return $tools;
    }

    if (!empty($request_data['tools'])) {
        return $request_data['tools'];
    }

    return loadToolDefinitions($customization);
}

function selectModelForAutoRequest($request_data, $fallback_messages) {
    global $debug;
    $lastMessageText = getLastRequestMessageText($request_data, $fallback_messages);
    $classification = classifyRequestForAutoModel($lastMessageText);
    $role = $classification === 'deliverable' ? 'deliverable' : 'information';
    $selection = (new BedrockModelConfig())->role($role);
    if ($debug) {
        echo json_encode(['debug' => ['autoModelRouting' => ['selected' => $role, 'model' => $selection['id']]]]);
        echo "\n";
    }
    logForRequest('Auto model routing selected ' . $role . ': ' . $selection['id']);
    return [$selection['id'], $selection['options'], $selection];
}

/**
 * Legacy Claude alias overview retained for include-only consumers. The active
 * five-model selector is BedrockModelConfig; this helper does not resolve GPT IDs.
 */
function modelAliases() {
    return [
        'haiku'  => ['model' => CLAUDE_MODEL_HAIKU_ROUTER,       'thinking' => false],
        'sonnet' => ['model' => CLAUDE_MODEL_SONNET_INFORMATION, 'thinking' => true],
        'opus'   => ['model' => CLAUDE_MODEL_OPUS_DELIVERABLE,   'thinking' => true],
    ];
}

/**
 * assistant-model-selection: a CHARSET check, not an id-correctness check. Model
 * identifiers change on the provider's schedule and independently of this code,
 * so this function must never need updating when AWS renames or releases a
 * model. It exists only to keep a malformed value out of the client library and
 * out of the log.
 */
function isSyntacticallyValidModelId($m) {
    return BedrockModelConfig::isValidModelId($m);
}

/**
 * assistant-model-selection (D5a): the `thinking` request parameter as a
 * tri-state — true | false | null (absent). FILTER_VALIDATE_BOOLEAN because
 * every client sends the STRING "false" for false, which a bare truth test
 * reads as true; the resulting bug is invisible because the turn still succeeds.
 */
function requestedThinking() {
    if (!isset($_REQUEST['thinking'])) {
        return null;
    }
    return filter_var($_REQUEST['thinking'], FILTER_VALIDATE_BOOLEAN, FILTER_NULL_ON_FAILURE);
}

/**
 * Legacy Converse option builder. The shared selector owns new role/effort policy;
 * streaming temperature remains omitted regardless of this compatibility helper.
 */
function thinkingOptions($enabled) {
    if (!$enabled) {
        return [];
    }
    return [
        'additionalModelRequestFields' => ['thinking' => ['type' => 'adaptive']],
        'omitTemperature' => true,
    ];
}

/**
 * Resolve which model serves this turn,
 * over four outcomes.
 *
 *   default  — the configured family's default chat role; thinking is ignored.
 *   auto     — the classifier route decides; `thinking` is ignored and logged.
 *   alias    — a case-insensitive alias owned by BedrockModelConfig.
 *   id       — exact configured GPT IDs use Responses; other opaque IDs retain
 *              Converse pass-through. Explicit IDs default to false thinking.
 *
 * An explicit selection (alias or id) SKIPS the classifier entirely — no router
 * turn is spent and the classifier's outcome cannot override the selection.
 *
 * $autoResolver is a zero-argument callable returning [$model, $options, $selection]; it is
 * injected so a test can prove the classifier was not entered without issuing a
 * live Bedrock call.
 *
 * @throws InvalidArgumentException on a value outside the permitted length or
 *         character set — thrown BEFORE any Bedrock call or log write.
 */
function resolveModelForRequest($m, $thinking, callable $autoResolver) {
    if ($m !== null && $m !== '' && !isSyntacticallyValidModelId($m)) {
        throw new InvalidArgumentException('invalid model parameter');
    }
    $config = new BedrockModelConfig();
    $config->family();
    if ($m === 'auto') {
        if ($thinking !== null) {
            logForRequest('modelSelection: thinking parameter ignored for m=auto');
        }
        $auto = $autoResolver();
        $selection = $auto[2] ?? resolveBedrockInvocation($auto[0], $auto[1], $config);
        $selection['requested'] = 'auto';
        $selection['mode'] = 'auto';
    } else {
        if (($m === null || $m === '') && $thinking !== null) {
            logForRequest('modelSelection: thinking parameter ignored (no explicit model selected)');
        }
        $selection = $config->resolveRequest($m, $thinking, static function () {
            throw new LogicException('Explicit and default selections must not classify');
        });
    }
    $diagnostic = [
        'requested' => $selection['requested'], 'resolved' => $selection['id'],
        'mode' => $selection['mode'], 'thinking' => $selection['thinking'],
        'family' => $selection['family'], 'adapter' => $selection['adapter'], 'region' => $selection['region'],
        'effort' => $selection['options']['reasoning']['effort'] ?? null,
    ];
    if ($selection['family'] === 'litellm') {
        $diagnostic['provider'] = 'litellm';
        $diagnostic['reasoningMode'] = 'requested';
    }
    return [$selection['id'], $selection['options'], $diagnostic, $selection];
}

function getLastRequestMessageText($request_data, $fallback_messages) {
    $requestMessages = isset($request_data['messages']) && is_array($request_data['messages']) ? $request_data['messages'] : $fallback_messages;

    if (!is_array($requestMessages) || empty($requestMessages)) {
        return '';
    }

    $lastMessage = end($requestMessages);
    return extractMessageTextForClassification($lastMessage);
}

function extractMessageTextForClassification($message) {
    if (is_string($message)) {
        return $message;
    }

    if (is_scalar($message)) {
        return (string) $message;
    }

    if (is_array($message)) {
        if (isset($message['content'])) {
            return extractContentTextForClassification($message['content']);
        }

        return json_encode($message, JSON_UNESCAPED_SLASHES | JSON_UNESCAPED_UNICODE | JSON_INVALID_UTF8_SUBSTITUTE | JSON_PARTIAL_OUTPUT_ON_ERROR);
    }

    return '';
}

function extractContentTextForClassification($content) {
    if (is_string($content)) {
        return $content;
    }

    if (is_scalar($content)) {
        return (string) $content;
    }

    if (!is_array($content)) {
        return '';
    }

    $parts = [];
    foreach ($content as $block) {
        if (is_string($block)) {
            $parts[] = $block;
        } else if (is_scalar($block)) {
            $parts[] = (string) $block;
        } else if (is_array($block) && isset($block['text']) && is_scalar($block['text'])) {
            $parts[] = (string) $block['text'];
        } else if (is_array($block) && isset($block['type']) && is_scalar($block['type'])) {
            $parts[] = '[' . $block['type'] . ' content]';
        }
    }

    return implode("\n", $parts);
}

function classifyRequestForAutoModel($lastMessageText, $selection = null, $bedrockClient = null, $responsesTransport = null) {
    global $debug;
    // Configuration failures are not classifier failures and must reach the caller.
    $selection = $selection ?? (new BedrockModelConfig())->role('classifier');

    $prompt = buildAutoModelClassificationPrompt($lastMessageText);

    if ($debug) {
        echo json_encode(
            ['debug' => ['autoModelClassificationPrompt' => $prompt]],
            JSON_INVALID_UTF8_SUBSTITUTE | JSON_PARTIAL_OUTPUT_ON_ERROR
        );
        echo "\n";
    }

    try {
        $result = invokeBedrockText($selection, [
                [
                    'role' => 'user',
                    'content' => [['text' => $prompt]]
                ]
            ], null, 32, $bedrockClient, $responsesTransport, 0);

        if ($debug) {
            echo json_encode(
                ['debug' => ['autoModelRoutingResult' => $result]],
                JSON_INVALID_UTF8_SUBSTITUTE | JSON_PARTIAL_OUTPUT_ON_ERROR
            );
            echo "\n";
        }
    } catch (AwsException | BedrockResponsesException $e) {
        if ($debug) {
            echo json_encode(['debug' => ['autoModelRoutingError' => $e->getMessage()]]);
            echo "\n";
        }
        logForRequest('Auto model routing failed: ' . $e->getMessage());
        return 'information';
    }

    $normalized = strtolower(trim($result['text']));
    if ($normalized === 'deliverable') {
        return 'deliverable';
    }

    return 'information';
}

function buildAutoModelClassificationPrompt($lastMessageText) {
    return "Classify the user's latest message for model routing.\n\n" .
        "Return exactly one lowercase word: information or deliverable.\n\n" .
        "Use information when the user is asking for a direct factual answer, explanation, or retrieval of existing information, and the question is clear, specific and simple.\n" .
        "Use deliverable when the user is asking a complex question or for a work product such as a document, draft, memo, report, analysis, summary, synthesis, recommendation, opinion, plan, comparison, critique, or decision-support output.\n" .
        "When unsure, choose deliverable if the request requires judgment, synthesis, or a composed artifact; otherwise choose information.\n\n" .
        "Latest user message:\n<message>\n" . $lastMessageText . "\n</message>";
}

function structureMessagesForBedrock($messages, $attachments = [], $strictAttachments = false) {
    $messages_array = [];
    if ($messages[0]['role'] == 'assistant') $messages = array_slice($messages, 1);
    foreach ($messages as $message) {
        if (isset($message['role']) && isset($message['content'])) {
            $content = $strictAttachments && is_array($message['content']) ? $message['content'] : [['text' => $message['content']]];
            $messages_array[] = ['content' => $content, 'role' => $message['role']];
        }
    }

    // If there are attachments, fetch them from S3 and include as document content blocks in the last message
    if (!empty($attachments) && !empty($messages_array)) {
        logForRequest('Fetching attachments for Bedrock: ' . json_encode($attachments));
        try {
            global $settings;
            $bucket = $settings['files_bucket'] ?? null;
            if ($strictAttachments && !$bucket) {
                throw new InvalidArgumentException('Attachment storage is not configured');
            }
            if ($bucket) {
                // Use S3-only credentials when configured, otherwise the SDK's default chain.
                $s3client = createToolsS3Client($settings);

                $documents = [];
                foreach ($attachments as $att) {
                    logForRequest('Fetching attachment: ' . json_encode($att));
                    // Expect only 'remoteFileName' (full S3 object key) and optional 'name'. No 'key' fallback.
                    if (!isset($att['remoteFileName'])) {
                        if ($strictAttachments) throw new InvalidArgumentException('Attachment remoteFileName is required');
                        continue;
                    }

                    $key = ltrim($att['remoteFileName'], '/');
                    $displayName = isset($att['name']) ? $att['name'] : basename($key);
                    $format = strtolower(pathinfo($displayName, PATHINFO_EXTENSION));

                    try {
                        logForRequest('Fetching attachment from S3: ' . $bucket . '/' . $key);
                        $object = $s3client->getObject(['Bucket' => $bucket, 'Key' => $key]);
                        $documents[] = [
                            'document' => [
                                'name' => normalizeName( $displayName),
                                'format' => $strictAttachments ? $format : ($format ?: 'txt'),
                                'source' => [
                                    // AWS SDK returns a stream for Body; Bedrock accepts raw bytes
                                    'bytes' => $object['Body']
                                    //'s3Location' => ['uri' => 's3://'.$bucket.'/'.$key]
                                ]
                            ]
                        ];
                    } catch (\Exception $e) {
                        if ($strictAttachments) throw new InvalidArgumentException('Unable to fetch attachment');
                        // Skip failed attachment fetches silently to not break the whole request
                        logForRequest('Attachment fetch failed for key ' . $key . ': ' . $e->getMessage());
                        continue;
                    }
                }

                if (!empty($documents)) {
                    $lastIndex = count($messages_array) - 1;
                    $existingContent = $messages_array[$lastIndex]['content'];
                    // Merge documents with existing text content; documents first as per Bedrock examples
                    $messages_array[$lastIndex]['content'] = array_merge($documents, $existingContent);
                }
            }
        } catch (\Throwable $t) {
            // A partial S3 credential pair is a configuration error, not a
            // failed attachment to silently omit. The endpoint's outer catch
            // reports it through the existing streaming error envelope.
            if ($t instanceof S3CredentialsConfigurationException || $strictAttachments) {
                throw $t;
            }
            // If anything goes wrong, just return messages without documents
            logForRequest('Error preparing attachments for Bedrock: ' . $t->getMessage());
        }
    }

    return $messages_array;
}

/**
 * Process a conversation with Claude API via AWS Bedrock, handling tool calls and responses
 *
 * This function initiates the conversation with Claude and manages the overall flow.
 * It sets up the initial state and delegates to callClaudeAPIWithStreaming for the actual API call.
 *
 * @param array $messages The conversation messages to send to Claude
 * @param string|null $system_prompt The system prompt to use (if any)
 * @param array $tools The tool definitions to include in the request
 * @param string $model The Claude model to use
 * @param CMSLAClient $sla The SLA client for usage tracking
 * @param array $model_options Additional model-specific request options
 */
function processClaudeConversation($messages, $system_prompt, $tools, $model, $sla, $model_options = [], $responses_input = null, $selection = null) {
    $usage = 0;

    // Make the initial API call with streaming
    callClaudeAPIWithStreaming($messages, $system_prompt, $tools, $model, $usage, $sla, $model_options, null, null, $selection, $responses_input);
}

function getBedrockStreamErrorKeys() {
    return [
        'internalServerException',
        'modelStreamErrorException',
        'serviceUnavailableException',
        'throttlingException',
        'validationException'
    ];
}

function hasBedrockStreamError($event) {
    foreach (getBedrockStreamErrorKeys() as $key) {
        if (isset($event[$key])) {
            return true;
        }
    }
    return false;
}

function getBedrockStreamErrorMessage($event) {
    foreach (getBedrockStreamErrorKeys() as $key) {
        if (!isset($event[$key])) {
            continue;
        }

        $error = $event[$key];
        if (is_array($error)) {
            if (isset($error['message'])) {
                return $key . ': ' . $error['message'];
            }
            return $key . ': ' . json_encode($error);
        }

        if (is_string($error)) {
            return $key . ': ' . $error;
        }

        return $key . ': ' . print_r($error, true);
    }

    return isset($event['message']) ? $event['message'] : 'Unknown error';
}

/**
 * assistant-turn-trace: one correlation id per request. Prefixed onto every
 * error_log() line this request writes and emitted on debug streams, so a stored
 * harness transcript can be joined to the server log and two concurrent requests
 * can be told apart. $reset is for tests only — a request never resets it.
 */
function requestId($reset = false) {
    static $id = null;
    if ($reset || $id === null) {
        $id = bin2hex(random_bytes(6));
    }
    return $id;
}

/**
 * error_log() with the request correlation id prefixed. Every log write in the
 * request path goes through this, so `grep '<id>'` selects one whole request.
 */
function logForRequest($message) {
    error_log('[' . requestId() . '] ' . $message);
}

/**
 * assistant-turn-trace (D1): remember the conversation as it grows. Each frame of
 * the callClaudeAPIWithStreaming() recursion holds a PREFIX of the conversation
 * and the deepest frame holds all of it, so every frame overwrites this state and
 * the last writer wins. $finalText is the assistant text of the terminating turn,
 * which never enters $messages.
 */
function recordConversationState($messages, $finalText = null) {
    $GLOBALS['bm_conversation'] = $messages;
    if ($finalText !== null) {
        $GLOBALS['bm_conversation_text'] = $finalText;
    }
}

/**
 * assistant-turn-trace (D1): write the complete conversation ONCE per debug
 * request, at whichever terminal point the turn chain reaches first — final text,
 * an ask_user hand-off, a stream error, or a fatal. Writing per recursion step
 * would repeat the growing conversation on every step.
 *
 * Tool results are recorded in full; source files and encrypted state are elided.
 */
function logDebugConversation($reason) {
    global $debug;
    if (!$debug) {
        return;
    }
    if (!empty($GLOBALS['bm_conversation_logged'])) {
        return;
    }
    $GLOBALS['bm_conversation_logged'] = true;

    // No JSON_UNESCAPED_UNICODE here, deliberately: this record travels through
    // Apache's error-log escaping (ap_escape_errorlog_item) before it reaches
    // CloudWatch, which rewrites every non-ASCII byte as a literal \xNN sequence
    // that is not valid JSON. Without the flag, PHP already emits \uXXXX escapes
    // for all non-ASCII characters, so the encoded record is pure ASCII and that
    // mangling can never trigger. Re-enabling the flag reintroduces unparseable
    // records — do not "tidy" it back in.
    $record = json_encode(
        [
            'requestId' => requestId(),
            'reason' => $reason,
            'messages' => elideDocumentBytes(isset($GLOBALS['bm_conversation']) ? $GLOBALS['bm_conversation'] : []),
            'finalText' => isset($GLOBALS['bm_conversation_text']) ? $GLOBALS['bm_conversation_text'] : null,
        ],
        JSON_UNESCAPED_SLASHES | JSON_INVALID_UTF8_SUBSTITUTE | JSON_PARTIAL_OUTPUT_ON_ERROR
    );

    logConversationChunks($record === false ? '{"error":"conversation not encodable"}' : $record);
}

/**
 * Write one conversation record as numbered parts, so a destination that
 * truncates a single message loses a part visibly rather than silently.
 */
function logConversationChunks($record) {
    $limit = BM_LOG_CHUNK_BYTES;
    $parts = ($limit > 0 && strlen($record) > $limit) ? str_split($record, $limit) : [$record];
    $total = count($parts);
    foreach ($parts as $i => $part) {
        error_log('[' . requestId() . ' conversation ' . ($i + 1) . '/' . $total . '] ' . $part);
    }
}

/**
 * Emit a single typed error line: {"error": "<message>"}. This is the only way an
 * error message reaches the client, so the response body stays valid
 * newline-delimited JSON on every path (see the llm-chat-streaming-protocol.md
 * contract in the bm-docs repo).
 */
function emitStreamError($message) {
    echo json_encode(
        ['error' => (string) $message],
        JSON_UNESCAPED_SLASHES | JSON_UNESCAPED_UNICODE | JSON_INVALID_UTF8_SUBSTITUTE | JSON_PARTIAL_OUTPUT_ON_ERROR
    );
    echo "\n";
    flush();
}

/**
 * Shutdown handler: turn an otherwise-uncatchable fatal (which would leave a
 * truncated stream or an HTML error page) into a final {"error": …} line.
 * Non-fatal warnings/notices are ignored here — they are logged, never streamed.
 */
function emitFatalStreamError() {
    $error = error_get_last();
    if ($error === null) {
        return;
    }

    $fatalTypes = E_ERROR | E_PARSE | E_CORE_ERROR | E_COMPILE_ERROR | E_USER_ERROR | E_RECOVERABLE_ERROR;
    if (($error['type'] & $fatalTypes) === 0) {
        return;
    }

    logForRequest('Aws Claude fatal error: ' . $error['message'] . ' in ' . $error['file'] . ':' . $error['line']);
    logDebugConversation('fatal');
    if (!headers_sent()) {
        http_response_code(500);
    }
    emitStreamError('Fatal error: ' . $error['message']);
}

/**
 * Report a Bedrock/AWS failure: log the message and the sanitized request payload
 * (kept out of the client response so it is never leaked to the caller), set a
 * 500 while the headers are still mutable, and stream a typed {"error": …} line.
 */
function reportStreamError($message, $params) {
    logForRequest('Aws Claude Error: ' . $message);
    logForRequest('Aws Claude Error request payload: ' . print_r(elideDocumentBytes($params), true));
    logDebugConversation('stream-error');
    if (!headers_sent()) {
        http_response_code(500);
    }
    emitStreamError($message);
}

function buildAssistantToolUseContent($reasoning_blocks, $toolUseId, $toolName, $toolInput) {
    $content = [];

    foreach ($reasoning_blocks as $reasoning) {
        if (!empty($reasoning['redactedContent'])) {
            $content[] = [
                'reasoningContent' => [
                    'redactedContent' => $reasoning['redactedContent']
                ]
            ];
            continue;
        }

        if (isset($reasoning['text']) && $reasoning['text'] !== '') {
            $reasoningText = [
                'text' => $reasoning['text']
            ];

            if (!empty($reasoning['signature'])) {
                $reasoningText['signature'] = $reasoning['signature'];
            }

            $content[] = [
                'reasoningContent' => [
                    'reasoningText' => $reasoningText
                ]
            ];
        }
    }

    $content[] = [
        'toolUse' => [
            'toolUseId' => $toolUseId,
            'name' => $toolName,
            'input' => ($toolInput ? $toolInput : ['info' => 'no input'])
        ]
    ];

    return $content;
}

/**
 * Call Claude API via AWS Bedrock with streaming and handle tool calls
 *
 * This function makes the actual API call to Claude with streaming enabled.
 * It processes the streaming response, detects tool calls, executes them,
 * and continues the conversation by making recursive API calls when needed.
 *
 * The function handles:
 * - Streaming text responses directly to the client
 * - Detecting tool calls in the response
 * - Executing tool calls and sending results back to Claude
 * - Tracking usage for SLA purposes
 *
 * @param array $messages The conversation messages to send to Claude
 * @param string|null $system_prompt The system prompt to use (if any)
 * @param array $tools The tool definitions to include in the request
 * @param string $model The Claude model to use
 * @param int &$usage Reference to the usage counter for tracking token usage
 * @param CMSLAClient $sla The SLA client for usage tracking
 * @param array $model_options Additional model-specific request options
 */
function callClaudeAPIWithStreaming($messages, $system_prompt, $tools, $model, &$usage, $sla, $model_options = [], $bedrock_client = null, $responses_transport = null, $selection = null, $responses_input = null) {

    // error_log('Calling Claude API with streaming: ' . json_encode($messages));
    // Initialize AWS Bedrock client
    global $debug, $request_data, $settings, $customization;
    $selection = $selection ?? resolveBedrockInvocation($model, $model_options);
    if ($selection['adapter'] === 'responses') {
        $conversation = new BedrockResponsesConversation($responses_transport ?? createResponsesTransport($selection), $responses_input);
        $outcome = $conversation->run($messages, $system_prompt, $tools, $selection, [
            'sla' => $sla, 'workspace' => $request_data['workspace'] ?? null,
            'settings' => $settings, 'customization' => $customization,
        ], static function ($envelope) {
            if (isset($envelope['error'])) {
                if (!headers_sent()) http_response_code(500);
                emitStreamError($envelope['error']);
                return;
            }
            echo json_encode($envelope, JSON_UNESCAPED_UNICODE | JSON_INVALID_UTF8_SUBSTITUTE | JSON_PARTIAL_OUTPUT_ON_ERROR) . "\n";
            if (($envelope['toolData']['phase'] ?? null) === 'executing') echo "\n";
            flush();
        }, (bool) $debug, null, static function ($history, $finalText) {
            recordConversationState($history, $finalText);
        });
        $usage = $outcome['usage'];
        if ($outcome['reason'] === 'stream-error') logForRequest($selection['family'] . ' Responses stream failed');
        logDebugConversation($outcome['reason']);
        return;
    }

    // assistant-turn-trace (D1): this frame's $messages is the conversation so
    // far; the deepest frame's is the whole of it. Debug-gated: recording
    // unconditionally would force PHP to copy-on-write the whole (possibly
    // tool-result-laden) $messages array on every later append, on every
    // production request.
    if ($debug) {
        recordConversationState($messages);
    }

    // Initial calls may inject a test client. Recursive calls retain this client
    // and the resolved selection, including the original region/options.
    $client = $bedrock_client !== null ? $bedrock_client : createBedrockClient($selection['region']);

    // Prepare the request parameters
//     Temperature disabled, it's prohibited with thinking in bedrock so it would only cause problems
    $inferenceConfig = ['maxTokens' => 64000];
//     if (empty($model_options['omitTemperature'])) {
//         $inferenceConfig['temperature'] = 0.5;
//     }

    $params = [
        'modelId' => $model,
        'messages' => $messages,
        'inferenceConfig' => $inferenceConfig,
        '@http' => [
            'stream' => true
        ]
    ];

    if (!empty($model_options['additionalModelRequestFields'])) {
        $params['additionalModelRequestFields'] = $model_options['additionalModelRequestFields'];
    }

    // Add system prompt if provided
    if ($system_prompt) {
        $params['system'] = [['text' => $system_prompt]];
    }

    if ($debug) {
        // Debug diagnostics ride the NDJSON envelope as {"debug": …} lines so a
        // debug-enabled stream stays valid newline-delimited JSON (consumers ignore
        // unknown envelope keys). The substitution flags guarantee a string even if
        // params carry binary attachment bytes.
        echo json_encode(
            ['debug' => ['claudeApiParams' => elideDocumentBytes($params)]],
            JSON_INVALID_UTF8_SUBSTITUTE | JSON_PARTIAL_OUTPUT_ON_ERROR
        );
        echo "\n";
        flush();
    }

    // Add tools if provided
    if (!empty($tools)) {
        // Convert tools to the format expected by Bedrock
        $bedrock_tools = [];
        foreach ($tools as $tool) {
            $bedrock_tools[] = [
                'toolSpec' => [
                    'name' => $tool['name'],
                    'description' => $tool['description'],
                    'inputSchema' => [
                        'json' => $tool['input_schema']
                    ]
                ]
            ];
        }
        $params['toolConfig'] = [
            'tools' => $bedrock_tools
        ];
    }

    // Name the model serving this turn. Diagnostics for a human reading the raw
    // stream (browser network tab / console) — no client renders it. Emitted
    // before the call so a failing turn still reports which model it used, and
    // re-emitted by each turn of the tool-use recursion.
    echo json_encode(['model' => buildModelEvent($model)]);
    echo "\n";
    flush();

    // Variables for tracking the streaming state
    $current_tool_call = null;
    $tool_input_buffer = '';
    $reasoning_blocks = [];
    $thinking_announced = false;   // emit status:thinking once per turn
    $responding_announced = false; // emit status:responding once per turn

    // assistant-turn-trace (D1): this frame's own copy of the assistant text as
    // it streams out, for the debug conversation record. Only the frame that
    // reaches the final-text terminal point uses this value; kept local (not a
    // $GLOBALS accumulator) since each recursion frame's answer text is its own.
    $debug_response_text = '';

    try {
        // Make the API call with streaming
        $result = $client->converseStream($params);

        // Process the streaming response
        foreach ($result["stream"] as $event) {
            // Handle content block delta (text output or tool input)
            if (isset($event['contentBlockDelta'])) {
                $delta = $event['contentBlockDelta']['delta'];

                // Check if this is a tool input delta
                if (isset($delta['toolUse'])) {
                    // Accumulate tool input
                    // error_log('Claude tool input detected: ' . json_encode($delta['toolUse']['input']));
                    $tool_input_buffer .= $delta['toolUse']['input'];
                }
                // Otherwise, it's a text delta
                else if (isset($delta['text'])) {
                    if (!$responding_announced) {
                        echo json_encode(['status' => buildStatusEvent('responding')]);
                        echo "\n";
                        $responding_announced = true;
                    }
                    echo json_encode(['data' => $delta['text']]);
                    echo "\n";
                    flush();

                    // assistant-turn-trace (D1): mirror the emitted text into the
                    // debug record's accumulator. Debug-gated so a production
                    // request does no extra work; the client-visible echo above is
                    // untouched.
                    if ($debug) {
                        $debug_response_text .= $delta['text'];
                    }
                } else if (isset($delta['reasoningContent'])) {
                    if (!$thinking_announced) {
                        echo json_encode(['status' => buildStatusEvent('thinking')]);
                        echo "\n";
                        flush();
                        $thinking_announced = true;
                    }

                    $blockIndex = $event['contentBlockDelta']['contentBlockIndex'] ?? count($reasoning_blocks);
                    if (!isset($reasoning_blocks[$blockIndex])) {
                        $reasoning_blocks[$blockIndex] = [
                            'text' => '',
                            'signature' => null,
                            'redactedContent' => null
                        ];
                    }

                    $reasoning = $delta['reasoningContent'];
                    if (isset($reasoning['text']) && is_scalar($reasoning['text'])) {
                        $reasoning_blocks[$blockIndex]['text'] .= $reasoning['text'];
                        if ($reasoning['text'] !== '') {
                            echo json_encode(['reasoning' => ['text' => (string) $reasoning['text']]]);
                            echo "\n";
                            flush();
                        }
                    }
                    if (isset($reasoning['signature']) && is_scalar($reasoning['signature'])) {
                        $reasoning_blocks[$blockIndex]['signature'] = $reasoning['signature'];
                    }
                    if (isset($reasoning['redactedContent'])) {
                        $reasoning_blocks[$blockIndex]['redactedContent'] = $reasoning['redactedContent'];
                    }
                }
            }
            // Handle content block start (including tool calls)
            else if (isset($event['contentBlockStart'])) {
                // Check if this is a tool use block
                if (isset($event['contentBlockStart']['start']['toolUse'])) {
                    $tool = $event['contentBlockStart']['start']['toolUse'];

                    // Capture tool call information
                    $current_tool_call = [
                        'id' => $tool['toolUseId'],
                        'name' => $tool['name'],
                        'input' => null // Will be populated from contentBlockDelta events
                    ];

                    // Earliest possible signal: a tool call is starting (name known,
                    // input still streaming). status:tool is the coarse indicator;
                    // toolData:started is the correlated per-tool lifecycle event.
                    // ask_user is a client-side interaction tool — it ends the turn with a
                    // single `interaction` line and has no tool-activity lifecycle, so
                    // emitting a `started` (that never gets `executing`/`completed`) would
                    // leave a dangling tool indicator.
                    if ($tool['name'] !== 'ask_user') {
                        echo json_encode(['status' => buildStatusEvent('tool')]);
                        echo "\n";
                        echo json_encode(['toolData' => buildToolDataEvent($tool['toolUseId'], $tool['name'], 'started')]);
                        echo "\n";
                        flush();
                    }
                }
            }
            // Handle content block stop (end of a content block)
            else if (isset($event['contentBlockStop'])) {
                // If we have accumulated tool input, process it
                if ($tool_input_buffer !== '' && $current_tool_call !== null) {
                    // Parse the accumulated input as JSON
                    $current_tool_call['input'] = json_decode($tool_input_buffer, true);

                    // Reset the input buffer
                    $tool_input_buffer = '';
                }
            }
            // Handle message stop (end of response)
            else if (isset($event['messageStop'])) {
//                echo json_encode(['data' => "\n"]);
//                echo "\n";
//                flush();

                // If we have a pending tool call with input, execute it
                if ($current_tool_call !== null && $current_tool_call['name'] !== null) {
                    // Client-side interaction tool: emit a structured choice request and
                    // end the turn. The dangling toolUse is intentionally discarded (never
                    // appended to $messages or sent back to Bedrock); the user's button
                    // click returns as a plain-text message on the next request.
                    if ($current_tool_call['name'] === 'ask_user') {
                        $interaction = buildInteractionEvent($current_tool_call['id'], $current_tool_call['input']);
                        if ($interaction !== null) {
                            echo json_encode(['interaction' => $interaction]);
                            echo "\n";
                            flush();
                        }
                        logDebugConversation('ask-user');
                        return; // end the stream cleanly (mirrors the recursion's return)
                    }

                    // Execute the tool call

                    // assistant-turn-trace: on debug-enabled turns the executing line
                    // carries the tool input. This is the earliest lifecycle line at
                    // which the input exists — at `started` the arguments are still
                    // streaming (contentBlockDelta) and have not been parsed yet.
                    $executing_debug_fields = $debug
                        ? ['input' => $current_tool_call['input']]
                        : null;
                    echo json_encode(['toolData' => buildToolDataEvent($current_tool_call['id'], $current_tool_call['name'], 'executing', null, $executing_debug_fields)]);
                    echo "\n";
                    echo "\n";
                    flush();

                    $tool_result = executeToolCall(
                        $current_tool_call['id'],
                        $current_tool_call['name'],
                        $current_tool_call['input'],
                        [
                            'sla' => $sla,
                            'workspace' => $request_data['workspace'] ?? null,
                            'settings' => $settings,
                            'customization' => $customization
                        ]
                    );

//                     Add the assistant's message to the conversation
                    $assistant_content = buildAssistantToolUseContent(
                        $reasoning_blocks,
                        $current_tool_call['id'],
                        $current_tool_call['name'],
                        $current_tool_call['input']
                    );
                    $messages[] = [
                        'role' => 'assistant',
                        'content' => $assistant_content
                    ];

                    // Add the tool result to the conversation
                    $messages[] = [
                        'role' => 'user',
                        'content' => [[
                            'toolResult' => [
                                'toolUseId' => $current_tool_call['id'],
                                'content' => buildToolResultContent($tool_result)
                            ]
                        ]]
                    ];

                    // Stream the tool call and result to the client
//                    if (isset($tool_result['context'])) {
//                        echo json_encode(['toolData' => ['name' => $current_tool_call['name'], 'context' => $tool_result['context']]]);
//                        echo "\n";
//                        flush();
//                    }

                    // assistant-turn-trace: on debug-enabled turns the completed line
                    // carries the KB item URIs found in the tool result, so a consumer
                    // can tell which items the call actually returned, plus — for
                    // activate_skill — the opening of the skill body that reframed the
                    // turn (D4). Absent on every other tool, so the field's presence is
                    // itself the signal that a skill was activated.
                    $completed_debug_fields = null;
                    if ($debug) {
                        $completed_debug_fields = [
                            'resultItemUris' => collectResultItemUris($tool_result['result'] ?? null),
                        ];
                        $skillPreview = buildSkillPreview($current_tool_call['name'], $tool_result);
                        if ($skillPreview !== null) {
                            $completed_debug_fields['skillPreview'] = $skillPreview;
                        }
                    }
                    echo json_encode(['toolData' => buildToolDataEvent($current_tool_call['id'], $current_tool_call['name'], 'completed', $tool_result['context'], $completed_debug_fields)]);
                    echo "\n";
                    echo json_encode(["data" => " \n\n "]);
                    echo "\n";
                    flush();

                    // Reset tool call tracking
                    $current_tool_call = null;
                    $tool_input_buffer = '';
                    $reasoning_blocks = [];

                    // Make a new API call with the updated conversation
//                    echo 'calling with updated conversation:\n';
//                    var_dump($messages);
                    // error_log('Calling Claude API with updated conversation: ' . json_encode($messages));
                    if ($debug) {
                        recordConversationState($messages);
                    }
                    callClaudeAPIWithStreaming($messages, $system_prompt, $tools, $model, $usage, $sla, $model_options, $client, $responses_transport, $selection, $responses_input);
                    return; // Stop processing this response
                }

                // disabled SLA because not working
                // Update SLA usage if needed
//                if ($usage) {
//                    $sla->validateSlaAndIncrement(ceil($usage / 100));
//                }
            }
            // Handle metadata (usage information)
            else if (isset($event['metadata'])) {
                $tokens = $event['metadata']['usage']['totalTokens'] ?? 0;
                if ($tokens) {
                    $usage = $tokens;
                }
            }
            // Handle various error conditions
            else if (hasBedrockStreamError($event)) {
                reportStreamError(getBedrockStreamErrorMessage($event), $params);
                return;
            }
        }

        // Terminal point 1: the stream ended with final text and no pending tool
        // call — the recursion and the ask_user branch both `return` before here.
        // The answer text never enters $messages, so it is carried separately
        // via the accumulator built up in the text-delta branch above.
        if ($debug) {
            recordConversationState($messages, $debug_response_text);
        }
        logDebugConversation('final-text');
    } catch (AwsException $e) {
        reportStreamError($e->getMessage(), $params);
    }
}

?>
