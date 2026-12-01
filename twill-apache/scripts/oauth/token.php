<?php

require_once __DIR__ . '/oauth-bootstrap.php';
require_once __DIR__ . '/oauth-authorization.php';

twillOAuthServe($settings, static function () use ($settings): void {
    twillOAuthMethod(['POST']);
    $input = twillOAuthForm(twillOAuthBody('application/x-www-form-urlencoded'));
    $store = new TwillOAuthState($settings['mcp_oauth_cache_dir']);
    twillOAuthJson(200, twillOAuthExchange($store, $settings, $input));
});
