<?php

require_once __DIR__ . '/../settings.php';
require_once __DIR__ . '/oauth-http.php';

twillOAuthServe($settings, static function (string $origin): void {
    twillOAuthMethod(['GET']);
    $document = $_GET['document'] ?? '';
    twillOAuthJson(200, twillOAuthMetadata($origin, is_string($document) ? $document : ''));
});
