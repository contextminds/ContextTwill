<?php

// Values identical across every environment that defines them today. Each
// environment array below is built as array_merge($defaults, [...]), the
// same merge idiom settings.local.php uses one layer up. Keys that differ
// per environment (URLs, hosts, admins, pg_user/host/database, etc.) stay
// in their own array below and are never moved here.
//
// pg_password is deliberately excluded: it's a per-environment secret
// placeholder ("supplied by settings.local.php on the server"), and prod
// omits the whole pg_* block on purpose — defaulting it would mask a
// missing required override.
$defaults = [
    'optimizeFiles' => true, // backend file-optimization service available (see ingest_doc.php)
    'protected_operations_sign_up' => false,
    'protected_operations_workspace_creation' => false,
    'backend_email_enabled' => false,
    // LLM routing and model IDs. Set deployment-specific values in
    // settings.local.php or the process environment.
    'bedrock_model_family' => 'claude', // claude | openai | litellm
    'bedrock_haiku_model_id' => 'eu.anthropic.claude-haiku-4-5-20251001-v1:0',
    'bedrock_sonnet_model_id' => 'eu.anthropic.claude-sonnet-4-6',
    'bedrock_opus_model_id' => 'eu.anthropic.claude-opus-4-7',
    'bedrock_gpt_sol_model_id' => '', // Required when this model is selected
    'bedrock_gpt_luna_model_id' => '', // Required when this model is selected
    'litellm_basic_model_id' => 'basic',
    'litellm_pro_model_id' => 'pro',
    'litellm_base_url' => '', // Gateway API base ending in /v1
    'litellm_api_key' => '',
    'cm_backend_timeout' => 600,
    'cm_backend_connect_timeout' => 30,
    // One create-graph-status poll (LlmTaskHandler); the poll is retried
    // twice before the task fails, so a lost response costs minutes, not hours.
    'cm_backend_status_timeout' => 60,
    // A worker that stops reporting for this long is presumed dead and its
    // in_progress task is failed. TaskQueueManager::heartbeatTimeoutSeconds()
    // never goes below the longest single backend call plus a margin, so
    // raising a cm_backend_*_timeout cannot make healthy workers look dead.
    'llm_task_heartbeat_timeout_seconds' => 900,
    'mcp_oauth_public_origin' => '',
    'mcp_oauth_cache_dir' => '/dev/shm/twill-mcp-oauth',
    // Safe to default: TaskQueueManager::resolveConnectionParams() gives the
    // PGPORT env var top priority regardless of what's in $settings, so
    // defaulting pg_port here never blocks that override.
    'pg_port' => '5432',
    // Tuning for DocumentMapper::optimizeFileToPdf(), called from
    // Worker.php's preprocessing step.
    'docmap_optimize' => [
        'max_doc_size' => 15 * 1024 * 1024,
        'max_pages' => 50,
        'overlapping_pages' => 2,
    ],
    // Bedrock Knowledge Base type for the baseline retrieval routes: MANAGED
    // (AWS owns the index) or VECTOR (a vector store the account owns). Must
    // match the knowledge base -- Retrieve refuses the other one's search
    // shape. An instance with a vector-store KB overrides it in
    // settings.local.php; never repeat it in an environment block below,
    // where array_merge would silently beat this value.
    'bedrock_kb_type' => 'MANAGED',
];

// Deployment-specific values -- service hosts and ports, private IPs, bucket
// names, admin e-mails, Postgres user and host -- are NOT committed: this
// repository is public. Every environment block below carries placeholders
// only ('' / [] = "supplied by settings.local.php"), and the real values live
// in each machine's scripts/settings.local.php (see settings.local.template.php
// for the keys each environment needs). An empty 'admins' list means nobody is
// an admin, which fails closed.

// Developer machine. Points at services on this machine; a developer who
// works against a shared backend sets the hosts in settings.local.php.
$localhost_settings = array_merge($defaults, [
    'llm_worker_path' => dirname(__DIR__) . '/local-scripts/queue-worker.php',
    'bucketname' => '',
    'aws_region' => 'us-east-1',
    // baseline-retrieval-endpoint: the Bedrock Knowledge Base the classic-RAG
    // baseline answers from. Empty means "not configured" -- the baseline
    // routes then refuse rather than answering from somewhere else.
    'bedrock_kb_id' => '',
    'bedrock_kb_data_source_id' => '',
    // 'bedrock_kb_region' => '',   // defaults to the instance's Bedrock region
    // Off by default. The signed-in check is authentication, not authorization,
    // and this index is instance-wide: without these two the corpus would be
    // readable by any signed-in user of any workspace.
    'bedrock_kb_enabled' => false,
    'bedrock_kb_workspaces' => [],   // workspace ids permitted to use the routes
    'cm_backend' => 'http://localhost:8801/api/',
    'external_api_url' => 'http://localhost/api/',
    'files_bucket' => '',
    'admins' => [],
    'bucket_urlbase' => '',
    'cm_admin_backend' => 'http://localhost:8810/',
    'thumbnail_upload' => 'http://localhost/scripts/upload.php',
    'thumbnails_disabled' => false,
    'sla_service'  => 'localhost:9902',
    'rdf4j' => 'http://localhost:8080/rdf4j-server/repositories/',
    'debug' => 'true',
    'pg_user' => 'postgres',
    'pg_password' => '',
    'pg_host' => 'localhost',
    'pg_database' => 'cmtest',
    'llm_task_timeout_seconds' => 3600
]);

$dev_settings = array_merge($defaults, [
    'docmap_optimize' => [
        'max_doc_size' => 15 * 1024 * 1024,
        'max_pages' => 150,
        'overlapping_pages' => 2,
    ],
    'llm_worker_path' => '/var/www/html/local-scripts/queue-worker.php',
    'bucketname' => '',          // settings.local
    'llm_task_timeout_seconds' => 10800, // LLM task processing timeout in seconds (3 hours)
    'aws_region' => 'us-east-1',
    // baseline-retrieval-endpoint: the Bedrock Knowledge Base the classic-RAG
    // baseline answers from. Empty means "not configured" -- the baseline
    // routes then refuse rather than answering from somewhere else.
    'bedrock_kb_id' => '',
    'bedrock_kb_data_source_id' => '',
    // 'bedrock_kb_region' => '',   // defaults to the instance's Bedrock region
    // Off by default. The signed-in check is authentication, not authorization,
    // and this index is instance-wide: without these two the corpus would be
    // readable by any signed-in user of any workspace.
    'bedrock_kb_enabled' => false,
    'bedrock_kb_workspaces' => [],   // workspace ids permitted to use the routes
    'cm_backend' => '',          // settings.local
    'external_api_url' => '',    // settings.local
    'files_bucket' => '',        // settings.local
    'admins' => [],              // settings.local
    'bucket_urlbase' => '',      // settings.local
    'cm_admin_backend' => '',    // settings.local
    'thumbnail_upload' => '',    // settings.local
    'thumbnails_disabled' => false,
    'sla_service'  => '',        // settings.local
    'rdf4j' => '',               // settings.local
    'debug' => 'true',
    'pg_user' => '',             // settings.local
    'pg_password' => '',         // settings.local
    'pg_host' => '',             // settings.local
    'pg_database' => 'cm'
]);

$private_inst_settings = array_merge($defaults, [
    'llm_worker_path' => '/var/www/html/local-scripts/queue-worker.php',
    'bucketname' => '',          // settings.local
    'llm_task_timeout_seconds' => 10800, // LLM task processing timeout in seconds (3 hours)
    // 'aws_region' => 'eu-central-1',
    // baseline-retrieval-endpoint: the Bedrock Knowledge Base the classic-RAG
    // baseline answers from. Empty means "not configured" -- the baseline
    // routes then refuse rather than answering from somewhere else.
    'bedrock_kb_id' => '',
    'bedrock_kb_data_source_id' => '',
    // 'bedrock_kb_region' => '',   // defaults to the instance's Bedrock region
    // Off by default. The signed-in check is authentication, not authorization,
    // and this index is instance-wide: without these two the corpus would be
    // readable by any signed-in user of any workspace.
    'bedrock_kb_enabled' => false,
    'bedrock_kb_workspaces' => [],   // workspace ids permitted to use the routes
    'cm_backend' => '',          // settings.local
    'external_api_url' => '',    // settings.local
    'files_bucket' => '',        // settings.local
    'admins' => [],              // settings.local
    'bucket_urlbase' => '',      // settings.local
    'cm_admin_backend' => '',    // settings.local
    'thumbnail_upload' => '',    // settings.local
    'thumbnails_disabled' => true,
    'sla_service'  => '',        // settings.local
    'rdf4j' => '',               // settings.local
    'debug' => 'false',
    'pg_user' => '',             // settings.local
    'pg_password' => '',         // settings.local
    'pg_host' => '',             // settings.local
    'pg_database' => 'cm'
]);

// prod deliberately has no pg_* block: settings.local.php supplies all of it.
$prod_settings = array_merge($defaults, [
    'llm_task_timeout_seconds' => 3600, // LLM task processing timeout in seconds (1 hour)
    'bucketname' => '',          // settings.local
    'thumbnails_path' => '',
    'aws_region' => 'eu-central-1',
    // baseline-retrieval-endpoint: the Bedrock Knowledge Base the classic-RAG
    // baseline answers from. Empty means "not configured" -- the baseline
    // routes then refuse rather than answering from somewhere else.
    'bedrock_kb_id' => '',
    'bedrock_kb_data_source_id' => '',
    // 'bedrock_kb_region' => '',   // defaults to the instance's Bedrock region
    // Off by default. The signed-in check is authentication, not authorization,
    // and this index is instance-wide: without these two the corpus would be
    // readable by any signed-in user of any workspace.
    'bedrock_kb_enabled' => false,
    'bedrock_kb_workspaces' => [],   // workspace ids permitted to use the routes
    'cm_backend' => '',          // settings.local
    'admins' => [],              // settings.local
    'bucket_urlbase' => '',      // settings.local
    'cm_admin_backend' => '',    // settings.local
    'thumbnail_upload' => '',    // settings.local
    'thumbnails_disabled' => false,
    'sla_service'  => '',        // settings.local
    'rdf4j' => '',               // settings.local
    'app_base_url' => '',        // settings.local
    'server_scripts' => ''       // settings.local
]);

global $settings;

// Environment selection.
//
// A machine-local settings.local.php decides which environment this server runs
// and supplies the values that must not live in git. It is owned by the machine:
// never committed, and never written or removed by a deployment. It returns
//
//     ['env' => 'dev', 'settings' => ['pg_password' => '...']]
//
// and its values are merged over the committed block, so a setting added to this
// file reaches the server on the next deploy without editing anything there.
//
// With no override present — developer machines — the localhost defaults apply.
// See bm-docs: openspec/changes/automated-deployment-pipeline.

$environments = [
    'localhost'    => $localhost_settings,
    'dev'          => $dev_settings,
    'private_inst' => $private_inst_settings,
    'prod'         => $prod_settings,
];

// TWILL_SETTINGS_LOCAL lets a deployment keep the file outside the document root
// entirely; by default it is linked in beside this file.
$settings_local = getenv('TWILL_SETTINGS_LOCAL') ?: __DIR__ . '/settings.local.php';

if (is_readable($settings_local)) {
    $local = require $settings_local;
    if (!is_array($local) || !isset($environments[$local['env'] ?? ''])) {
        error_log("settings.local.php ($settings_local) is malformed: expected "
            . "['env' => <one of: " . implode(', ', array_keys($environments)) . ">, 'settings' => [...]]");
        http_response_code(500);
        echo 'Server configuration error';
        exit(1); // non-zero so CLI callers (queue worker, deploy script) can detect it
    }
    $settings = array_merge($environments[$local['env']], $local['settings'] ?? []);
} else {
    $settings = $localhost_settings;
}

// S3's SDK reads AWS_ENDPOINT_URL_S3 itself. Direct thumbnail URL reads need
// the same host and port, but retain their original scheme, bucket path,
// query and fragment. A direct BUCKET_URLBASE override below takes precedence.
$s3_endpoint = getenv('AWS_ENDPOINT_URL_S3');
if ($s3_endpoint !== false && $s3_endpoint !== '' && !empty($settings['bucket_urlbase'])) {
    $s3_endpoint_parts = parse_url($s3_endpoint);
    if ($s3_endpoint_parts === false || empty($s3_endpoint_parts['host'])
        || !in_array(strtolower($s3_endpoint_parts['scheme'] ?? ''), ['http', 'https'], true)) {
        error_log('Invalid URL in AWS_ENDPOINT_URL_S3');
        http_response_code(500);
        echo 'Server configuration error';
        exit(1);
    }
    $s3_endpoint_authority = $s3_endpoint_parts['host']
        . (isset($s3_endpoint_parts['port']) ? ':' . $s3_endpoint_parts['port'] : '');
    $settings['bucket_urlbase'] = preg_replace_callback(
        '~^([a-z][a-z0-9+.-]*://(?:[^/?#]*@)?)[^/?#]*~i',
        function ($matches) use ($s3_endpoint_authority) {
            return $matches[1] . $s3_endpoint_authority;
        },
        $settings['bucket_urlbase']
    );
}

// Process environment variables override every existing top-level setting,
// including keys introduced by settings.local.php. Match names without case
// sensitivity; do not use $_SERVER, which can contain request-controlled data.
// Preserve the setting's type: arrays use JSON, booleans accept
// true/false, 1/0, yes/no and on/off, and numeric settings require numbers.
// String settings (including empty strings and "0") are passed through verbatim.
$settings_env = array_change_key_case(getenv(), CASE_LOWER);
foreach ($settings as $settings_key => $settings_value) {
    $settings_env_key = strtolower($settings_key);
    if (!array_key_exists($settings_env_key, $settings_env)) {
        continue;
    }
    $settings_env_value = $settings_env[$settings_env_key];
    $settings_env_valid = true;
    if (is_bool($settings_value)) {
        $settings_env_value = filter_var($settings_env_value, FILTER_VALIDATE_BOOLEAN, FILTER_NULL_ON_FAILURE);
        $settings_env_valid = $settings_env_value !== null;
    } elseif (is_int($settings_value)) {
        $settings_env_value = filter_var($settings_env_value, FILTER_VALIDATE_INT);
        $settings_env_valid = $settings_env_value !== false;
    } elseif (is_float($settings_value)) {
        $settings_env_value = filter_var($settings_env_value, FILTER_VALIDATE_FLOAT);
        $settings_env_valid = $settings_env_value !== false;
    } elseif (is_array($settings_value)) {
        $settings_env_value = json_decode($settings_env_value, true);
        $settings_env_valid = json_last_error() === JSON_ERROR_NONE && is_array($settings_env_value);
    }
    if (!$settings_env_valid) {
        // Log only the name, never a potentially secret configuration value.
        error_log('Invalid environment override for setting ' . $settings_key);
        http_response_code(500);
        echo 'Server configuration error';
        exit(1);
    }
    $settings[$settings_key] = $settings_env_value;
}

?>
