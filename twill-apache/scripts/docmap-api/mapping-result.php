<?php
/**
 * mapping-result.php
 *
 * Accepts a GET request with a `task-id` (the shared id returned by ingestion
 * and listed by mapping-tasks.php) and an `Authorization: Bearer <token>`
 * header, and returns:
 *  - { state: 'waiting' } while the worker hasn't started
 *  - { state: 'inProgress', phase?: ... } while preprocessing or extraction is active
 *  - { state: 'failed', error } once the task failed
 *  - the content of the task's result file, as JSON, once it exists
 *
 * Only to a caller allowed to see the task: the token must resolve to a user
 * (401 otherwise), who must have enqueued a "user"-scoped task or belong to
 * every workspace of a "workspace:<id>"-scoped one (403 otherwise). No other
 * id resolves a task (404): the numeric queue id was enumerable, and a bare
 * external task id names a result file with no owner to check.
 */

// mapping_tasks_scope_authorized(): the same workspace check as the task listing.
if (!defined('MAPPING_TASKS_INCLUDE_ONLY')) {
    define('MAPPING_TASKS_INCLUDE_ONLY', true);
}
require_once __DIR__ . '/mapping-tasks.php';

function respond_json($code, $data) {
    http_response_code($code);
    header('Content-Type: application/json; charset=utf-8');
    echo json_encode($data);
    exit;
}

// Function to validate required parameters
function validateParams($params, $required) {
    foreach ($required as $param) {
        if (!isset($params[$param])) {
            respond_json(400, [
                'error' => "Missing required parameter: $param"
            ]);
        }
    }
    return true;
}

// Result files are written by LlmTaskHandler::createTaskFile() under the same convention
function taskResultFilePath($id) {
    return sys_get_temp_dir() . "/{$id}.json.php";
}

/**
 * A task result file's body as this endpoint serves it, or null when the file
 * cannot be read. The file is read, never include()d: its JSON carries
 * request-supplied strings (ingest options, file names), and include() would
 * run any PHP open tag among them. Files written before LlmTaskHandler stopped
 * recording it (or by a worker still running that code) carry the enqueuing
 * user's token in pollScriptParams.authToken; that member is dropped and the
 * rest re-encoded the way the writer encodes it. Any other file is returned
 * byte for byte.
 */
function mappingResultFileBody($path) {
    $body = @file_get_contents($path);
    if ($body === false) {
        return null;
    }
    $data = json_decode($body, true);
    if (is_array($data)) {
        if (isset($data['pollScriptParams']) && is_array($data['pollScriptParams'])
            && array_key_exists('authToken', $data['pollScriptParams'])) {
            unset($data['pollScriptParams']['authToken']);
            return json_encode($data, JSON_PRETTY_PRINT);
        }
        return $body;
    }
    // Undecodable, e.g. read while a worker rewrites it: blank any token value,
    // including one cut off by the end of the file.
    return preg_replace('/("authToken"\s*:\s*)"(?:[^"\\\\]|\\\\.)*"?/', '$1null', $body);
}

// Serve a result file (see mappingResultFileBody()) as JSON: under PHP's default
// text/html, the request-supplied strings it carries would render as markup on
// this origin. Never returns.
function emitTaskResultFile($path) {
    emitTaskResultBody(mappingResultFileBody($path));
}

// Serve an already-read result file body as JSON (see emitTaskResultFile()). Never returns.
function emitTaskResultBody($body) {
    header('Content-Type: application/json; charset=utf-8');
    if ($body !== null) {
        echo $body;
    }
    exit;
}

/**
 * The Authorization header as CMSLAClient will see it (its own resolver), so
 * the pre-check below can never pass a header that the client then misses.
 */
function mappingResultAuthHeader() {
    $headers = [];
    if (function_exists('getallheaders')) {
        $headers = getallheaders() ?: [];
    } elseif (function_exists('apache_request_headers')) {
        $headers = apache_request_headers() ?: [];
    }
    return CMSLAClient::resolveAuthorizationHeader($headers, $_SERVER);
}

/** The queue row a shared id names, or null. */
function mappingResultFindRow(PDO $pdo, $sharedId) {
    $stmt = $pdo->prepare("SELECT id, shared_id, scope, user_id, status, external_task_id, last_error, payload FROM task_queue WHERE shared_id = :sid");
    $stmt->execute([':sid' => $sharedId]);
    $row = $stmt->fetch(PDO::FETCH_ASSOC);
    return $row ?: null;
}

/**
 * Whether user $userId may see a queue row: a "user"-scoped task only the user
 * who enqueued it (user_id), a workspace-scoped task only a member of every
 * workspace in its scope (mapping_tasks_scope_authorized()). A task with any
 * other scope (dummy tasks use "default") is nobody's. $workspaces returns the
 * backend's GET /workspace list, or null when that call failed; it is called
 * for workspace scopes only, and its failure yields null, never access.
 */
function mappingResultRowAccess($row, $userId, callable $workspaces) {
    $scope = trim((string)($row['scope'] ?? ''));
    if (strtolower($scope) === 'user') {
        return (string)$userId !== '' && isset($row['user_id'])
            && (string)$row['user_id'] === (string)$userId;
    }
    if (stripos($scope, 'workspace:') !== 0) {
        return false;
    }
    $list = $workspaces();
    if ($list === null) {
        return null;
    }
    return mapping_tasks_scope_authorized($scope, $list);
}

function mappingResultProcessingPhase($row) {
    $payload = $row['payload'] ?? [];
    if (is_string($payload)) {
        $payload = json_decode($payload, true);
    }
    $phase = is_array($payload) ? ($payload['processingPhase'] ?? null) : null;
    return in_array($phase, ['optimizing', 'compressing', 'extracting'], true) ? $phase : null;
}

function mappingResultPhaseMessage($phase) {
    $messages = [
        'optimizing' => 'Optimizing document for extraction.',
        'compressing' => 'Compressing optimized document parts.',
        'extracting' => 'Extracting document into the graph.',
    ];
    return $messages[$phase] ?? 'Task is being processed by a worker.';
}

/** Build the queue-backed response used when no external result file exists. */
function mappingResultQueueResponse($row, $queueId, $sharedId = null) {
    $status = $row['status'] ?? 'pending';
    $phase = mappingResultProcessingPhase($row);
    $ext = isset($row['external_task_id']) ? trim((string)$row['external_task_id']) : '';

    if ($status === 'failed') {
        $response = ['state' => 'failed'];
        if ($sharedId !== null) {
            $response['sharedId'] = $sharedId;
        }
        $response['queueId'] = $queueId;
        $response['error'] = $row['last_error'] ?? 'Task failed';
        if ($phase !== null) {
            $response['phase'] = $phase;
        }
        return $response;
    }

    if ($status === 'in_progress') {
        if ($phase === null && $ext !== '') {
            $phase = 'extracting';
        }
        $response = ['state' => 'inProgress'];
        if ($sharedId !== null) {
            $response['sharedId'] = $sharedId;
        }
        $response['queueId'] = $queueId;
        if ($ext !== '') {
            $response['externalTaskId'] = $ext;
        }
        if ($phase !== null) {
            $response['phase'] = $phase;
        }
        $response['message'] = mappingResultPhaseMessage($phase);
        return $response;
    }

    if ($ext !== '') {
        $response = ['state' => 'waiting'];
        if ($sharedId !== null) {
            $response['sharedId'] = $sharedId;
        }
        $response['queueId'] = $queueId;
        $response['externalTaskId'] = $ext;
        $response['message'] = 'Processing started; waiting for result file.';
        return $response;
    }

    $response = ['state' => 'waiting'];
    if ($sharedId !== null) {
        $response['sharedId'] = $sharedId;
    }
    $response['queueId'] = $queueId;
    $response['message'] = 'Task is queued and waiting for a worker.';
    return $response;
}

/**
 * Whether a failed queue row outranks its result file: a worker that died,
 * was reaped or was cancelled leaves a file that still reports the task as
 * running. A file that already ended (finished/error/failed/timeout) is kept,
 * since it carries the detailed error.
 */
function mappingResultFileOutdated($row, $body) {
    if (($row['status'] ?? null) !== 'failed') {
        return false;
    }
    $data = json_decode((string)$body, true);
    $state = is_array($data) ? ($data['state'] ?? null) : null;
    return !in_array($state, ['finished', 'error', 'failed', 'timeout', 'completed'], true);
}

// Emit the current state for a resolved queue row: include the result file
// when present and current, otherwise report waiting/inProgress/failed from
// the queue. Never returns.
function emitQueueState($row, $queueId, $sharedId = null) {
    $ext = isset($row['external_task_id']) ? trim((string)$row['external_task_id']) : '';
    if ($ext !== '') {
        $body = mappingResultFileBody(taskResultFilePath($ext));
        if ($body !== null && !mappingResultFileOutdated($row, $body)) {
            emitTaskResultBody($body);
        }
    }
    respond_json(200, mappingResultQueueResponse($row, $queueId, $sharedId));
}

if (defined('MAPPING_RESULT_INCLUDE_ONLY') && MAPPING_RESULT_INCLUDE_ONLY) {
    return;
}

header("Access-Control-Allow-Origin: *");
header("Access-Control-Allow-Headers: Authorization");
header("Cache-Control: no-cache");

if($_SERVER['REQUEST_METHOD']=='OPTIONS') {
    http_response_code(200);
    exit;
}

require_once __DIR__ . '/../settings.php';
require_once __DIR__ . '/TaskQueueManager.php';
require_once __DIR__ . '/../cm_sla_and_caching.php';

// Main execution
if ($_SERVER['REQUEST_METHOD'] === 'GET') {
    // Validate required parameters
    $requiredParams = ['task-id'];
    validateParams($_GET, $requiredParams);

    // Extract task-id parameter
    $taskId = (string)$_GET['task-id'];

    // Sanitize task-id to prevent directory traversal
    $taskId = preg_replace('/[^a-zA-Z0-9\-_]/', '', $taskId);

    // Authentication, as in mapping-tasks.php. A header-less request gets a
    // clearer error than the plain-text 401 CMSLAClient would produce.
    $auth = mappingResultAuthHeader();
    if (!$auth || stripos($auth, 'Bearer ') !== 0) {
        respond_json(401, ['error' => 'Missing or invalid Authorization header. Expected Bearer token.']);
    }
    $sla = new CMSLAClient('docmap'); // dies with 401 if the token does not resolve to a user
    if (!$sla->getUserId()) {
        respond_json(401, ['error' => 'Unauthorized']);
    }

    try {
        // Include-time dependency injection lets HTTP tests supply the queue
        // offline (mapping_result_router.php). Normal requests always use the
        // PostgreSQL queue, with the same connection settings as the workers.
        $pdo = isset($mappingResultQueuePdo)
            ? $mappingResultQueuePdo()
            : (new TaskQueueManager($GLOBALS['settings'] ?? []))->getPdo();

        $row = mappingResultFindRow($pdo, $taskId);
        if ($row === null) {
            respond_json(404, [
                'error' => 'Task not found',
                'task-id' => $taskId
            ]);
        }

        $access = mappingResultRowAccess($row, (string)$sla->getUserId(), function () use ($sla) {
            // A validated user always has a backend client; guarded as in mapping-tasks.php.
            $backend = $sla->getBackendClient();
            return $backend ? $backend->getWorkspaces() : null;
        });
        if ($access === null) {
            respond_json(500, ['error' => 'Failed to verify workspace access']);
        }
        if (!$access) {
            respond_json(403, ['error' => 'Access denied for task', 'task-id' => $taskId]);
        }

        emitQueueState($row, (int)$row['id'], (string)($row['shared_id'] ?? ''));
    } catch (Throwable $e) {
        respond_json(500, ['error' => 'Server error', 'details' => $e->getMessage()]);
    }
} else {
    // Return 405 error for non-GET requests
    respond_json(405, [
        'error' => 'Method Not Allowed. This endpoint accepts GET requests only.'
    ]);
}
?>
