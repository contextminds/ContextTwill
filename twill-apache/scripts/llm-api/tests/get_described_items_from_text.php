<?php
// scripts/llm-api/tests/get_described_items_from_text.php
// Accepts POST body with 'text' (required), optional 'stags', 'scopes', 'notStatuses', 'limit', 'debug'
// Invokes CM_Backend::getDescribedItemsFromText() and returns its result as JSON.
// If 'relatedResources' is true, it aggregates URIs from described items and calls getBatchRelatedResources.

require_once __DIR__ . '/../../settings.php';
require_once __DIR__ . '/../../cm_backend_client.php';

// Helper: fetch Authorization header if provided
function get_auth_header_token() {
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

// Helper: normalize input to array of non-empty strings
function to_string_array($value) {
    if ($value === null) return [];
    if (is_array($value)) {
        $out = [];
        foreach ($value as $v) {
            if ($v === null) continue;
            $s = trim((string)$v);
            if ($s !== '') $out[] = $s;
        }
        return $out;
    }
    if (is_string($value)) {
        $trim = trim($value);
        if ($trim !== '' && ($trim[0] === '[' || $trim[0] === '"' || strpos($trim, ',') !== false)) {
            $decoded = json_decode($trim, true);
            if (json_last_error() === JSON_ERROR_NONE && is_array($decoded)) {
                return to_string_array($decoded);
            }
        }
        $parts = preg_split('/[;,]/', $value);
        $out = [];
        foreach ($parts as $p) {
            $s = trim($p);
            if ($s !== '') $out[] = $s;
        }
        return $out;
    }
    $s = trim((string)$value);
    return $s === '' ? [] : [$s];
}

// Read POST data (support form-encoded and raw JSON)
$body = null;
if (isset($_POST) && !empty($_POST)) {
    $body = $_POST;
} else {
    $raw = file_get_contents('php://input');
    if (is_string($raw) && $raw !== '') {
        $decoded = json_decode($raw, true);
        if (json_last_error() === JSON_ERROR_NONE && is_array($decoded)) {
            $body = $decoded;
        }
    }
}
$body = is_array($body) ? $body : [];

$text         = isset($body['text']) ? trim((string)$body['text']) : '';
$stags        = to_string_array($body['stags']        ?? []);
$scopes       = to_string_array($body['scopes']       ?? []);
$notStatuses  = to_string_array($body['notStatuses']  ?? []);
$limitRaw     = $body['limit'] ?? 20;
$limit        = is_numeric($limitRaw) ? max(1, (int)$limitRaw) : 20;
$debug        = filter_var($body['debug'] ?? false, FILTER_VALIDATE_BOOLEAN);

if ($text === '') {
    http_response_code(400);
    header('Content-Type: application/json; charset=utf-8');
    echo json_encode([
        'error' => 'Bad Request',
        'message' => 'Missing required field: text'
    ]);
    return;
}

// Optional token can be supplied via Authorization header or 'token' parameter
$token = get_auth_header_token();
if (!$token && isset($body['token'])) {
    $t = trim((string)$body['token']);
    if ($t !== '') $token = $t;
}

try {
    if (!isset($settings) || !is_array($settings)) {
        throw new Exception('Settings not initialized.');
    }

    $client = new CM_Backend($settings);
    if ($token) {
        $client->setUserToken($token);
    }

    // Call described items from text
    $describedItems = $client->getDescribedItemsFromText($text, $stags, $scopes, $notStatuses, $limit, false);

    // Default: return described items
    http_response_code(200);
    header('Content-Type: application/json; charset=utf-8');
    echo json_encode($describedItems === null ? [] : $describedItems);
} catch (Throwable $e) {
    http_response_code(500);
    header('Content-Type: application/json; charset=utf-8');
    echo json_encode([
        'error' => 'Internal Server Error',
        'message' => $e->getMessage(),
    ]);
}
