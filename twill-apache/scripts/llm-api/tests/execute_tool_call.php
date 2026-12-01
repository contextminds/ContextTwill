<?php
// scripts/llm-api/tests/execute_tool_call.php
// Accepts POST body with 'name' and optional 'id', 'input', 'workspace'/'workspaceId'.
// Invokes executeToolCall() from aws-claude-tools.php and returns its result as JSON.

header('Access-Control-Allow-Origin: *');
header('Access-Control-Allow-Headers: Authorization, Content-Type');
header('Content-Type: application/json; charset=utf-8');
header('Cache-Control: no-cache');

if ($_SERVER['REQUEST_METHOD'] === 'OPTIONS') {
    http_response_code(200);
    exit;
}

define('AWS_CLAUDE_TOOLS_INCLUDE_ONLY', true);
require_once __DIR__ . '/../tools/aws-claude-tools.php';

class ExecuteToolCallTestSla {
    private $backend;
    private $token;

    function __construct($settings, $token) {
        $this->token = $token;
        $this->backend = new CM_Backend($settings);
        $this->backend->setUserToken($token);
    }

    function getBackendClient() {
        return $this->backend;
    }

    function getUserToken() {
        return preg_replace('/^Bearer\s+/i', '', $this->token);
    }
}

function execute_tool_call_test_auth_header() {
    if (function_exists('getallheaders')) {
        $headers = getallheaders();
        foreach ($headers as $k => $v) {
            if (strtolower(trim($k)) === 'authorization' && is_string($v) && strlen(trim($v)) > 0) {
                return trim($v);
            }
        }
    }
    if (!empty($_SERVER['HTTP_AUTHORIZATION'])) {
        return trim($_SERVER['HTTP_AUTHORIZATION']);
    }
    if (!empty($_SERVER['Authorization'])) {
        return trim($_SERVER['Authorization']);
    }
    return null;
}

function execute_tool_call_test_read_body() {
    if (isset($_POST) && !empty($_POST)) {
        return $_POST;
    }

    $raw = file_get_contents('php://input');
    if (!is_string($raw) || trim($raw) === '') {
        return [];
    }

    $decoded = json_decode($raw, true);
    if (json_last_error() === JSON_ERROR_NONE && is_array($decoded)) {
        return $decoded;
    }

    throw new InvalidArgumentException('Request body must be a JSON object or form-encoded fields.');
}

function execute_tool_call_test_parse_input($value) {
    if ($value === null || $value === '') {
        return [];
    }
    if (is_array($value)) {
        return $value;
    }
    if (is_string($value)) {
        $decoded = json_decode($value, true);
        if (json_last_error() === JSON_ERROR_NONE && is_array($decoded)) {
            return $decoded;
        }
    }

    throw new InvalidArgumentException('Field input must be a JSON object or array.');
}

function execute_tool_call_test_requires_token($toolName) {
    return in_array($toolName, [
        'knowledge_base_open_topics_overview',
        'knowledge_base_get_items',
        'knowledge_base_get_document_text',
        'knowledge_base_get_item_details',
        'knowledge_base_get_strategy_context',
        'knowledge_base_write'
    ], true);
}

function execute_tool_call_test_json_safe($value, $depth = 0) {
    if ($depth > 12) {
        return '[max depth reached]';
    }
    if (is_array($value)) {
        $safe = [];
        foreach ($value as $k => $v) {
            $safe[$k] = execute_tool_call_test_json_safe($v, $depth + 1);
        }
        return $safe;
    }
    if (is_object($value)) {
        $safe = ['__object' => get_class($value)];
        if (method_exists($value, 'getSize')) {
            $safe['size'] = $value->getSize();
        }
        if (method_exists($value, 'getMetadata')) {
            $safe['metadata'] = $value->getMetadata();
        }
        if (empty($safe['metadata']) && method_exists($value, '__toString')) {
            $text = (string) $value;
            $safe['preview'] = strlen($text) > 1000 ? substr($text, 0, 1000) : $text;
            $safe['truncated'] = strlen($text) > 1000;
        }
        return $safe;
    }
    if (is_resource($value)) {
        return ['__resource' => get_resource_type($value)];
    }
    return $value;
}

try {
    $body = execute_tool_call_test_read_body();
    $name = $body['name'] ?? $body['toolName'] ?? null;
    if (!is_string($name) || trim($name) === '') {
        http_response_code(400);
        echo json_encode([
            'error' => 'Bad Request',
            'message' => 'Missing required field: name'
        ]);
        return;
    }
    $name = trim($name);

    $id = $body['id'] ?? $body['toolUseId'] ?? ('test_tool_' . bin2hex(random_bytes(4)));
    $id = is_scalar($id) ? (string) $id : 'test_tool_call';
    $input = execute_tool_call_test_parse_input($body['input'] ?? []);
    $workspace = $body['workspace'] ?? $body['workspaceId'] ?? null;
    $workspace = is_scalar($workspace) && trim((string) $workspace) !== '' ? trim((string) $workspace) : null;

    $token = execute_tool_call_test_auth_header();
    if (!$token && isset($body['token']) && is_scalar($body['token']) && trim((string) $body['token']) !== '') {
        $token = trim((string) $body['token']);
    }

    if (!$token && execute_tool_call_test_requires_token($name)) {
        http_response_code(400);
        echo json_encode([
            'error' => 'Bad Request',
            'message' => 'This tool requires an Authorization header or token field.'
        ]);
        return;
    }

    $sla = $token ? new ExecuteToolCallTestSla($settings, $token) : null;

    $result = executeToolCall($id, $name, $input, [
        'sla' => $sla,
        'workspace' => $workspace,
        'settings' => $settings
    ]);

    http_response_code(200);
    echo json_encode([
        'toolCall' => [
            'id' => $id,
            'name' => $name,
            'workspace' => $workspace,
            'input' => $input
        ],
        'result' => execute_tool_call_test_json_safe($result)
    ], JSON_UNESCAPED_SLASHES | JSON_UNESCAPED_UNICODE | JSON_INVALID_UTF8_SUBSTITUTE | JSON_PARTIAL_OUTPUT_ON_ERROR);
} catch (InvalidArgumentException $e) {
    http_response_code(400);
    echo json_encode([
        'error' => 'Bad Request',
        'message' => $e->getMessage()
    ]);
} catch (Throwable $e) {
    http_response_code(500);
    echo json_encode([
        'error' => 'Internal Server Error',
        'message' => $e->getMessage()
    ]);
}
