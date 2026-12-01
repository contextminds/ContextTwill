<?php

require_once __DIR__ . '/oauth-bootstrap.php';
require_once __DIR__ . '/oauth-authorization.php';

twillOAuthServe($settings, static function (string $origin) use ($settings): void {
    twillOAuthMethod(['GET']);
    $input = twillOAuthForm($_SERVER['QUERY_STRING'] ?? '');
    $store = new TwillOAuthState($settings['mcp_oauth_cache_dir']);
    $redirect = twillOAuthAuthorize($store, $origin, $input, $_COOKIE[twillOAuthBrowserCookieName($origin)] ?? null);
    header('Location: ' . $redirect, true, 302);
});
