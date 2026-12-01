<?php

const TWILL_OAUTH_MCP_PATH = '/scripts/llm-api/tools/mcp.php';
const TWILL_OAUTH_METADATA_PATH = '/.well-known/oauth-protected-resource';
const TWILL_OAUTH_BODY_LIMIT = 16384;

class TwillOAuthError extends RuntimeException
{
    public int $status;
    public string $oauthError;

    public function __construct(int $status, string $oauthError, string $description)
    {
        parent::__construct($description);
        $this->status = $status;
        $this->oauthError = $oauthError;
    }
}

function twillOAuthIsLoopbackHost(string $host): bool
{
    return in_array(strtolower($host), ['localhost', '127.0.0.1', '[::1]'], true);
}

function twillOAuthOrigin(array $settings): ?string
{
    $origin = $settings['mcp_oauth_public_origin'] ?? null;
    if (!is_string($origin) || !filter_var($origin, FILTER_VALIDATE_URL) ||
        !preg_match('~\Ahttps?://[a-zA-Z0-9.\-\[\]:]+/?\z~', $origin)) {
        return null;
    }
    $parts = parse_url($origin);
    $scheme = $parts['scheme'];
    $host = strtolower($parts['host']);
    if ($scheme === 'http' && !twillOAuthIsLoopbackHost($host)) {
        return null;
    }
    $defaultPort = $scheme === 'https' ? 443 : 80;
    $port = $parts['port'] ?? $defaultPort;
    return $scheme . '://' . $host . ($port === $defaultPort ? '' : ':' . $port);
}

function twillOAuthMetadata(string $origin, string $document): array
{
    if ($document === 'resource') {
        return ['resource' => $origin . TWILL_OAUTH_MCP_PATH, 'authorization_servers' => [$origin]];
    }
    if ($document !== 'server') {
        throw new TwillOAuthError(404, 'invalid_request', 'Unknown metadata document.');
    }
    $base = $origin . '/scripts/oauth/';
    return [
        'issuer' => $origin,
        'authorization_endpoint' => $base . 'auth.php',
        'token_endpoint' => $base . 'token.php',
        'registration_endpoint' => $base . 'register.php',
        'response_types_supported' => ['code'],
        'grant_types_supported' => ['authorization_code'],
        'code_challenge_methods_supported' => ['S256'],
        'token_endpoint_auth_methods_supported' => ['none'],
    ];
}

function twillOAuthMethod(array $allowed): string
{
    $method = $_SERVER['REQUEST_METHOD'] ?? '';
    if (!in_array($method, $allowed, true)) {
        header('Allow: ' . implode(', ', $allowed));
        throw new TwillOAuthError(405, 'invalid_request', 'Method not allowed.');
    }
    return $method;
}

function twillOAuthBody(string $mediaType): string
{
    $actual = strtolower(trim(explode(';', $_SERVER['CONTENT_TYPE'] ?? '', 2)[0]));
    if ($actual !== $mediaType) {
        throw new TwillOAuthError(400, 'invalid_request', 'Unexpected request content type.');
    }
    $body = file_get_contents('php://input', false, null, 0, TWILL_OAUTH_BODY_LIMIT + 1);
    if ($body === false || strlen($body) > TWILL_OAUTH_BODY_LIMIT) {
        throw new TwillOAuthError(400, 'invalid_request', 'Invalid request body size.');
    }
    return $body;
}

function twillOAuthJsonBody(): array
{
    $data = json_decode(twillOAuthBody('application/json'), false, 16);
    if (!$data instanceof stdClass) {
        throw new TwillOAuthError(400, 'invalid_request', 'Expected a JSON object.');
    }
    return (array) $data;
}

function twillOAuthForm(string $encoded): array
{
    $parts = explode('&', $encoded, 33);
    if (strlen($encoded) > TWILL_OAUTH_BODY_LIMIT || count($parts) > 32) {
        throw new TwillOAuthError(400, 'invalid_request', 'Too many request parameters.');
    }
    $data = [];
    foreach ($parts as $part) {
        if ($part === '') {
            continue;
        }
        $pair = explode('=', $part, 2);
        $key = urldecode($pair[0]);
        if (array_key_exists($key, $data)) {
            throw new TwillOAuthError(400, 'invalid_request', 'Repeated request parameter.');
        }
        $data[$key] = urldecode($pair[1] ?? '');
    }
    return $data;
}

function twillOAuthAuthorizationHeader(): ?string
{
    return CMSLAClient::resolveAuthorizationHeader(
        function_exists('apache_request_headers') ? apache_request_headers() : [],
        $_SERVER
    );
}

function twillOAuthBearer(?string $authorization): ?string
{
    if ($authorization === null || !preg_match('~\ABearer +([A-Za-z0-9._\~+/-]+=*)\z~i', trim($authorization), $matches)) {
        return null;
    }
    return 'Bearer ' . $matches[1];
}

function twillOAuthRandomId(): string
{
    return rtrim(strtr(base64_encode(random_bytes(32)), '+/', '-_'), '=');
}

function twillOAuthJson(int $status, array $data): void
{
    http_response_code($status);
    header('Content-Type: application/json; charset=utf-8');
    echo json_encode($data, JSON_THROW_ON_ERROR);
}

function twillOAuthServe(array $settings, callable $handle): void
{
    header('Cache-Control: no-store');
    header('Pragma: no-cache');
    header('Referrer-Policy: no-referrer');
    try {
        $origin = twillOAuthOrigin($settings);
        if ($origin === null) {
            throw new TwillOAuthError(503, 'temporarily_unavailable', 'OAuth is not configured.');
        }
        $handle($origin);
    } catch (TwillOAuthError $error) {
        twillOAuthJson($error->status, ['error' => $error->oauthError, 'error_description' => $error->getMessage()]);
    } catch (Throwable $error) {
        error_log('Twill OAuth request failed: ' . get_class($error));
        twillOAuthJson(503, ['error' => 'temporarily_unavailable']);
    }
}
