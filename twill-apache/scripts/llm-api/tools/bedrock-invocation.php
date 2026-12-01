<?php

require_once __DIR__ . '/bedrock-model-config.php';
require_once __DIR__ . '/bedrock-responses-transport.php';
require_once __DIR__ . '/bedrock-responses-input.php';

/** Resolve once at the legacy wrapper boundary, then retain it across rounds. */
function resolveBedrockInvocation($model, array $options, ?BedrockModelConfig $config = null): array {
    $config = $config ?? new BedrockModelConfig();
    $thinking = !empty($options['additionalModelRequestFields']['thinking'])
        || ($options['reasoning']['effort'] ?? null) === 'high';
    $selection = $config->explicitId($model, $thinking);
    if ($selection['adapter'] === 'converse') {
        $selection['options'] = $options;
    }
    return $selection;
}

/** Shared synchronous text operation for classification and document-date roles. */
function invokeBedrockText(array $selection, array $messages, ?string $systemPrompt, int $maxTokens,
                           $bedrockClient = null, ?BedrockResponsesTransport $responsesTransport = null, ?float $temperature = null): array {
    if ($selection['adapter'] === 'responses') {
        $input = new BedrockResponsesInput();
        $payload = $input->request($selection, $input->messages($messages), $systemPrompt, $maxTokens);
        $transport = $responsesTransport ?? new BedrockResponsesTransport($selection['region']);
        $result = $transport->create($payload);
        return ['text' => BedrockResponsesTransport::answerText($result), 'usage' => $result['usage'] ?? [], 'stopReason' => null];
    }
    $client = $bedrockClient ?? new Aws\BedrockRuntime\BedrockRuntimeClient(['version' => 'latest', 'region' => $selection['region']]);
    $params = ['modelId' => $selection['id'], 'messages' => $messages, 'inferenceConfig' => ['maxTokens' => $maxTokens]];
    if ($systemPrompt !== null && $systemPrompt !== '') {
        $params['system'] = [['text' => $systemPrompt]];
    }
    if (!empty($selection['options']['additionalModelRequestFields'])) {
        $params['additionalModelRequestFields'] = $selection['options']['additionalModelRequestFields'];
    }
    if ($temperature !== null && empty($selection['options']['omitTemperature'])) {
        $params['inferenceConfig']['temperature'] = $temperature;
    }
    $result = $client->converse($params);
    $text = '';
    foreach ($result['output']['message']['content'] ?? [] as $block) {
        if (isset($block['text']) && is_scalar($block['text'])) {
            $text .= $block['text'];
        }
    }
    return ['text' => $text, 'usage' => $result['usage'] ?? [], 'stopReason' => $result['stopReason'] ?? null];
}
