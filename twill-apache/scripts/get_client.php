<?php
require_once 'vendor/autoload.php';
//require '../prod/s3/aws-sdk/aws-autoloader.php';
require 'settings.php';
require_once __DIR__ . '/s3_client.php';

use Aws\Credentials\CredentialProvider;
use Aws\S3\Exception\S3Exception;

$profile = 'default';
$path = './credentials.ini';

$s3settings = [
    'region'      => $settings['aws_region'],
    'version'     => 'latest'
];

if (!isset($settings['credentials']) || $settings['credentials'] != 'none') {
    $provider = CredentialProvider::ini($profile, $path);
    $provider = CredentialProvider::memoize($provider);
    $s3settings['credentials'] = $provider;
}

global $s3Client;
try {
    $s3Client = createS3Client($s3settings);
} catch (S3CredentialsConfigurationException $e) {
    error_log($e->getMessage());
    http_response_code(500);
    echo 'Server configuration error';
    exit(1);
}
?>
