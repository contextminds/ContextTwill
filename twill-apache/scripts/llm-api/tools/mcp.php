<?php
/**
 * MCP endpoint for the knowledge-base tools (Model Context Protocol, Streamable HTTP).
 *
 * Exposes the same tools as the Bedrock chat endpoint (aws-claude-tools.php) over
 * JSON-RPC 2.0: initialize, tools/list, tools/call. Both endpoints delegate to the
 * shared tool layer in tool-service.php; the tool catalog (tool-defs.template.json
 * expanded per workspace by ToolDefsBuilder) is the single source of truth.
 *
 * Usage:
 * - POST JSON-RPC to .../llm-api/tools/mcp.php?workspace=<workspaceId>
 *   (workspace omitted => 'user' scope, single-user fallback)
 * - Authorization: Bearer <token> required (same auth as aws-claude-tools.php)
 * - Sessions persist via Mcp-Session-Id header (file store in sys temp dir)
 *
 * Requires PHP >= 8.1 (mcp/sdk).
 * Optional: $settings['mcp_allowed_hosts'] (array of hostnames) enables the SDK's
 * DNS-rebinding protection middleware; without it only CORS + protocol-version
 * middleware run (Apache vhosts already pin the Host header in our deployments).
 */

$mcp_include_only = defined('MCP_INCLUDE_ONLY') && MCP_INCLUDE_ONLY;

require_once __DIR__ . '/../../cm_sla_and_caching.php';
require_once __DIR__ . '/tool-service.php';
require_once __DIR__ . '/../../oauth/oauth-http.php';

use Http\Discovery\Psr17Factory;
use Laminas\HttpHandlerRunner\Emitter\SapiEmitter;
use Mcp\Schema\Content\BlobResourceContents;
use Mcp\Schema\Content\EmbeddedResource;
use Mcp\Schema\Content\TextContent;
use Mcp\Schema\Request\CallToolRequest;
use Mcp\Schema\Result\CallToolResult;
use Mcp\Server;
use Mcp\Server\RequestContext;
use Mcp\Server\Session\FileSessionStore;
use Mcp\Server\Transport\Http\Middleware\CorsMiddleware;
use Mcp\Server\Transport\Http\Middleware\DnsRebindingProtectionMiddleware;
use Mcp\Server\Transport\Http\Middleware\ProtocolVersionMiddleware;
use Mcp\Server\Transport\StreamableHttpTransport;

/** Tools whose results contain items; their descriptions explain how to link one. */
const MCP_ITEM_TOOLS = [
    'knowledge_base_open_topics_overview',
    'knowledge_base_get_items',
    'knowledge_base_get_item_details',
    'knowledge_base_get_strategy_context'
];

const MCP_ITEM_LINK_INSTRUCTION = "\n\nTo link an item, write itemLinkPrefix (in the result) followed by the item's uri exactly as given, without decoding or encoding it. The uri alone is not a working link.";

/**
 * Address of the web app's item page up to the item's uri, or null when no working
 * link can be built: the connection has no workspace, or no valid public origin is
 * configured. The origin never comes from the request, which a client controls.
 */
function mcpItemLinkPrefix($settings, $workspaceId) {
    $origin = twillOAuthOrigin($settings);
    if ($origin === null || $workspaceId === null || $workspaceId === '') {
        return null;
    }
    return $origin . '/w/' . rawurlencode($workspaceId) . '/resource?uri=';
}

/**
 * Add the link prefix to a JSON result that contains item uris. It goes first, so
 * that an app that shortens long results keeps it. Only MCP results get it: the chat
 * assistant links items by their bare uri, which the web app opens itself.
 */
function mcpWithItemLinkPrefix($tool_result, $linkPrefix) {
    $result = $tool_result['result'] ?? null;
    if ($linkPrefix === null || ($tool_result['contentType'] ?? 'json') !== 'json'
        || !is_array($result) || isset($result['error']) || empty(collectResultItemUris($result))) {
        return $tool_result;
    }
    $tool_result['result'] = ['itemLinkPrefix' => $linkPrefix] + $result;
    return $tool_result;
}

function mcpMimeTypeForFormat($format) {
    $map = [
        'pdf' => 'application/pdf',
        'txt' => 'text/plain',
        'md' => 'text/markdown',
        'html' => 'text/html',
        'csv' => 'text/csv',
        'json' => 'application/json',
        'doc' => 'application/msword',
        'docx' => 'application/vnd.openxmlformats-officedocument.wordprocessingml.document',
        'xls' => 'application/vnd.ms-excel',
        'xlsx' => 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet',
        'ppt' => 'application/vnd.ms-powerpoint',
        'pptx' => 'application/vnd.openxmlformats-officedocument.presentationml.presentation'
    ];
    return $map[strtolower($format)] ?? 'application/octet-stream';
}

/**
 * Map the internal tool result shape {context, result, contentType} to an MCP
 * CallToolResult. contentType json => JSON text block (+ structuredContent for
 * object results), text => plain text block, document => base64 embedded resource.
 */
function mcpToolResultFromInternal($tool_result) {
    $contentType = $tool_result['contentType'] ?? 'json';
    $result = $tool_result['result'] ?? null;
    $isError = is_array($result) && isset($result['error']);

    if ($contentType === 'document' && is_array($result) && !$isError) {
        $bytes = $result['source']['bytes'] ?? '';
        if (is_object($bytes) && method_exists($bytes, '__toString')) {
            // AWS SDK returns a PSR-7 stream for S3 object bodies
            $bytes = (string) $bytes;
        }
        $format = isset($result['format']) && is_scalar($result['format']) ? (string) $result['format'] : 'txt';
        $name = isset($result['name']) && is_scalar($result['name']) ? (string) $result['name'] : 'document';

        $resource = new BlobResourceContents(
            'twill://documents/' . rawurlencode($name) . '.' . rawurlencode($format),
            mcpMimeTypeForFormat($format),
            base64_encode(is_scalar($bytes) ? (string) $bytes : '')
        );
        return new CallToolResult([new EmbeddedResource($resource)]);
    }

    if ($contentType === 'text') {
        $text = is_scalar($result) ? (string) $result : json_encode($result, JSON_UNESCAPED_SLASHES | JSON_UNESCAPED_UNICODE | JSON_INVALID_UTF8_SUBSTITUTE | JSON_PARTIAL_OUTPUT_ON_ERROR);
        return new CallToolResult([new TextContent($text)], $isError);
    }

    $text = json_encode($result, JSON_UNESCAPED_SLASHES | JSON_UNESCAPED_UNICODE | JSON_INVALID_UTF8_SUBSTITUTE | JSON_PARTIAL_OUTPUT_ON_ERROR);
    $structuredContent = (is_array($result) && !array_is_list($result)) ? $result : null;
    return new CallToolResult([new TextContent($text)], $isError, $structuredContent);
}

/**
 * Build the MCP server with one tool registered per expanded tool-defs
 * entry (tool-defs.template.json expanded per workspace by ToolDefsBuilder).
 * Each handler reads the raw tools/call arguments from the injected
 * RequestContext and delegates to the shared executeToolCall().
 */
function mcpBuildServer($tool_context) {
    $builder = Server::builder()
        ->setServerInfo('Twill Knowledge Base', '1.0.0')
        ->setSession(new FileSessionStore(sys_get_temp_dir() . '/twill-mcp-sessions'));

    $linkPrefix = mcpItemLinkPrefix($tool_context['settings'] ?? [], $tool_context['workspace'] ?? null);

    foreach (loadToolDefinitions($tool_context['customization'] ?? null) as $toolDef) {
        if (!isset($toolDef['name'])) continue;
        // clientOnly tools (e.g. ask_user) are handled inside the chat streaming loop
        // and have no server-side implementation; do not expose them over MCP.
        if (!empty($toolDef['clientOnly'])) continue;
        $toolName = $toolDef['name'];
        $description = $toolDef['description'] ?? null;
        if ($linkPrefix !== null && in_array($toolName, MCP_ITEM_TOOLS, true)) {
            $description .= MCP_ITEM_LINK_INSTRUCTION;
        }

        $builder = $builder->addTool(
            handler: function (RequestContext $requestContext) use ($toolName, $tool_context, $linkPrefix) {
                $request = $requestContext->getRequest();
                $arguments = $request instanceof CallToolRequest ? $request->arguments : [];
                $tool_result = executeToolCall('mcp_' . bin2hex(random_bytes(4)), $toolName, $arguments, $tool_context);
                return mcpToolResultFromInternal(mcpWithItemLinkPrefix($tool_result, $linkPrefix));
            },
            name: $toolName,
            description: $description,
            inputSchema: $toolDef['input_schema'] ?? null
        );
    }

    return $builder->build();
}

/**
 * Middleware for the Streamable HTTP transport. Explicit because the SDK's
 * default DNS-rebinding protection only allows localhost hosts, which would
 * reject dev/prod domains.
 */
function mcpBuildMiddleware($settings) {
    $middleware = [
        new CorsMiddleware(['*']),
        new ProtocolVersionMiddleware()
    ];
    if (!empty($settings['mcp_allowed_hosts']) && is_array($settings['mcp_allowed_hosts'])) {
        $middleware[] = new DnsRebindingProtectionMiddleware($settings['mcp_allowed_hosts']);
    }
    return $middleware;
}

function mcpAuthenticationError(array $settings, int $status, bool $invalidToken = false): void {
    header('Access-Control-Allow-Origin: *');
    header('Content-Type: application/json; charset=utf-8');
    header('Cache-Control: no-store');
    http_response_code($status);
    if ($status === 401) {
        $parameters = [];
        $origin = twillOAuthOrigin($settings);
        if ($origin !== null) {
            $parameters[] = 'resource_metadata="' . $origin . TWILL_OAUTH_METADATA_PATH . '"';
        }
        if ($invalidToken) {
            $parameters[] = 'error="invalid_token"';
        }
        header('WWW-Authenticate: Bearer' . ($parameters ? ' ' . implode(', ', $parameters) : ''));
        header('Access-Control-Expose-Headers: WWW-Authenticate');
        echo json_encode(['error' => 'Unauthorized', 'message' => 'Only signed in users can use this service; provide a valid token.']);
        return;
    }
    echo json_encode(['error' => 'Authentication service unavailable']);
}

if (!$mcp_include_only) {
    if ($_SERVER['REQUEST_METHOD'] == 'OPTIONS') {
        header('Access-Control-Allow-Origin: *');
        header('Access-Control-Allow-Methods: POST, GET, DELETE, OPTIONS');
        header('Access-Control-Allow-Headers: Authorization, Content-Type, Accept, Last-Event-ID, Mcp-Session-Id, Mcp-Protocol-Version');
        http_response_code(200);
        exit;
    }

    $header = twillOAuthAuthorizationHeader();
    $authorization = twillOAuthBearer($header);
    if ($authorization === null) {
        mcpAuthenticationError($settings, 401, $header !== null);
        exit;
    }
    try {
        $sla = CMSLAClient::authenticateUncached('gpt3', $authorization);
    } catch (RuntimeException $error) {
        mcpAuthenticationError($settings, 503);
        exit;
    }
    if ($sla === null) {
        mcpAuthenticationError($settings, 401, true);
        exit;
    }

    $workspaceId = null;
    if (isset($_GET['workspace']) && is_scalar($_GET['workspace']) && trim((string) $_GET['workspace']) !== '') {
        $workspaceId = trim((string) $_GET['workspace']);
    }

    $customization = WorkspaceCustomization::forWorkspace($sla->getBackendClient(), $workspaceId);

    $tool_context = [
        'sla' => $sla,
        'workspace' => $workspaceId,
        'settings' => $settings,
        'customization' => $customization
    ];

    try {
        $server = mcpBuildServer($tool_context);

        $psr17Factory = new Psr17Factory();
        $transport = new StreamableHttpTransport(
            $psr17Factory->createServerRequestFromGlobals(),
            $psr17Factory,
            $psr17Factory,
            null,
            mcpBuildMiddleware($settings)
        );

        $response = $server->run($transport);
        (new SapiEmitter())->emit($response);
    } catch (\Throwable $t) {
        error_log('MCP endpoint error: ' . $t->getMessage());
        http_response_code(500);
        header('Content-Type: application/json; charset=utf-8');
        echo json_encode(['error' => 'Internal Server Error', 'message' => $t->getMessage()]);
    }
}
