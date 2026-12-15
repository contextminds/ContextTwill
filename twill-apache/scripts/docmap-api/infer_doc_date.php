<?php
/**
 * infer_doc_date.php
 *
 * Best-effort pre-upload inference of the date a document states about itself.
 * Multipart file in, `{"date": "YYYY-MM-DD"|null, "confidence": "high"|"low"}` out.
 *
 * The frontend calls this for the `llm` tier of its upload date prefill; the
 * value the user confirms is what later reaches ingest_doc.php as
 * `docCreatedDate`. Inference is never a prerequisite for ingestion — see
 * ../../../bm-docs/contracts/entity-dates.md §6 and php-endpoints.yaml.
 *
 * Two rules shape the flow:
 *  - the Bearer token is resolved to a user id BEFORE the Bedrock SDK is even
 *    loaded, because this endpoint spends model tokens (ingest's
 *    Bearer-prefix-only check is not enough here);
 *  - guarded cases (oversized file, unsupported format, model produced nothing
 *    usable) answer `{"date": null}` with HTTP 200, not an error, so the client
 *    silently keeps its heuristic prefill.
 */

header('Access-Control-Allow-Origin: *');
header('Access-Control-Allow-Headers: Authorization, Content-Type');
header('Cache-Control: no-cache');
header('Content-Type: application/json; charset=utf-8');

// The response body must always be parseable JSON. The AWS SDK emits PHP
// notices while probing credential providers, and on a host with
// display_errors=On those would be printed into the body ahead of the JSON.
// Keep them in the error log only — the same guard aws-claude-tools.php applies
// to its stream (it does not run in the include-only mode used below).
ini_set('display_errors', '0');
ini_set('html_errors', '0');

if ($_SERVER['REQUEST_METHOD'] === 'OPTIONS') {
    http_response_code(200);
    exit;
}

require_once __DIR__ . '/../settings.php';
require_once __DIR__ . '/../cm_sla_and_caching.php';
require_once __DIR__ . '/../llm-api/tools/llm-mock.php';

/**
 * Bedrock caps a document content block at ~4.5 MB. Anything larger is skipped
 * rather than sent and rejected.
 */
const INFER_DOC_DATE_MAX_BYTES = 4500000;

/** Document formats Bedrock's converse() accepts as a document block. */
const INFER_DOC_DATE_FORMATS = ['pdf', 'csv', 'doc', 'docx', 'xls', 'xlsx', 'html', 'txt', 'md'];

/** Model output budget: the answer is one date or one word. */
const INFER_DOC_DATE_MAX_TOKENS = 64;

/** `{"date": …, "confidence": …}` and stop. Never throws, never partial. */
function inferDocDateRespond($date, $confidence = 'low')
{
    http_response_code(200);
    echo json_encode(['date' => $date, 'confidence' => $date === null ? 'low' : $confidence]);
    exit;
}

function inferDocDateFail($status, $message)
{
    http_response_code($status);
    echo json_encode(['error' => $message]);
    exit;
}

// The OPTIONS preflight already returned 200 above; anything else that is not a
// POST is a method error, answered before the token lookup and long before any
// model call.
if ($_SERVER['REQUEST_METHOD'] !== 'POST') {
    inferDocDateFail(405, 'Method not allowed. Use POST with a multipart file.');
}

// --- 1) Authenticate before anything costly ------------------------------
// CMSLAClient sets 401 and die()s with a plain-text body when a token is
// present but cannot be resolved; a missing header instead leaves the user id
// null and is rejected below. Buffer the constructor so both shapes leave this
// endpoint as the JSON error object its contract promises.
$inferDocDateAuthPending = true;
ob_start();
register_shutdown_function(function () use (&$inferDocDateAuthPending) {
    if (!$inferDocDateAuthPending) return; // normal path: already flushed below
    $body = ob_get_level() > 0 ? trim((string)ob_get_clean()) : '';
    echo json_encode(['error' => $body !== '' ? $body : 'Unauthorized']);
});
$sla = new CMSLAClient('gpt3');
$inferDocDateAuthPending = false;
ob_end_flush();

if (!$sla->getUserId()) {
    inferDocDateFail(401, 'Only signed in users can use this service; provide a valid token.');
}

// --- 2) Read the staged file ---------------------------------------------
$fileField = null;
if (isset($_FILES['file'])) $fileField = 'file';
elseif (isset($_FILES['document'])) $fileField = 'document';

if (!$fileField) {
    inferDocDateFail(400, 'Missing uploaded file. Use form field name "file".');
}

$origName = $_FILES[$fileField]['name'] ?? '';
$tmpPath = $_FILES[$fileField]['tmp_name'] ?? null;
$uploadError = $_FILES[$fileField]['error'] ?? UPLOAD_ERR_NO_FILE;

// An upload PHP itself rejected (size limits included) is a guarded case, not
// an error: the client is expected to carry on with its heuristic prefill.
if ($uploadError !== UPLOAD_ERR_OK || !$tmpPath || !is_uploaded_file($tmpPath)) {
    error_log('infer_doc_date: upload not usable (error=' . $uploadError . '), returning no date');
    inferDocDateRespond(null);
}

// --- 3) Size and format guards (no model call) ---------------------------
$size = filesize($tmpPath);
if ($size === false) {
    $size = (int)($_FILES[$fileField]['size'] ?? 0);
}
if ($size <= 0 || $size > INFER_DOC_DATE_MAX_BYTES) {
    error_log('infer_doc_date: skipping inference, size ' . $size . ' bytes outside the Bedrock document-block limit');
    inferDocDateRespond(null);
}

$format = strtolower(pathinfo($origName, PATHINFO_EXTENSION));
if (!in_array($format, INFER_DOC_DATE_FORMATS, true)) {
    error_log('infer_doc_date: skipping inference, unsupported format "' . $format . '"');
    inferDocDateRespond(null);
}

$bytes = file_get_contents($tmpPath);
if ($bytes === false || $bytes === '') {
    error_log('infer_doc_date: skipping inference, uploaded file could not be read');
    inferDocDateRespond(null);
}

try {
    if (llmMockEnabled()) {
        $date = llmMockInferDocumentDate($origName, $bytes, $format);
        error_log('infer_doc_date: LLM mock enabled, returning synthetic date result');
        inferDocDateRespond($date, $date === null ? 'low' : 'high');
    }
} catch (RuntimeException $e) {
    error_log('infer_doc_date: invalid LLM mock configuration: ' . $e->getMessage());
    inferDocDateFail(500, 'Server configuration error');
}

// --- 4) Ask the model ----------------------------------------------------
// Loaded only now, so an unauthenticated or guarded request never even
// constructs a Bedrock client. aws-claude-tools.php resolves its own requires
// relative to its directory, hence the cwd dance (same as the Unit tests that
// include it).
if (!defined('AWS_CLAUDE_TOOLS_INCLUDE_ONLY')) {
    define('AWS_CLAUDE_TOOLS_INCLUDE_ONLY', true);
}
$inferDocDateCwd = getcwd();
chdir(__DIR__ . '/../llm-api/tools');
require_once __DIR__ . '/../llm-api/tools/aws-claude-tools.php';
if ($inferDocDateCwd !== false) {
    chdir($inferDocDateCwd);
}

/**
 * The date the document states about itself, or null.
 *
 * Deliberately narrow: day precision only. The vaguer shapes of
 * contracts/entity-dates.md come from extraction over the document's entities,
 * not from this pre-upload glance at the document as a whole.
 */
function inferDocDatePrompt()
{
    return "You are given a document. Determine the date of the document itself — "
        . "the date it was written, issued, dated, or held (for minutes, the date of the meeting).\n\n"
        . "Answer with EXACTLY one line and nothing else:\n"
        . "- the date as YYYY-MM-DD if the document states it or it is unambiguous, or\n"
        . "- the word NONE if the document does not state its own date.\n\n"
        . "Do not infer a date from the subject matter the document discusses, only from the "
        . "document's own dating. Do not guess. Do not explain.";
}

/** Pull the first `YYYY-MM-DD` out of the model's reply, validating the calendar date. */
function inferDocDateParseReply($text)
{
    if (!is_string($text)) return null;
    if (preg_match('/\b(\d{4})-(\d{2})-(\d{2})\b/', $text, $m) !== 1) return null;
    if (!checkdate((int)$m[2], (int)$m[3], (int)$m[1])) return null;
    return $m[1] . '-' . $m[2] . '-' . $m[3];
}

try {
    $config = new BedrockModelConfig();
    $family = $config->family();
    if ($family === 'openai' || $family === 'litellm') {
        if (!in_array($format, BedrockResponsesInput::DOCUMENT_FORMATS, true)) {
            error_log('infer_doc_date: skipping inference, unsupported format for Responses');
            inferDocDateRespond(null);
        }
        if ($format !== 'pdf' && preg_match('//u', $bytes) !== 1) {
            error_log('infer_doc_date: skipping inference, text document is not valid UTF-8');
            inferDocDateRespond(null);
        }
    }
    $selection = $config->role('document_date');
    error_log('infer_doc_date: calling ' . $family . ' model for "' . $origName . '" (' . $size . ' bytes, ' . $format . ')');
    // Include-time dependency injection lets HTTP tests supply fake providers.
    // Normal endpoint requests always use the shared invocation boundary.
    $invoke = $inferDocDateInvoke ?? 'invokeBedrockText';
    $result = $invoke($selection, [[
            'role' => 'user',
            'content' => [
                ['document' => [
                    'name' => normalizeName($origName),
                    'format' => $format,
                    'source' => ['bytes' => $bytes],
                ]],
                ['text' => inferDocDatePrompt()],
            ],
        ]], null, INFER_DOC_DATE_MAX_TOKENS, null, null, 0);
} catch (Throwable $e) {
    // Best-effort by contract: a model or transport failure is not an error the
    // client has to handle, it just means no date.
    error_log('infer_doc_date: model call failed: ' . $e->getMessage());
    inferDocDateRespond(null);
}

$date = inferDocDateParseReply($result['text']);
// `stopReason: max_tokens` means the reply was cut off; a date that survived the
// parse is still a date, but it is no longer a confident one.
$confidence = (($result['stopReason'] ?? '') === 'max_tokens') ? 'low' : 'high';
inferDocDateRespond($date, $confidence);
