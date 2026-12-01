<?php
/**
 * mapping-tasks.php
 *
 * GET lists llm_mapping queue records; POST {"cancel": [taskIds]} cancels the
 * caller's own pending/in_progress tasks (they become failed, last_error
 * "Cancelled by user"; a running worker stops at its next heartbeat);
 * DELETE removes explicit owned finished tasks/results.
 *
 * Input:
 *  - Authorization: Bearer <token> header (required). The token is validated
 *    against the backend via CMSLAClient; an unresolvable token gets 401.
 *    A workspace scope is then authorized against the backend's
 *    GET /workspace list: every workspace in the scope must be accessible to
 *    the user, otherwise 403. The "user" scope is allowed for any
 *    authenticated user but returns only records the user enqueued
 *    (matched via the queue's user_id column).
 *  - scope (required query param): "workspace:<id>" or "user", normalized
 *    the same way as on enqueue (trimmed; workspace ids are case-sensitive,
 *    only the "workspace:" prefix and the fixed "user" token are
 *    case-insensitive).
 *  - limit (optional query param): max records, default 500, max 1000.
 *
 * Output JSON:
 *  { "scope": "...", "count": N, "tasks": [ {
 *      taskId,            shared id, pollable via mapping-result.php
 *      state,             pending | in_progress | completed | failed
 *      dateUploaded,      record creation time (ISO 8601 UTC)
 *      startedAt,         processing start time or null
 *      finishedAt,        processing end time (completion or terminal failure) or null
 *      graphId, filename, documentName, docCreatedDate, docCreatedDateSource
 *                         from the task payload
 *  } ] }
 */

$mapping_tasks_include_only = defined('MAPPING_TASKS_INCLUDE_ONLY') && MAPPING_TASKS_INCLUDE_ONLY;

require_once __DIR__ . '/../settings.php';
require_once __DIR__ . '/TaskQueueManager.php';

function mapping_tasks_iso_utc($timestamp) {
    if ($timestamp === null || $timestamp === '') return null;
    try {
        $dt = new DateTime($timestamp);
        return $dt->setTimezone(new DateTimeZone('UTC'))->format('Y-m-d\TH:i:s\Z');
    } catch (Throwable $e) {
        return $timestamp;
    }
}

/**
 * Map a task_queue row (as returned by TaskQueueManager::list_tasks_by_scope)
 * to the public API shape. Only whitelisted payload fields are exposed —
 * the payload also carries the enqueuing user's token, which must not leak.
 */
function mapping_tasks_format_row($row) {
    $payload = $row['payload'] ?? [];
    if (is_string($payload)) {
        $decoded = json_decode($payload, true);
        $payload = is_array($decoded) ? $decoded : [];
    }
    return [
        'taskId' => $row['shared_id'] ?? null,
        'state' => $row['status'] ?? null,
        'dateUploaded' => mapping_tasks_iso_utc($row['created_at'] ?? null),
        'startedAt' => mapping_tasks_iso_utc($row['started_at'] ?? null),
        'finishedAt' => mapping_tasks_iso_utc($row['finished_at'] ?? null),
        'graphId' => $payload['graphId'] ?? null,
        'filename' => $payload['sourceFileName'] ?? ($payload['filename'] ?? null),
        'documentName' => $payload['documentName'] ?? null,
        'docCreatedDate' => $payload['docCreatedDate'] ?? null,
        'docCreatedDateSource' => $payload['docCreatedDateSource'] ?? null,
    ];
}

/**
 * Check a scope against the workspaces the user can access, as returned by
 * the backend GET /workspace. Every comma-separated part of the scope must be
 * workspace:<id> with <id> matching a 'name' entry inside a workspace's 'id'
 * array. Workspace ids are case-sensitive; only the 'workspace:' prefix is
 * matched case-insensitively. Scopes that cannot be tied to a workspace are
 * rejected ("user" is handled separately by the caller).
 */
function mapping_tasks_scope_authorized($scope, $workspaces) {
    if (!is_array($workspaces)) return false;

    $allowed = [];
    foreach ($workspaces as $ws) {
        if (!is_array($ws) || !isset($ws['id']) || !is_array($ws['id'])) continue;
        foreach ($ws['id'] as $idPart) {
            if (is_array($idPart) && isset($idPart['name']) && is_string($idPart['name']) && $idPart['name'] !== '') {
                $allowed[$idPart['name']] = true;
            }
        }
    }

    $parts = array_filter(array_map('trim', explode(',', trim((string)$scope))));
    if (empty($parts)) return false;
    foreach ($parts as $part) {
        if (stripos($part, 'workspace:') !== 0) return false;
        $wsId = substr($part, strlen('workspace:'));
        if ($wsId === '' || !isset($allowed[$wsId])) return false;
    }
    return true;
}

/**
 * Parse a JSON body whose only member, $key, lists 1 to 100 shared task ids.
 * Runs before any database or filesystem access.
 */
function mapping_tasks_parse_ids(string $body, string $key, string $shapeError): array {
    $decoded = json_decode($body);
    if (strlen($body) > 65536 || !($decoded instanceof stdClass)
        || array_diff(array_keys(get_object_vars($decoded)), [$key])
        || !isset($decoded->$key) || !is_array($decoded->$key)
        || count($decoded->$key) < 1 || count($decoded->$key) > 100) {
        throw new TaskCleanupException($shapeError, 400);
    }
    foreach ($decoded->$key as $id) {
        if (!is_string($id) || !preg_match('/\A[a-f0-9]{36}\z/', $id)) {
            throw new TaskCleanupException('Invalid shared task ID.', 400);
        }
    }
    return array_values(array_unique($decoded->$key));
}

/** Parse the DELETE body: {"taskIds": [...]}. */
function mapping_tasks_delete_ids(string $body): array {
    return mapping_tasks_parse_ids($body, 'taskIds', 'Expected JSON with 1 to 100 explicit taskIds.');
}

/** Parse the POST cancel body: {"cancel": [...]}. */
function mapping_tasks_cancel_ids(string $body): array {
    return mapping_tasks_parse_ids($body, 'cancel', 'Expected JSON with 1 to 100 task IDs to cancel.');
}

/**
 * Delete the graphs of tasks cancelled before any worker started them, as a
 * worker does after any terminal failure. A task cancelled while running is
 * left to its worker, which deletes the graph once it notices the
 * cancellation (it may be mid-save until then). Best effort: each cleaned-up
 * entry gains graphDeleted true|false; the cancellation stands either way.
 *
 * @param object $mapper anything with deleteGraph($graphId): bool (DocumentMapper)
 */
function mapping_tasks_delete_cancelled_graphs(array $results, $mapper): array {
    foreach ($results as &$result) {
        if (($result['status'] ?? null) !== 'cancelled' || ($result['previousState'] ?? null) !== 'pending'
            || empty($result['graphId'])) {
            continue;
        }
        try {
            $result['graphDeleted'] = (bool)$mapper->deleteGraph($result['graphId']);
        } catch (Throwable $e) {
            $result['graphDeleted'] = false;
        }
        if (!$result['graphDeleted']) {
            error_log('mapping-tasks.php: could not delete graph ' . $result['graphId'] . ' of a cancelled task');
        }
    }
    unset($result);
    return $results;
}

if (!$mapping_tasks_include_only) {
    header('Access-Control-Allow-Origin: *');
    header('Access-Control-Allow-Headers: Authorization, Content-Type');
    header('Access-Control-Allow-Methods: GET, POST, DELETE, OPTIONS');
    header('Cache-Control: no-cache');

    if ($_SERVER['REQUEST_METHOD'] === 'OPTIONS') {
        http_response_code(200);
        exit;
    }

    function respond_json($code, $data) {
        http_response_code($code);
        header('Content-Type: application/json; charset=utf-8');
        echo json_encode($data);
        exit;
    }

    require_once __DIR__ . '/../cm_sla_and_caching.php';

    // Uses CMSLAClient's own resolver so this pre-check can never accept a
    // header that CMSLAClient's constructor would then fail to see (a
    // case-sensitivity mismatch here once left getBackendClient() null after
    // the 401 guard had already passed).
    function getAuthHeader() {
        $headers = [];
        if (function_exists('getallheaders')) {
            $headers = getallheaders() ?: [];
        } elseif (function_exists('apache_request_headers')) {
            $headers = apache_request_headers() ?: [];
        }
        return CMSLAClient::resolveAuthorizationHeader($headers, $_SERVER);
    }

    if (!in_array($_SERVER['REQUEST_METHOD'], ['GET', 'POST', 'DELETE'], true)) {
        respond_json(405, ['error' => 'Method Not Allowed. This endpoint accepts GET, POST and DELETE requests only.']);
    }

    // Reject header-less requests up front for a clearer error than the
    // generic 401 an unauthenticated CMSLAClient would produce below.
    $auth = getAuthHeader();
    if (!$auth || stripos($auth, 'Bearer ') !== 0) {
        respond_json(401, ['error' => 'Missing or invalid Authorization header. Expected Bearer token.']);
    }
    $sla = new CMSLAClient('docmap'); // dies with 401 if the token does not resolve to a user
    if (!$sla->getUserId()) {
        respond_json(401, ['error' => 'Unauthorized']);
    }

    if ($_SERVER['REQUEST_METHOD'] === 'POST') {
        try {
            $taskIds = mapping_tasks_cancel_ids((string)file_get_contents('php://input', false, null, 0, 65537));
            $queue = new TaskQueueManager($GLOBALS['settings'] ?? []);
            $results = $queue->cancel_mapping_tasks($taskIds, (string)$sla->getUserId());
        } catch (TaskCleanupException $e) {
            respond_json($e->getCode(), ['error' => $e->getMessage()]);
        } catch (Throwable $e) {
            error_log('mapping-tasks.php task cancellation failed (' . get_class($e) . ')');
            respond_json(500, ['error' => 'Task cancellation failed.']);
        }
        require_once __DIR__ . '/document_mapper.php';
        $mapper = new DocumentMapper($GLOBALS['settings'] ?? []);
        $mapper->setUserToken($auth); // DocumentMapper expects the full "Bearer <token>" header value
        respond_json(200, ['results' => mapping_tasks_delete_cancelled_graphs($results, $mapper)]);
    }

    if ($_SERVER['REQUEST_METHOD'] === 'DELETE') {
        try {
            $taskIds = mapping_tasks_delete_ids((string)file_get_contents('php://input', false, null, 0, 65537));
            $queue = new TaskQueueManager($GLOBALS['settings'] ?? []);
            $results = $queue->delete_completed_mapping_tasks($taskIds, (string)$sla->getUserId());
            $hasErrors = count(array_filter($results, static fn ($result) => $result['status'] === 'error')) > 0;
            respond_json($hasErrors ? 500 : 200, ['results' => $results]);
        } catch (TaskCleanupException $e) {
            respond_json($e->getCode(), ['error' => $e->getMessage()]);
        } catch (Throwable $e) {
            error_log('mapping-tasks.php task cleanup failed (' . get_class($e) . ')');
            respond_json(500, ['error' => 'Task cleanup failed.']);
        }
    }

    $scope = isset($_GET['scope']) ? trim((string)$_GET['scope']) : '';
    if ($scope === '') {
        respond_json(400, ['error' => 'Missing required parameter: scope']);
    }

    // Authorization: the 'user' scope is shared across users, so it is
    // restricted to rows the caller enqueued (user_id column). Workspace
    // scopes must only name workspaces the user can access.
    $userIdFilter = null;
    if (strtolower($scope) === 'user') {
        $userIdFilter = (string)$sla->getUserId();
    } else {
        // A validated user always has a backend client; guard anyway so a
        // future regression yields this JSON 500 instead of an HTML fatal.
        $backend = $sla->getBackendClient();
        $workspaces = $backend ? $backend->getWorkspaces() : null;
        if ($workspaces === null) {
            respond_json(500, ['error' => 'Failed to verify workspace access']);
        }
        if (!mapping_tasks_scope_authorized($scope, $workspaces)) {
            respond_json(403, ['error' => 'Access denied for scope', 'scope' => $scope]);
        }
    }

    $limit = isset($_GET['limit']) ? (int)$_GET['limit'] : 500;
    if ($limit < 1) $limit = 1;
    if ($limit > 1000) $limit = 1000;

    try {
        $tqm = new TaskQueueManager($GLOBALS['settings'] ?? []);
        $tasks = array_map('mapping_tasks_format_row', $tqm->list_tasks_by_scope('llm_mapping', $scope, $limit, $userIdFilter));
        respond_json(200, ['scope' => $scope, 'count' => count($tasks), 'tasks' => $tasks]);
    } catch (Throwable $e) {
        error_log('mapping-tasks.php error: ' . $e->getMessage());
        respond_json(500, ['error' => 'Server error', 'details' => $e->getMessage()]);
    }
}
