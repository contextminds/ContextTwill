<?php

require_once __DIR__ . '/oauth-bootstrap.php';

twillOAuthServe($settings, static function () use ($settings): void {
    twillOAuthMethod(['POST']);
    $registration = twillOAuthClientRegistration(twillOAuthJsonBody());
    twillOAuthRegisterClient(new TwillOAuthState($settings['mcp_oauth_cache_dir']), $registration);
    twillOAuthJson(201, $registration);
});
