<?php

require_once __DIR__ . '/../llm-api/tools/bedrock-model-config.php';
require_once __DIR__ . '/../llm-api/tools/llm-mock.php';

/** Select a backend alias without resolving PHP invocation IDs or credentials. */
function docmapModelAlias(string $role): string
{
    if (llmMockEnabled()) {
        return 'MOCK';
    }
    $alias = (new BedrockModelConfig())->roleAlias($role);
    return str_starts_with($alias, 'litellm_') ? $alias : strtoupper($alias);
}

/** settings/default_llm_options.json.php cannot be read or holds no JSON object. */
class DefaultExtractionOptionsException extends RuntimeException
{
}

/**
 * The default extraction options from settings/default_llm_options.json.php,
 * the only copy of them: uploads (ingest_doc.php) and documents the assistant
 * writes (DocumentMapper::uploadAndMapText()) both start from this.
 *
 * @throws DefaultExtractionOptionsException when the file cannot be read or is not a JSON object
 */
function docmapDefaultExtractionOptions(): array
{
    $path = __DIR__ . '/settings/default_llm_options.json.php';
    $raw = @file_get_contents($path);
    $options = $raw !== false ? json_decode($raw, true) : null;
    if (!is_array($options)) {
        if ($raw === false) {
            $reason = 'file_get_contents failed';
        } elseif (json_last_error() !== JSON_ERROR_NONE) {
            $reason = 'invalid JSON: ' . json_last_error_msg();
        } else {
            $reason = 'not a JSON object';
        }
        throw new DefaultExtractionOptionsException("Failed to load default LLM options from $path ($reason)");
    }
    return $options;
}

/** Fill only an absent extraction model; explicit caller options remain intact. */
function docmapExtractionOptions(array $options): array
{
    if (!array_key_exists('llm_model', $options)) {
        $options['llm_model'] = docmapModelAlias('document_extraction');
    }
    return $options;
}
