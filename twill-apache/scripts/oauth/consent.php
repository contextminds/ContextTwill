<?php

require_once __DIR__ . '/oauth-bootstrap.php';
require_once __DIR__ . '/oauth-authorization.php';

twillOAuthServe($settings, static function (string $origin) use ($settings): void {
    $method = twillOAuthMethod(['GET', 'POST']);
    $store = new TwillOAuthState($settings['mcp_oauth_cache_dir']);
    $browser = $_COOKIE[twillOAuthBrowserCookieName($origin)] ?? null;
    if ($method === 'GET') {
        $request = twillOAuthConsentRequest($store, $_GET['request_id'] ?? null, $browser);
        twillOAuthJson(200, [
            'client_name' => $request['client_name'],
            'client_redirect_host' => parse_url($request['redirect_uri'], PHP_URL_HOST),
            'lifetime_options_minutes' => TWILL_OAUTH_LIFETIMES,
            'default_lifetime_minutes' => TWILL_OAUTH_DEFAULT_LIFETIME,
            'csrf_token' => $request['csrf'],
        ]);
        return;
    }
    $redirect = twillOAuthDecide($store, $origin, twillOAuthJsonBody(), $browser);
    twillOAuthJson(200, ['redirect_url' => $redirect]);
});
