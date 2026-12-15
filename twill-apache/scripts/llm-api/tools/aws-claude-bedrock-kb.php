<?php
/**
 * Classic-RAG baseline: answers from passages retrieved out of a Bedrock
 * Knowledge Base, with no tool channel at all (capability
 * baseline-retrieval-endpoint; the `bedrock-kb` subject of the
 * answer-quality evaluation).
 *
 * Envelope, auth, model selection and diagnostics are deliberately the chat
 * route's -- reused, not reimplemented -- so the two systems this endpoint
 * exists to compare differ in how they reach material and in nothing else a
 * measurement can see. The additions are the `retrieval` envelope and, on a
 * generating turn, the baseline's own system prompt (design D8) with the
 * retrieved passages grounding the last user message, never the system
 * block (design D9).
 *
 * A `generate: false` request stops after the retrieval envelope.
 *
 * Deliberately does NOT honour `LLM_MOCK`/`llmMockEnabled()`: the chat
 * route's mock exists so frontend development can proceed without live
 * model calls, but grounding a mocked completion in a real Bedrock
 * retrieval (or skipping retrieval too) would produce output that is not
 * actually comparable to anything the evaluation scores -- there is no
 * "mock retrieval" for it to be paired with. This route always makes a
 * real generation call when `generate` is true, mock instance or not.
 */

header("Access-Control-Allow-Origin: *");
header("Access-Control-Allow-Headers: Authorization");
header("Content-Type: text/plain; charset=UTF-8");
header("Cache-Control: no-cache");

ini_set('display_errors', '0');
ini_set('html_errors', '0');
// A closure, not the function name: emitFatalStreamError() is defined by the
// include below, and register_shutdown_function() validates a string callback
// at registration time. Registering first is what keeps a fatal DURING the
// bootstrap from escaping as HTML.
register_shutdown_function(function () {
    if (function_exists('emitFatalStreamError')) {
        emitFatalStreamError();
    }
});

if ($_SERVER['REQUEST_METHOD'] === 'OPTIONS') {
    http_response_code(200);
    exit;
}

if (!defined('AWS_CLAUDE_TOOLS_INCLUDE_ONLY')) {
    define('AWS_CLAUDE_TOOLS_INCLUDE_ONLY', true);
}
// aws-claude-tools.php requires its dependencies with bare relative paths
// (`../../settings.php`). A path starting with `..` makes PHP ignore
// include_path AND the includer's directory, resolving against the CURRENT
// WORKING DIRECTORY instead -- which a `php -S` router does not set for us.
// Same dance as scripts/docmap-api/infer_doc_date.php.
$bedrockKbCwd = getcwd();
chdir(__DIR__);
require_once(__DIR__ . '/aws-claude-tools.php');
require_once(__DIR__ . '/bedrock-kb-service.php');
if ($bedrockKbCwd !== false) {
    chdir($bedrockKbCwd);
}

use Aws\Exception\AwsException;

// Everything below runs at GLOBAL scope on purpose: callClaudeAPIWithStreaming
// declares `global $debug, $request_data, $settings, $customization`, and a
// local would leave $debug null -- costing the turn its claudeApiParams and
// modelSelection diagnostics while still returning a plausible answer.
try {
    $request_body = file_get_contents('php://input');
    $request_data = json_decode($request_body, true);
    if (!is_array($request_data)) {
        http_response_code(400);
        emitStreamError('missing param messages');
        exit;
    }

    // Fail at the door rather than accepting a field this route cannot
    // honour. The chat route's silently-ignored `toolsToUse` is documented in
    // the contract as a trap consumers must defend against; a caller sending
    // it here has confused two subjects, which is worth a refusal.
    foreach (['tools', 'toolsToUse', 'attachments'] as $unsupported) {
        if (array_key_exists($unsupported, $request_data)) {
            http_response_code(400);
            emitStreamError('field ' . $unsupported . ' is not supported by the baseline retrieval route');
            exit;
        }
    }

    $messages = isset($request_data['messages']) ? $request_data['messages'] : null;
    if (is_array($messages) && count($messages) > 0
            && isset($messages[0]['role']) && $messages[0]['role'] === 'system') {
        $messages = array_slice($messages, 1);
    }
    if (empty($messages)) {
        http_response_code(400);
        emitStreamError('missing param messages');
        exit;
    }

    $debug = (isset($request_data['debug']) && $request_data['debug'])
        || (isset($settings['debug']) && filter_var($settings['debug'], FILTER_VALIDATE_BOOLEAN));

    // FILTER_NULL_ON_FAILURE (not a bare FILTER_VALIDATE_BOOLEAN === false
    // check) so an unparseable value -- 'generate' => 'maybe' -- is refused
    // like the other door guards, rather than silently taken as false. This
    // route feeds an evaluation harness: a client typo that quietly changes
    // a generating turn into a retrieval-only one is scored as a real
    // result, not a client error.
    $generate = true;
    if (array_key_exists('generate', $request_data)) {
        $generateValue = filter_var($request_data['generate'], FILTER_VALIDATE_BOOLEAN, FILTER_NULL_ON_FAILURE);
        if ($generateValue === null) {
            http_response_code(400);
            emitStreamError('generate must be a boolean');
            exit;
        }
        $generate = $generateValue;
    }

    // Bedrock's own bound for numberOfResults is 1..100. Refused at the door
    // rather than clamped (which would answer a different question than the
    // one asked) or passed through (a generic ValidationException mid-stream).
    // `is_int` strictly, not `is_numeric` + cast: a fractional value
    // (10.9) or a numeric string ("7") is the same silent coercion the
    // "refused, not clamped" rule exists to prevent, just at a different
    // boundary -- the caller asked one question and would get the answer to
    // another.
    $topK = 10;
    if (array_key_exists('topK', $request_data)) {
        $topKValue = $request_data['topK'];
        if (!is_int($topKValue) || $topKValue < 1 || $topKValue > 100) {
            http_response_code(400);
            emitStreamError('topK must be an integer between 1 and 100');
            exit;
        }
        $topK = $topKValue;
    }

    $sla = new CMSLAClient('gpt3');
    if (!$sla->getUserId()) {
        http_response_code(400);
        emitStreamError('Only signed in users can use this service; provide a valid token.');
        exit;
    }

    $kbConfig = bedrockKbConfig($settings);
    if (!bedrockKbIsConfigured($kbConfig)) {
        http_response_code(500);
        emitStreamError('No Bedrock knowledge base is configured for this instance.');
        exit;
    }
    // Before the first byte, like every other misconfiguration: Retrieve would
    // otherwise be sent a search shape it rejects, and the failure would only
    // surface mid-stream behind a committed 200.
    if (!bedrockKbTypeIsSupported($kbConfig)) {
        http_response_code(500);
        emitStreamError('Unsupported bedrock_kb_type ' . json_encode($kbConfig['type']) . '; expected VECTOR or MANAGED.');
        exit;
    }
    // Authorization, which the signed-in check above is not. One index serves
    // the whole instance and this route streams document text, so without
    // these two any signed-in user of any workspace could read the corpus.
    // The refusal deliberately names nothing about what the index holds.
    if (!bedrockKbIsEnabled($kbConfig)) {
        http_response_code(403);
        emitStreamError('The baseline retrieval route is not enabled on this instance.');
        exit;
    }
    if (!bedrockKbWorkspaceAllowed($kbConfig, $request_data['workspace'] ?? null)) {
        http_response_code(403);
        emitStreamError('The baseline retrieval route is not enabled for this workspace.');
        exit;
    }

    // Same guard, same reason, same place as the chat route (finding I1):
    // every pre-stream refusal must land before the first byte is written,
    // because the first byte commits the 200.
    $mParam = isset($_REQUEST['m']) ? $_REQUEST['m'] : null;
    if ($mParam !== null && $mParam !== '' && !isSyntacticallyValidModelId($mParam)) {
        logForRequest('modelSelection: refused malformed m parameter: ' . json_encode($mParam));
        http_response_code(400);
        emitStreamError('Invalid model parameter');
        exit;
    }

    // Same door-guard family as tools/topK/generate/messages above, and same
    // reason: the SDK does NOT reject this client-side (KnowledgeBaseQueryTextString
    // is modeled `min: 0` and `text` is not a required member of
    // KnowledgeBaseQuery), so an empty/blank last user message would
    // otherwise reach Bedrock as a real Retrieve call, emit a `completed`
    // line -- the turn's armed proof -- and hand the evaluation harness a
    // fully scorable turn whose reported query was never a question. Must
    // land before the `started` line below, which is what commits the turn.
    $lastUserIndex = bedrockKbLastUserMessageIndex($messages);
    if ($lastUserIndex === null || trim((string) $messages[$lastUserIndex]['content']) === '') {
        http_response_code(400);
        emitStreamError('The last user message must be a non-empty question.');
        exit;
    }

    if ($debug) {
        echo json_encode(['debug' => ['requestId' => requestId()]]);
        echo "\n";
        flush();
    }

    $query = bedrockKbLastUserText($messages);
    $retrievalId = 'ret_' . bin2hex(random_bytes(6));

    echo json_encode(['status' => buildStatusEvent('retrieving')]) . "\n";
    // `started` is written BEFORE the call on purpose: it is what makes a
    // retrieval that never returned distinguishable from one that returned
    // nothing. It also commits the 200, so a retrieval failure from here on
    // is a mid-stream failure reported in the body -- as on the chat route.
    echo json_encode(['retrieval' => ['id' => $retrievalId, 'phase' => 'started']]) . "\n";
    flush();

    $retrievalConfiguration = bedrockKbRetrievalConfiguration($kbConfig, $topK);
    try {
        $response = bedrockKbRuntimeClient($kbConfig)->retrieve([
            'knowledgeBaseId' => $kbConfig['knowledgeBaseId'],
            'retrievalQuery' => ['text' => $query],
            'retrievalConfiguration' => $retrievalConfiguration,
        ]);
        $results = $response['retrievalResults'] ?? [];
        $results = is_array($results) ? array_values($results) : [];
    } catch (AwsException $e) {
        logForRequest('Bedrock KB retrieve failed: ' . $e->getMessage());
        emitStreamError(($e->getAwsErrorCode() ?: 'RetrieveException') . ': ' . ($e->getAwsErrorMessage() ?: $e->getMessage()));
        exit;
    }

    $completed = [
        'id' => $retrievalId,
        'phase' => 'completed',
        'context' => count($results) . ' passage' . (count($results) === 1 ? '' : 's') . ' retrieved.',
        'passageCount' => count($results),
    ];
    if ($debug) {
        $completed['query'] = $query;
        $completed['knowledgeBaseId'] = $kbConfig['knowledgeBaseId'];
        $completed['topK'] = $topK;
        // How the ranking was produced, read back from the request actually
        // sent: a managed KB's hybrid search and reranker order passages
        // differently from a plain vector query, and a consumer comparing runs
        // must be able to see which one it is reading.
        $completed['knowledgeBaseType'] = $kbConfig['type'];
        $completed['rerankingModelType'] = $retrievalConfiguration['managedSearchConfiguration']['rerankingModelType'] ?? 'NONE';
        $completed['passages'] = [];
        foreach ($results as $i => $result) {
            $completed['passages'][] = bedrockKbNormalizePassage($result, $i);
        }
    }
    echo json_encode(['retrieval' => $completed]) . "\n";
    flush();

    if (!$generate) {
        exit;
    }

    $customization = WorkspaceCustomization::forWorkspace(
        $sla->getBackendClient(), $request_data['workspace'] ?? null);
    $system_prompt = bedrockKbSystemPrompt($request_data, $customization);
    if ($system_prompt === null) {
        // A baseline that was never given its baseline framing would still
        // return a plausible-looking answer -- exactly the silent-failure
        // class this design refuses everywhere else. The retrieval envelope
        // already committed the response, so this is the "failure after
        // streaming has begun" case: keep the committed status, append one
        // typed error line.
        logForRequest('Bedrock KB baseline: system prompt unavailable, refusing the turn');
        if (!headers_sent()) {
            http_response_code(500);
        }
        emitStreamError('Unable to load the system prompt for this turn.');
        exit;
    }

    // The grounding rides the last user message, not the system block, so the
    // prompt identity an evaluation records stays the prompt and not the
    // prompt plus this turn's corpus (design D9). Same "last user message"
    // predicate bedrockKbLastUserText() used for $query above -- a shared
    // helper so the query and the grounding insertion point can never
    // disagree on which message that is.
    $grounded = $messages;
    $lastUser = bedrockKbLastUserMessageIndex($grounded);
    if ($lastUser !== null) {
        $grounded[$lastUser]['content'] = $grounded[$lastUser]['content']
            . "\n\n" . bedrockKbGroundingBlock($results);
    }

    // Resolved from the UNGROUNDED request and the UNGROUNDED messages. `m=auto`
    // classifies the last user message, so a classifier shown the grounding
    // would see N passages of corpus text and plausibly route the baseline to
    // the deliverable model where Twill routed to the information one --
    // breaking the same-model parity the whole comparison rests on.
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

    $usage = 0;
    // Tools are [] and stay []: callClaudeAPIWithStreaming's `!empty($tools)`
    // gate then omits Bedrock's toolConfig entirely, so the turn is genuinely
    // tools-free and emits no toolData line for anything to misread as a tool
    // call this route never made.
    // Include-time injection lets the HTTP contract tests use a fake transport.
    $invokeAnswer = $bedrockKbInvokeAnswer ?? 'callClaudeAPIWithStreaming';
    $invokeAnswer(
        structureMessagesForBedrock($grounded),
        $system_prompt,
        [],
        $model,
        $usage,
        $sla,
        $model_options,
        null,
        null,
        $selection
    );
} catch (\Throwable $t) {
    logForRequest('Bedrock KB baseline unhandled error: ' . $t->getMessage());
    if (!headers_sent()) {
        http_response_code(500);
    }
    emitStreamError('Internal error: ' . $t->getMessage());
}
