<?php
/**
 * ingest_doc.php
 *
 * Accepts a file upload plus required `workspaceId`, optional `folderId`,
 * and optional `options` (JSON string). Requires Bearer Authorization header.
 * Optional preprocessing query limits affect only the submitted PDF/Office task.
 *
 * Steps (using DocumentMapper):
 *  - create a graph in the given workspace
 *  - move it to the given folder (if folderId provided)
 *  - upload the file (attach to the created graph)
 *  - enqueue PDF/Office preprocessing and mapping; instances where
 *    $settings['optimizeFiles'] is false map uploaded PDFs directly and reject
 *    Office documents
 *  - return JSON with taskId, graphId and accessibleUrl
 */

header('Access-Control-Allow-Origin: *');
header('Access-Control-Allow-Headers: Authorization, Content-Type');
header('Cache-Control: no-cache');
header('Content-Type: application/json; charset=utf-8');

if ($_SERVER['REQUEST_METHOD'] === 'OPTIONS') {
    http_response_code(200);
    exit;
}

set_time_limit(7200);
ignore_user_abort(true);

require_once __DIR__ . '/../utils.php';
require_once __DIR__ . '/../settings.php';
require_once __DIR__ . '/document_mapper.php';
require_once __DIR__ . '/PreprocessingLimits.php';

$maxUploadSizeBytes = 20 * 1024 * 1024;
$maxUploadSizeLabel = formatByteSize($maxUploadSizeBytes);

function getAuthHeader() {
    $headers = [];
    if (function_exists('getallheaders')) {
        $headers = getallheaders();
    } elseif (function_exists('apache_request_headers')) {
        $headers = apache_request_headers();
    }
    // Normalize keys to lowercase for consistent access
    $norm = [];
    foreach ($headers as $k => $v) {
        $norm[strtolower($k)] = $v;
    }
    return isset($norm['authorization']) ? $norm['authorization'] : null;
}

// Non-fatal problems collected along the way; attached to the JSON response
// as 'warnings' so they never corrupt the body by being echoed mid-stream.
$ingestWarnings = [];

function jsonBody($payload) {
    global $ingestWarnings;
    if (!empty($ingestWarnings)) {
        $payload['warnings'] = $ingestWarnings;
    }
    // Backend error bodies are raw bytes; substitute invalid UTF-8 rather than
    // letting json_encode fail and produce an empty response.
    return json_encode($payload, JSON_INVALID_UTF8_SUBSTITUTE | JSON_PARTIAL_OUTPUT_ON_ERROR);
}

/**
 * Transport-level failures (httpCode 0) embed the internal backend address in
 * the cURL message; keep that in the server log only, not in the response.
 */
function clientSafeDetail($error) {
    if (is_array($error) && ($error['httpCode'] ?? null) === 0) {
        $error['message'] = 'Backend request failed before receiving a response';
    }
    return $error;
}

/** Best-effort cleanup for a graph created by this ingestion request. */
function cleanupCreatedGraph($mapper, $graphId) {
    global $ingestWarnings;
    if (!$mapper || !$graphId) {
        return;
    }
    if (!$mapper->deleteGraph($graphId)) {
        $warning = 'Failed to delete graph after ingestion error (graphId=' . $graphId . ')';
        $lastError = $mapper->getLastError();
        $detail = is_array($lastError) ? $lastError['message'] : 'no backend error recorded';
        error_log($warning . ': ' . $detail);
        $ingestWarnings[] = $warning;
    }
}

class IngestFailure extends RuntimeException {
    private $statusCode;
    private $response;
    private $jsonResponse;

    function __construct($statusCode, $response, $jsonResponse = true) {
        parent::__construct(is_array($response) ? ($response['error'] ?? 'Ingestion failed') : (string)$response);
        $this->statusCode = $statusCode;
        $this->response = $response;
        $this->jsonResponse = $jsonResponse;
    }

    function getStatusCode() {
        return $this->statusCode;
    }

    function getResponse() {
        return $this->response;
    }

    function isJsonResponse() {
        return $this->jsonResponse;
    }
}

// 1) Authorization header required
$auth = getAuthHeader();
if (!$auth || stripos($auth, 'Bearer ') !== 0) {
    respond(401, 'Missing or invalid Authorization header. Expected Bearer token.');
}

// PHP rejects the entire request before this script starts when post_max_size
// is exceeded, leaving both $_POST and $_FILES empty. Detect that case before
// validating individual form fields so the caller receives the real reason.
$postMaxSizeSetting = ini_get('post_max_size');
$postMaxSizeBytes = iniSizeToBytes($postMaxSizeSetting);
$contentLength = isset($_SERVER['CONTENT_LENGTH']) ? (int)$_SERVER['CONTENT_LENGTH'] : 0;
if ($postMaxSizeBytes > 0 && $contentLength > $postMaxSizeBytes && empty($_POST) && empty($_FILES)) {
    respond(413, 'Request exceeds the PHP post_max_size limit of ' . $postMaxSizeSetting
        . '. Configured application file limit is ' . $maxUploadSizeLabel . '.');
}

// 2) Validate input params
$workspaceId = isset($_REQUEST['workspaceId']) ? trim($_REQUEST['workspaceId']) : null;
if (!$workspaceId || $workspaceId === '') {
    respond(400, 'Missing required parameter: workspaceId');
}
$folderId = isset($_REQUEST['folderId']) ? trim($_REQUEST['folderId']) : null; // optional

// File input: expect field name "file" (common) but accept "document" as fallback
$fileField = null;
if (isset($_FILES['file'])) $fileField = 'file';
elseif (isset($_FILES['document'])) $fileField = 'document';

if (!$fileField) {
    respond(400, 'Missing uploaded file. Use form field name "file".');
}

$origName = $_FILES[$fileField]['name'] ?? null;
$tmpPath  = $_FILES[$fileField]['tmp_name'] ?? null;
$error    = $_FILES[$fileField]['error'] ?? UPLOAD_ERR_NO_FILE;

if ($error === UPLOAD_ERR_INI_SIZE) {
    respond(413, 'Uploaded file exceeds the PHP upload_max_filesize limit of '
        . ini_get('upload_max_filesize') . '. Configured application file limit is ' . $maxUploadSizeLabel . '.');
}
if ($error === UPLOAD_ERR_FORM_SIZE) {
    $formLimit = isset($_POST['MAX_FILE_SIZE']) ? formatByteSize((int)$_POST['MAX_FILE_SIZE']) : 'the form MAX_FILE_SIZE value';
    respond(413, 'Uploaded file exceeds ' . $formLimit
        . '. Configured application file limit is ' . $maxUploadSizeLabel . '.');
}
if ($error !== UPLOAD_ERR_OK || !$tmpPath || !is_uploaded_file($tmpPath)) {
    respond(400, 'File upload failed.');
}

$uploadedSize = filesize($tmpPath);
if ($uploadedSize === false) {
    $uploadedSize = (int)($_FILES[$fileField]['size'] ?? 0);
}
if ($uploadedSize > $maxUploadSizeBytes) {
    respond(413, 'Uploaded file exceeds the maximum allowed size of ' . $maxUploadSizeLabel . '.');
}

// 3) Build $options: start from the shared defaults, then let any request-provided
// keys override them (unspecified keys keep their default value).
$defaultOptionsRaw = file_get_contents(__DIR__ . '/settings/default_llm_options.json.php');
$defaultOptions = $defaultOptionsRaw !== false ? json_decode($defaultOptionsRaw, true) : null;
if (!is_array($defaultOptions)) {
    $reason = $defaultOptionsRaw === false ? 'file_get_contents failed' : ('invalid JSON: ' . json_last_error_msg());
    error_log('ingest_doc.php: Failed to load default LLM options from '
        . __DIR__ . '/settings/default_llm_options.json.php (' . $reason . ')');
    respond(500, 'Failed to load default LLM options');
}

$requestOptions = null;
if (isset($_REQUEST['options'])) {
    $raw = trim((string)$_REQUEST['options']);
    if ($raw !== '') {
        $decoded = json_decode($raw, true);
        if (!is_array($decoded)) {
            respond(400, 'Invalid options parameter: must be a JSON object');
        }
        $requestOptions = $decoded;
    }
}

$options = $requestOptions ? array_merge($defaultOptions, $requestOptions) : $defaultOptions;
try {
    $options = docmapExtractionOptions($options);
} catch (BedrockModelConfigurationException $e) {
    error_log('ingest_doc.php: ' . $e->getMessage());
    respond(500, jsonBody(['error' => $e->getMessage()]));
}

// 4) Validate the optional document-date fields BEFORE any backend call, so an
// invalid value can never create a graph, enqueue a task, or corrupt dc:created
// (see ../../../bm-docs/contracts/entity-dates.md §6). Failures answer 400 with
// a machine-readable ErrorObject naming the offending field.
$docCreatedDateCheck = validateDocCreatedDate($_REQUEST['docCreatedDate'] ?? null);
if (!$docCreatedDateCheck['ok']) {
    respond(400, jsonBody([
        'error' => 'invalidField',
        'details' => 'docCreatedDate',
        'message' => $docCreatedDateCheck['message'],
    ]));
}
$docCreatedDate = $docCreatedDateCheck['value']; // int epoch seconds, or null

$docCreatedDateSourceCheck = validateDocCreatedDateSource($_REQUEST['docCreatedDateSource'] ?? null);
if (!$docCreatedDateSourceCheck['ok']) {
    respond(400, jsonBody([
        'error' => 'invalidField',
        'details' => 'docCreatedDateSource',
        'message' => $docCreatedDateSourceCheck['message'],
    ]));
}
$docCreatedDateSource = $docCreatedDateSourceCheck['value']; // enum value, or null

// Only supplied query limits travel with this task; defaults stay server-owned.
global $settings;
try {
    $preprocessing = PreprocessingLimits::fromQuery($_GET, $settings);
} catch (InvalidArgumentException $e) {
    respond(400, $e->getMessage());
}
if ($preprocessing) {
    $preprocessingExtension = strtolower(pathinfo($origName, PATHINFO_EXTENSION));
    $preprocessingEnabled = filter_var($settings['optimizeFiles'] ?? true, FILTER_VALIDATE_BOOLEAN);
    if (!$preprocessingEnabled || !in_array($preprocessingExtension, ['pdf', 'doc', 'docx', 'xls', 'xlsx', 'ppt', 'pptx'], true)) {
        respond(400, 'Preprocessing parameter ' . array_key_first($preprocessing) . ' requires PDF/Office preprocessing to be enabled.');
    }
}

$mapper = null;
$graphId = null;

try {
    $mapper = new DocumentMapper($settings);
    $mapper->setUserToken($auth);

    // Enrich $options with per-workspace customization (company name, content
    // language, domain-model type) fetched from the workspace settings document.
    $workspaceSettings = $mapper->curl_get_json('workspace/' . $workspaceId . '/settings');
    if (is_array($workspaceSettings)) {
        $options = DocumentMapper::withBundleOptions($options, $workspaceSettings);
    } else {
        // Don't abort the ingestion for this - fall back to whatever $options already
        // has and keep going, but surface the failure in the response warnings
        // instead of swallowing it.
        $warning = 'Failed to fetch workspace settings for ingest options adjustment (workspaceId=' . $workspaceId . ')';
        $lastError = $mapper->getLastError();
        $detail = is_array($lastError) ? $lastError['message'] : 'no backend error recorded';
        error_log($warning . ': ' . $detail);
        $ingestWarnings[] = $warning;
    }

    $customizationDoc = WorkspaceCustomization::isValidDocument($workspaceSettings) ? $workspaceSettings : null;

    $ext = strtolower(pathinfo($origName, PATHINFO_EXTENSION));
    $isPlainText = in_array($ext, ['txt', 'md'], true);
    $isOptimizable = in_array($ext, ['pdf', 'doc', 'docx', 'xls', 'xlsx', 'ppt', 'pptx'], true);

    // Instances where the file optimization service is not deployed set
    // optimizeFiles=false in settings.local.php. A PDF is then mapped exactly as
    // uploaded; Office documents have no such fallback because the mapping task
    // only reads PDF, so they are rejected instead of failing at the backend.
    $optimizeFiles = filter_var($settings['optimizeFiles'] ?? true, FILTER_VALIDATE_BOOLEAN);

    if ($isPlainText) {
        // Handle plain-text uploads by sending content to uploadAndMapText
        $text = file_get_contents($tmpPath);
        if ($text === false) {
            error_log("ingest_doc.php: Failed to read uploaded text file. tmpPath=$tmpPath, originalName=$origName");
            respond(500, jsonBody(['error' => 'Failed to read uploaded text file']));
        }
        $result = $mapper->uploadAndMapText($text, $origName, $workspaceId, false, $options, $folderId, $docCreatedDate, $customizationDoc, $docCreatedDateSource);
        if (!is_array($result) || empty($result['taskId'])) {
            $message = 'Failed to start mapping task';
            if (is_array($result) && !empty($result['error'])) {
                $message = $result['error'];
            } elseif (is_string($result) && $result !== '') {
                $message = $result;
            }
            $lastError = $mapper->getLastError();
            $detail = is_array($lastError) ? $lastError['message'] : 'no backend error recorded';
            error_log("ingest_doc.php: uploadAndMapText failed for workspaceId=$workspaceId, originalName=$origName: $message ($detail)");
            respond(500, jsonBody(['error' => $message, 'detail' => clientSafeDetail($mapper->getLastError())]));
        }
        echo jsonBody(['taskId' => $result['taskId']]);
        exit;
    } elseif ($isOptimizable) {
        // Handle PDF and Office uploads; preprocessing runs in the queue worker.
        if (!$optimizeFiles && $ext !== 'pdf') {
            respond(400, 'File optimization is not available on this instance. Only PDF and plain-text files can be ingested.');
        }

        // a) Create graph in workspace
        $graphId = $mapper->createGraph($origName, true, $workspaceId);
        if (!$graphId) {
            respond(500, jsonBody(['error' => 'Failed to create graph', 'detail' => clientSafeDetail($mapper->getLastError())]));
        }

        // b) Optionally move to folder
        if ($folderId && $folderId !== '') {
            $moved = $mapper->moveGraphToFolder($graphId, $folderId, $workspaceId);
            if (!$moved) {
                throw new IngestFailure(500, [
                    'error' => 'Failed to move graph to folder',
                    'detail' => clientSafeDetail($mapper->getLastError())
                ]);
            }
        }

        // c) Upload attachment
        $accessibleFileName = $mapper->uploadAttachment($graphId, $tmpPath, $origName);
        if ($accessibleFileName === null) {
            throw new IngestFailure(500, [
                'error' => 'Failed to upload attachment',
                'detail' => clientSafeDetail($mapper->getLastError())
            ]);
        }

        $accessibleUrl = $settings['cm_backend'] . 'graphs/' . $graphId . '/files/' . $accessibleFileName;

        // d) Start mapping task with the uploaded source. The worker derives an
        // extraction-ready optimized PDF or compressed Markdown file when the
        // preprocessing service is enabled.
        $scopes = ($workspaceId && $workspaceId !== '_my_') ? 'workspace:' . $workspaceId : 'user';
        $taskId = $mapper->startMappingTask($graphId, $accessibleFileName, $scopes, $options, null, $origName, $docCreatedDate, $customizationDoc, $docCreatedDateSource, $preprocessing);

        if (!$taskId) {
            throw new IngestFailure(500, [
                'error' => 'Failed to start mapping task',
                'detail' => clientSafeDetail($mapper->getLastError())
            ]);
        }

        // e) Return taskId, graphId and the original attachment URL as JSON
        echo jsonBody(['taskId' => $taskId, 'graphId' => $graphId, 'accessibleUrl' => $accessibleUrl]);
    } else {
        respond(400, 'Unsupported file type');
    }
} catch (Throwable $e) {
    cleanupCreatedGraph($mapper, $graphId);
    $context = " [workspaceId=$workspaceId, folderId=" . ($folderId ?? '') . ", originalName=$origName, graphId=" . ($graphId ?? '') . "]";
    if ($e instanceof IngestFailure) {
        // The underlying DocumentMapper call already error_log'd the full
        // remote-host detail (body, or an explicit empty-body note); this
        // line just correlates that failure with the ingest request itself.
        $failureResponse = $e->getResponse();
        $backendDetail = is_array($failureResponse) && isset($failureResponse['detail']['message'])
            ? $failureResponse['detail']['message'] : null;
        error_log('ingest_doc.php: ' . $e->getMessage() . ($backendDetail ? " ($backendDetail)" : '') . $context);
        $response = $e->isJsonResponse() ? jsonBody($e->getResponse()) : $e->getResponse();
        respond($e->getStatusCode(), $response);
    }
    error_log('ingest_doc.php: Unhandled exception (' . get_class($e) . '): ' . $e->getMessage()
        . ' in ' . $e->getFile() . ':' . $e->getLine() . $context . "\n" . $e->getTraceAsString());
    respond(500, jsonBody(['error' => 'Server error: ' . $e->getMessage()]));
}
