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

/** Fill only an absent extraction model; explicit caller options remain intact. */
function docmapExtractionOptions(array $options): array
{
    if (!array_key_exists('llm_model', $options)) {
        $options['llm_model'] = docmapModelAlias('document_extraction');
    }
    return $options;
}
