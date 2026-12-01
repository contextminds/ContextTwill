<?php
// scripts/llm-api/tests/get_active_items.php
// Accepts POST body with 'stags' and 'scopes' and returns CM_Backend::getActiveItems() results as JSON.

// Load settings and backend client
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
    // Fallbacks for FastCGI / different SAPIs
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

    // If already array, map to strings
    if (is_array($value)) {
        $out = [];
        foreach ($value as $v) {
            if ($v === null) continue;
            $s = trim((string)$v);
            if ($s !== '') $out[] = $s;
        }
        return $out;
    }

    // If string, try JSON first (e.g., "[\"a\",\"b\"]")
    if (is_string($value)) {
        $trim = trim($value);
        if ($trim !== '' && ($trim[0] === '[' || $trim[0] === '"' || strpos($trim, ',') !== false)) {
            $decoded = json_decode($trim, true);
            if (json_last_error() === JSON_ERROR_NONE && is_array($decoded)) {
                return to_string_array($decoded);
            }
        }
        // Fallback: comma/semicolon separated list
        $parts = preg_split('/[;,]/', $value);
        $out = [];
        foreach ($parts as $p) {
            $s = trim($p);
            if ($s !== '') $out[] = $s;
        }
        return $out;
    }

    // Fallback: cast to string and return as single item if not empty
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

$stags  = to_string_array($body['stags']  ?? []);
$scopes = to_string_array($body['scopes'] ?? []);
$debug  = filter_var($body['debug'] ?? false, FILTER_VALIDATE_BOOLEAN);
$includeHistory = filter_var($body['includeHistory'] ?? false, FILTER_VALIDATE_BOOLEAN);

// Optional token can be supplied via Authorization header or 'token' parameter
$token = get_auth_header_token();
if (!$token && isset($body['token'])) {
    $t = trim((string)$body['token']);
    if ($t !== '') $token = $t;
}

// Create backend client
try {
    if (!isset($settings) || !is_array($settings)) {
        throw new Exception('Settings not initialized.');
    }
    $client = new CM_Backend($settings);
    if ($token) {
        $client->setUserToken($token);
    }

    // Fetch active items first
    $activeItems = $client->getActiveItems($stags, $scopes, $debug, $includeHistory);

    // If caller asks for related resources, aggregate over all active items
    $relatedRequested = false;
    if (isset($body['relatedResources'])) {
        // Accept booleans, strings like "true"/"1"
        $relatedRequested = filter_var($body['relatedResources'], FILTER_VALIDATE_BOOLEAN);
    }

    if ($relatedRequested) {
        // Extract unique URIs from active items
        $uris = [];
        if (is_array($activeItems)) {
            foreach ($activeItems as $it) {
                if (is_array($it) && isset($it['uri']) && is_string($it['uri']) && $it['uri'] !== '') {
                    $uris[$it['uri']] = true;
                }
            }
        }
        $uris = array_keys($uris);

        if ($debug) echo "Fetching related resources for URIs: " . implode(', ', $uris) . " with scopes: " . implode(', ', $scopes) . "\n\n";

        if (empty($uris)) {
            throw new Exception('No resource URIs found among active items to fetch related resources for.');
        }

        // Call batch related-resources and return its raw grouped result
        $batch = $client->getBatchRelatedResources($uris, $scopes, true);

        http_response_code(200);
//        header('Content-Type: application/json; charset=utf-8');
        echo json_encode($batch === null ? [] : $batch);
        return;
    }

    // Default behavior: return active items
    if (is_array($activeItems)) {
        foreach ($activeItems as &$it) {
            if (is_array($it)) {
                unset($it['related-items']);
            }
        }
        unset($it);
    }

    http_response_code(200);
    header('Content-Type: application/json; charset=utf-8');
    echo json_encode($activeItems === null ? [] : $activeItems);
} catch (Throwable $e) {
    http_response_code(500);
    header('Content-Type: application/json; charset=utf-8');
    echo json_encode([
        'error' => 'Internal Server Error',
        'message' => $e->getMessage(),
    ]);
}
