<?php

require_once __DIR__ . '/bedrock-responses-transport.php';
require_once __DIR__ . '/bedrock-model-config.php';

use GuzzleHttp\ClientInterface;
use Psr\Http\Message\RequestInterface;

final class LiteLlmResponsesTransport extends ResponsesTransport
{
    protected const LABEL = 'LiteLLM Responses';

    private string $url;
    private string $apiKey;

    public function __construct(string $baseUrl, string $apiKey, ?ClientInterface $http = null)
    {
        $baseUrl = trim($baseUrl);
        $url = parse_url($baseUrl);
        if (!filter_var($baseUrl, FILTER_VALIDATE_URL) || !is_array($url)
            || !in_array(strtolower($url['scheme'] ?? ''), ['http', 'https'], true)
            || empty($url['host']) || !preg_match('~/v1/?$~D', $url['path'] ?? '')
            || isset($url['query']) || isset($url['fragment']) || isset($url['user']) || isset($url['pass'])) {
            throw new BedrockModelConfigurationException('Set LITELLM_BASE_URL to the gateway API base ending in /v1');
        }
        $apiKey = trim($apiKey);
        if ($apiKey === '' || preg_match('/[^\x21-\x7E]/', $apiKey)) {
            throw new BedrockModelConfigurationException('Set LITELLM_API_KEY to a valid gateway key');
        }
        parent::__construct($http);
        $this->url = rtrim($baseUrl, '/') . '/responses';
        $this->apiKey = $apiKey;
    }

    protected function endpoint(): string
    {
        return $this->url;
    }

    protected function authenticate(RequestInterface $request): RequestInterface
    {
        return $request->withHeader('Authorization', 'Bearer ' . $this->apiKey);
    }
}
