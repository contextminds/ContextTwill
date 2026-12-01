<?php
/**
 * Manual-inspection script: echoes the tool-defs.template.json expansion
 * (and, optionally, the skill catalog) for a given workspace.
 *
 * Builds a real CM_Backend and calls WorkspaceCustomization::forWorkspace(),
 * so it fetches the workspace's actual settings document from the CM backend
 * configured in settings.php (the active $settings, e.g. dev). RequestCache
 * is deliberately NOT loaded here, so every run re-fetches — convenient while
 * iterating on a workspace's customization.json.
 *
 * CLI usage:
 *   php scripts/llm-api/tests/tool_defs_for_workspace.php --workspace=<id> --token=<bearer-token> [--skills] [--compact]
 *
 * HTTP usage (mirrors the sibling scripts in this directory):
 *   POST/GET with 'workspace' (or 'workspaceId') and 'token' fields (or an
 *   Authorization header instead of 'token'), optional 'skills=1', optional
 *   'compact=1' to disable pretty-printing.
 *
 * Either entry point: omitting the token still works (falls back to bundled
 * board defaults, same as production graceful degradation) but only a real
 * token will fetch the workspace's actual settings document.
 */

require_once __DIR__ . '/../../settings.php';
require_once __DIR__ . '/../tools/tool-service.php';

function tool_defs_for_workspace_cli_args($argv) {
    $out = ['workspace' => null, 'token' => null, 'skills' => false, 'compact' => false];
    foreach (array_slice($argv, 1) as $arg) {
        if ($arg === '--skills') {
            $out['skills'] = true;
        } elseif ($arg === '--compact') {
            $out['compact'] = true;
        } elseif (strpos($arg, '--workspace=') === 0) {
            $out['workspace'] = substr($arg, strlen('--workspace='));
        } elseif (strpos($arg, '--token=') === 0) {
            $out['token'] = substr($arg, strlen('--token='));
        }
    }
    return $out;
}

function tool_defs_for_workspace_http_auth_header() {
    if (function_exists('getallheaders')) {
        foreach (getallheaders() as $k => $v) {
            if (strtolower(trim($k)) === 'authorization' && is_string($v) && trim($v) !== '') {
                return trim($v);
            }
        }
    }
    if (!empty($_SERVER['HTTP_AUTHORIZATION'])) return trim($_SERVER['HTTP_AUTHORIZATION']);
    if (!empty($_SERVER['Authorization'])) return trim($_SERVER['Authorization']);
    return null;
}

function tool_defs_for_workspace_http_body() {
    $body = (isset($_POST) && !empty($_POST)) ? $_POST : [];
    if (empty($body)) {
        $raw = file_get_contents('php://input');
        if (is_string($raw) && trim($raw) !== '') {
            $decoded = json_decode($raw, true);
            if (json_last_error() === JSON_ERROR_NONE && is_array($decoded)) {
                $body = $decoded;
            }
        }
    }
    return array_merge($_GET ?: [], $body);
}

function tool_defs_for_workspace_bool($value) {
    return filter_var($value, FILTER_VALIDATE_BOOLEAN);
}

/**
 * Builds the JSON-serializable inspection payload for one workspace: the
 * expanded tool defs, a customization summary, and (optionally) the skill
 * catalog with each entry's full body inlined.
 */
function tool_defs_for_workspace_build_report($settings, $workspace, $token, $includeSkills) {
    $backend = new CM_Backend($settings);
    if (is_string($token) && trim($token) !== '') {
        $backend->setUserToken(preg_match('/^Bearer\s+/i', $token) ? $token : ('Bearer ' . $token));
    }

    $customization = WorkspaceCustomization::forWorkspace($backend, $workspace);
    $toolDefs = ToolDefsBuilder::build($customization);

    $report = [
        'workspace' => $workspace,
        'hadToken' => is_string($token) && trim($token) !== '',
        'customization' => [
            'isFallback' => $customization->isFallback(),
            'typeId' => $customization->typeId(),
            'companyName' => $customization->companyName(),
            'kbLanguageDefault' => $customization->kbLanguageDefault(),
            'itemTypeIds' => $customization->itemTypeIds(),
            'transactionalTypeIds' => $customization->itemTypeIds('transactional'),
            'strategicCategoryIds' => $customization->strategicCategoryIds(),
            'strategyCarrierTypeIds' => $customization->strategyCarrierTypeIds(),
        ],
        'toolDefs' => $toolDefs,
        'toolNames' => array_values(array_map(function ($t) { return $t['name'] ?? null; }, $toolDefs)),
    ];

    if ($includeSkills) {
        $catalog = SkillCatalog::forCustomization($customization);
        $report['skillCatalog'] = array_map(function ($entry) {
            $entry['body'] = SkillCatalog::body($entry);
            unset($entry['path']); // local filesystem detail, not useful for inspection output
            return $entry;
        }, $catalog);
    }

    return $report;
}

$jsonFlags = JSON_UNESCAPED_SLASHES | JSON_UNESCAPED_UNICODE | JSON_INVALID_UTF8_SUBSTITUTE | JSON_PARTIAL_OUTPUT_ON_ERROR;

if (PHP_SAPI === 'cli') {
    $args = tool_defs_for_workspace_cli_args($argv);
    if (!$args['workspace']) {
        fwrite(STDERR, "Usage: php tool_defs_for_workspace.php --workspace=<id> --token=<bearer-token> [--skills] [--compact]\n");
        exit(1);
    }

    try {
        $report = tool_defs_for_workspace_build_report($settings, $args['workspace'], $args['token'], $args['skills']);
        echo json_encode($report, $jsonFlags | ($args['compact'] ? 0 : JSON_PRETTY_PRINT)) . "\n";
    } catch (Throwable $e) {
        fwrite(STDERR, 'Error: ' . $e->getMessage() . "\n");
        exit(1);
    }
    return;
}

header('Access-Control-Allow-Origin: *');
header('Access-Control-Allow-Headers: Authorization, Content-Type');
header('Content-Type: application/json; charset=utf-8');
header('Cache-Control: no-cache');

if ($_SERVER['REQUEST_METHOD'] === 'OPTIONS') {
    http_response_code(200);
    exit;
}

try {
    $body = tool_defs_for_workspace_http_body();
    $workspace = $body['workspace'] ?? $body['workspaceId'] ?? null;
    $workspace = is_scalar($workspace) && trim((string) $workspace) !== '' ? trim((string) $workspace) : null;

    if (!$workspace) {
        http_response_code(400);
        echo json_encode(['error' => 'Bad Request', 'message' => 'Missing required field: workspace'], $jsonFlags);
        return;
    }

    $token = tool_defs_for_workspace_http_auth_header();
    if (!$token && isset($body['token']) && is_scalar($body['token']) && trim((string) $body['token']) !== '') {
        $token = trim((string) $body['token']);
    }

    $includeSkills = tool_defs_for_workspace_bool($body['skills'] ?? false);
    $compact = tool_defs_for_workspace_bool($body['compact'] ?? false);

    $report = tool_defs_for_workspace_build_report($settings, $workspace, $token, $includeSkills);

    http_response_code(200);
    echo json_encode($report, $jsonFlags | ($compact ? 0 : JSON_PRETTY_PRINT));
} catch (Throwable $e) {
    http_response_code(500);
    echo json_encode(['error' => 'Internal Server Error', 'message' => $e->getMessage()], $jsonFlags);
}
