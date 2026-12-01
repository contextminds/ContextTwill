<?php

const TWILL_OAUTH_CLIENT_TTL = 90 * 86400;

function twillOAuthRedirectAllowed(string $uri): bool
{
    if (strlen($uri) > 1024 || !preg_match('~\A[\x21-\x7e]+\z~', $uri) ||
        strpos($uri, '\\') !== false || !filter_var($uri, FILTER_VALIDATE_URL)) {
        return false;
    }
    $parts = parse_url($uri);
    if ($parts === false || isset($parts['user']) || isset($parts['pass']) || isset($parts['fragment'])) {
        return false;
    }
    return strtolower($parts['scheme']) === 'https' ||
        (strtolower($parts['scheme']) === 'http' && twillOAuthIsLoopbackHost($parts['host']));
}

function twillOAuthClientRegistration(array $input): array
{
    $uris = $input['redirect_uris'] ?? null;
    if (!is_array($uris) || !$uris || count($uris) > 8) {
        throw new TwillOAuthError(400, 'invalid_redirect_uri', 'Supply between one and eight redirect URIs.');
    }
    foreach ($uris as $uri) {
        if (!is_string($uri) || !twillOAuthRedirectAllowed($uri)) {
            throw new TwillOAuthError(400, 'invalid_redirect_uri', 'Invalid client redirect URI.');
        }
    }
    foreach (['token_endpoint_auth_method' => 'none', 'response_types' => ['code']] as $name => $supported) {
        if (array_key_exists($name, $input) && $input[$name] !== $supported) {
            throw new TwillOAuthError(400, 'invalid_client_metadata', 'Unsupported ' . $name . '.');
        }
    }
    if (array_key_exists('grant_types', $input)) {
        $grantTypes = $input['grant_types'];
        if (!is_array($grantTypes) || !in_array('authorization_code', $grantTypes, true)) {
            throw new TwillOAuthError(400, 'invalid_client_metadata', 'Unsupported grant_types.');
        }
        foreach ($grantTypes as $grantType) {
            if (!is_string($grantType) || $grantType === '') {
                throw new TwillOAuthError(400, 'invalid_client_metadata', 'Invalid grant_types.');
            }
        }
    }
    if (($input['scope'] ?? '') !== '') {
        throw new TwillOAuthError(400, 'invalid_client_metadata', 'OAuth scopes are not supported.');
    }
    $name = $input['client_name'] ?? 'OAuth client';
    if (!is_string($name) || strlen($name) > 128 || trim($name) === '' || preg_match('/[\x00-\x1f\x7f]/', $name)) {
        throw new TwillOAuthError(400, 'invalid_client_metadata', 'Invalid client name.');
    }
    return [
        'client_id' => twillOAuthRandomId(),
        'client_id_issued_at' => time(),
        'client_name' => trim($name),
        'redirect_uris' => array_values(array_unique($uris)),
        'token_endpoint_auth_method' => 'none',
        'grant_types' => ['authorization_code'],
        'response_types' => ['code'],
    ];
}

function twillOAuthRegisterClient(TwillOAuthState $store, array $registration): void
{
    $store->locked(static function () use ($store, $registration): void {
        $now = time();
        $rate = $store->get('registration-rate') ?? ['count' => 0, 'reset' => $now + 60];
        if ($rate['reset'] <= $now) {
            $rate = ['count' => 0, 'reset' => $now + 60];
        }
        $clients = array_filter($store->get('clients') ?? [], static function (array $client) use ($now): bool {
            return $client['client_id_issued_at'] + TWILL_OAUTH_CLIENT_TTL > $now;
        });
        if ($rate['count'] >= 60 || count($clients) >= 1000) {
            header('Retry-After: 60');
            throw new TwillOAuthError(429, 'temporarily_unavailable', 'Registration capacity reached.');
        }
        $rate['count']++;
        $store->save('registration-rate', $rate, $rate['reset'] - $now);
        $clients[$registration['client_id']] = $registration;
        $store->save('clients', $clients, TWILL_OAUTH_CLIENT_TTL);
    });
}

function twillOAuthFindClient(TwillOAuthState $store, string $clientId): ?array
{
    $client = ($store->get('clients') ?? [])[$clientId] ?? null;
    return $client !== null && $client['client_id_issued_at'] + TWILL_OAUTH_CLIENT_TTL > time() ? $client : null;
}
