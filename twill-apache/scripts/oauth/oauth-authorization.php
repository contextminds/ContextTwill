<?php

const TWILL_OAUTH_BROWSER_COOKIE = '__Host-twill-oauth';
const TWILL_OAUTH_REQUEST_TTL = 600;
const TWILL_OAUTH_CODE_TTL = 120;
const TWILL_OAUTH_LIFETIMES = [60, 1440, 10080, 20160, 43200];
const TWILL_OAUTH_DEFAULT_LIFETIME = 43200;

function twillOAuthBrowserCookieName(string $origin): string
{
    // Browsers require Secure on cookies with the __Host- prefix.
    return strpos($origin, 'https://') === 0 ? TWILL_OAUTH_BROWSER_COOKIE : 'twill-oauth-loopback';
}

function twillOAuthOpaqueId($value): bool
{
    return is_string($value) && preg_match('/\A[A-Za-z0-9_-]{43}\z/', $value) === 1;
}

function twillOAuthCallback(array $request, array $parameters): string
{
    if ($request['state'] !== null) {
        $parameters['state'] = $request['state'];
    }
    $redirect = $request['redirect_uri'];
    return $redirect . (strpos($redirect, '?') === false ? '?' : '&') . http_build_query($parameters, '', '&', PHP_QUERY_RFC3986);
}

function twillOAuthResourceAllowed(string $resource, string $canonical): bool
{
    if ($resource === $canonical) {
        return true;
    }
    $parts = explode('?', $resource, 2);
    if ($parts[0] !== $canonical || !isset($parts[1]) || strpos($parts[1], '#') !== false) {
        return false;
    }
    $query = twillOAuthForm($parts[1]);
    return count($query) === 1 && isset($query['workspace']) && trim($query['workspace']) !== '';
}

function twillOAuthAuthorize(TwillOAuthState $store, string $origin, array $input, $browser): string
{
    $clientId = $input['client_id'] ?? '';
    $redirect = $input['redirect_uri'] ?? '';
    $client = twillOAuthOpaqueId($clientId) ? twillOAuthFindClient($store, $clientId) : null;
    if ($client === null || !in_array($redirect, $client['redirect_uris'], true)) {
        throw new TwillOAuthError(400, 'invalid_request', 'Unknown client or redirect URI.');
    }
    $state = $input['state'] ?? null;
    if ($state !== null && strlen($state) > 1024) {
        throw new TwillOAuthError(400, 'invalid_request', 'Invalid OAuth state.');
    }
    $request = ['client_id' => $clientId, 'client_name' => $client['client_name'], 'redirect_uri' => $redirect, 'state' => $state];
    $canonical = $origin . TWILL_OAUTH_MCP_PATH;
    $resource = $input['resource'] ?? $canonical;
    $challenge = $input['code_challenge'] ?? '';
    if (($input['response_type'] ?? '') !== 'code') {
        return twillOAuthCallback($request, ['error' => 'unsupported_response_type']);
    }
    if (($input['scope'] ?? '') !== '') {
        return twillOAuthCallback($request, ['error' => 'invalid_scope']);
    }
    if (!twillOAuthResourceAllowed($resource, $canonical)) {
        return twillOAuthCallback($request, ['error' => 'invalid_target']);
    }
    if (($input['code_challenge_method'] ?? '') !== 'S256' || !twillOAuthOpaqueId($challenge)) {
        return twillOAuthCallback($request, ['error' => 'invalid_request']);
    }

    $browser = twillOAuthOpaqueId($browser) ? $browser : twillOAuthRandomId();
    $id = twillOAuthRandomId();
    $store->save('request:' . $id, $request + [
        'resource' => $resource,
        'challenge' => $challenge,
        'browser' => hash('sha256', $browser),
        'csrf' => twillOAuthRandomId(),
    ], TWILL_OAUTH_REQUEST_TTL);
    $cookieName = twillOAuthBrowserCookieName($origin);
    setcookie($cookieName, $browser, [
        'expires' => time() + TWILL_OAUTH_REQUEST_TTL,
        'path' => '/',
        'secure' => $cookieName === TWILL_OAUTH_BROWSER_COOKIE,
        'httponly' => true,
        'samesite' => 'Lax',
    ]);
    return $origin . '/oauth?request_id=' . $id;
}

function twillOAuthConsentRequest(TwillOAuthState $store, $id, $browser): array
{
    if (!twillOAuthOpaqueId($id)) {
        throw new TwillOAuthError(404, 'invalid_request', 'Unknown authorization request.');
    }
    $request = $store->get('request:' . $id);
    if ($request === null) {
        throw new TwillOAuthError(410, 'invalid_request', 'Authorization request expired or completed.');
    }
    if (!twillOAuthOpaqueId($browser) || !hash_equals($request['browser'], hash('sha256', $browser))) {
        throw new TwillOAuthError(403, 'invalid_request', 'Authorization request belongs to a different browser.');
    }
    return $request;
}

function twillOAuthCheckCsrf(array $request, $csrf): void
{
    if (!is_string($csrf) || !hash_equals($request['csrf'], $csrf)) {
        throw new TwillOAuthError(403, 'invalid_request', 'Invalid consent request.');
    }
}

function twillOAuthDecide(TwillOAuthState $store, string $origin, array $input, $browser): string
{
    if (($_SERVER['HTTP_ORIGIN'] ?? '') !== $origin) {
        throw new TwillOAuthError(403, 'invalid_request', 'Consent must be submitted from the Twill origin.');
    }
    $id = $input['request_id'] ?? null;
    $csrf = $input['csrf_token'] ?? null;
    $request = twillOAuthConsentRequest($store, $id, $browser);
    twillOAuthCheckCsrf($request, $csrf);

    $decision = $input['decision'] ?? '';
    $lifetime = $input['lifetime_minutes'] ?? null;
    $authorization = null;
    if ($decision === 'approve') {
        if (!in_array($lifetime, TWILL_OAUTH_LIFETIMES, true)) {
            throw new TwillOAuthError(400, 'invalid_request', 'Choose a supported authorization duration.');
        }
        $authorization = twillOAuthBearer(twillOAuthAuthorizationHeader());
        if ($authorization === null || CMSLAClient::authenticateUncached('gpt3', $authorization) === null) {
            throw new TwillOAuthError(401, 'invalid_token', 'Sign in to Twill to authorize this client.');
        }
    } elseif ($decision !== 'deny') {
        throw new TwillOAuthError(400, 'invalid_request', 'Unknown consent decision.');
    }

    return $store->locked(static function () use ($store, $id, $browser, $csrf, $authorization, $lifetime): string {
        $request = twillOAuthConsentRequest($store, $id, $browser);
        twillOAuthCheckCsrf($request, $csrf);
        $store->remove('request:' . $id);
        if ($authorization === null) {
            return twillOAuthCallback($request, ['error' => 'access_denied']);
        }
        $code = twillOAuthRandomId();
        $store->save('code:' . hash('sha256', $code), [
            'client_id' => $request['client_id'],
            'redirect_uri' => $request['redirect_uri'],
            'resource' => $request['resource'],
            'challenge' => $request['challenge'],
            'authorization' => $authorization,
            'lifetime' => $lifetime,
        ], TWILL_OAUTH_CODE_TTL);
        return twillOAuthCallback($request, ['code' => $code]);
    });
}

function twillOAuthExchange(TwillOAuthState $store, array $settings, array $input): array
{
    if (($input['grant_type'] ?? '') !== 'authorization_code') {
        throw new TwillOAuthError(400, 'unsupported_grant_type', 'Only authorization_code is supported.');
    }
    if (twillOAuthAuthorizationHeader() !== null || array_key_exists('client_secret', $input)) {
        throw new TwillOAuthError(400, 'invalid_client', 'Only public clients are supported.');
    }
    $clientId = $input['client_id'] ?? '';
    $code = $input['code'] ?? '';
    $verifier = $input['code_verifier'] ?? '';
    if (!twillOAuthOpaqueId($clientId) || twillOAuthFindClient($store, $clientId) === null) {
        throw new TwillOAuthError(400, 'invalid_client', 'Unknown client.');
    }
    $invalidGrant = new TwillOAuthError(400, 'invalid_grant', 'Invalid or expired authorization code.');
    if (!twillOAuthOpaqueId($code) || !preg_match('/\A[A-Za-z0-9._~-]{43,128}\z/', $verifier)) {
        throw $invalidGrant;
    }
    $key = 'code:' . hash('sha256', $code);
    $challenge = rtrim(strtr(base64_encode(hash('sha256', $verifier, true)), '+/', '-_'), '=');
    $grant = $store->locked(static function () use ($store, $key, $input, $clientId, $challenge, $invalidGrant): array {
        $grant = $store->get($key);
        if ($grant === null || $grant['client_id'] !== $clientId || $grant['redirect_uri'] !== ($input['redirect_uri'] ?? '') ||
            !hash_equals($grant['challenge'], $challenge)) {
            throw $invalidGrant;
        }
        if (($input['resource'] ?? $grant['resource']) !== $grant['resource']) {
            throw new TwillOAuthError(400, 'invalid_target', 'Invalid MCP resource.');
        }
        $store->remove($key);
        return $grant;
    });

    $backend = new CM_Backend($settings, false);
    $backend->setUserToken($grant['authorization']);
    $result = $backend->curl_get_json('user/new-token', 'POST', ['exclusive' => 'true', 'lifetime' => $grant['lifetime']]);
    $failure = $backend->getLastError();
    if (in_array($failure['httpCode'] ?? null, [401, 403], true)) {
        throw $invalidGrant;
    }
    $token = $result['token'] ?? null;
    if ($failure !== null || !is_string($token) || twillOAuthBearer('Bearer ' . $token) !== 'Bearer ' . $token) {
        throw new TwillOAuthError(503, 'server_error', 'Could not issue a Twill access token. Start authorization again.');
    }
    return ['access_token' => $token, 'token_type' => 'Bearer', 'expires_in' => $grant['lifetime'] * 60];
}
