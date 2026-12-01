<?php

require_once __DIR__ . '/vendor/autoload.php';

use Aws\S3\S3Client;

class S3CredentialsConfigurationException extends RuntimeException
{
}

/**
 * S3-only credentials take precedence over any credentials supplied by callers.
 * Without them, preserve the caller's provider or the SDK's default chain.
 * AWS_ENDPOINT_URL_S3 is resolved by the SDK independently of credentials.
 * Custom endpoints default to path-style addressing because emulator hostnames
 * may not support bucket-prefixed DNS. Preserve any explicit caller choice.
 */
function createS3Client(array $config): S3Client
{
    $key = trim((string) getenv('S3_ACCESS_KEY_ID'));
    $secret = trim((string) getenv('S3_SECRET_ACCESS_KEY'));

    if (($key === '') !== ($secret === '')) {
        // Never include credential values in errors or logs.
        throw new S3CredentialsConfigurationException(
            'S3_ACCESS_KEY_ID and S3_SECRET_ACCESS_KEY must both be configured'
        );
    }
    if ($key !== '') {
        $config['credentials'] = ['key' => $key, 'secret' => $secret];
    }

    if (trim((string) getenv('AWS_ENDPOINT_URL_S3')) !== ''
        && !array_key_exists('use_path_style_endpoint', $config)) {
        $config['use_path_style_endpoint'] = true;
    }

    return new S3Client($config);
}
