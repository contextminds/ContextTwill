<?php

use Aws\Credentials\CredentialProvider;
use Aws\Credentials\CredentialsInterface;
use Aws\Signature\SignatureV4;
use GuzzleHttp\Client;
use GuzzleHttp\ClientInterface;
use GuzzleHttp\Exception\GuzzleException;
use GuzzleHttp\Promise\PromiseInterface;
use GuzzleHttp\Psr7\Request;
use Psr\Http\Message\RequestInterface;
use Psr\Http\Message\ResponseInterface;
use Psr\Http\Message\StreamInterface;

class BedrockResponsesException extends RuntimeException
{
}

/** HTTP only; input adaptation, SSE parsing and tool execution live above it. */
abstract class ResponsesTransport
{
    protected const LABEL = 'Responses';

    private $http;

    protected function __construct(?ClientInterface $http)
    {
        $this->http = $http;
    }

    abstract protected function endpoint(): string;

    abstract protected function authenticate(RequestInterface $request): RequestInterface;

    public function create(array $payload): array
    {
        $response = $this->send($payload, false);
        try {
            $result = json_decode((string) $response->getBody(), true, 512, JSON_THROW_ON_ERROR);
        } catch (JsonException $e) {
            throw new BedrockResponsesException(static::LABEL . ' returned invalid JSON');
        }
        if (!is_array($result) || !isset($result['output']) || !is_array($result['output'])) {
            throw new BedrockResponsesException(static::LABEL . ' returned an invalid response');
        }
        if (($result['status'] ?? null) !== 'completed') {
            throw new BedrockResponsesException(
                ($result['status'] ?? null) === 'incomplete'
                    ? static::LABEL . ' did not complete within the requested output or provider limits'
                    : static::LABEL . ' did not complete successfully'
            );
        }
        return $result;
    }

    public function stream(array $payload): StreamInterface
    {
        return $this->send($payload, true)->getBody();
    }

    /** Read only answer text; reasoning and function-call items remain intact. */
    public static function answerText(array $response): string
    {
        $text = '';
        foreach ($response['output'] ?? [] as $item) {
            if (!is_array($item)) {
                throw new BedrockResponsesException(static::LABEL . ' returned an invalid output item');
            }
            if (($item['type'] ?? null) !== 'message') {
                continue;
            }
            if (!isset($item['content']) || !is_array($item['content'])) {
                throw new BedrockResponsesException(static::LABEL . ' returned invalid message content');
            }
            foreach ($item['content'] as $part) {
                if (!is_array($part)) {
                    throw new BedrockResponsesException(static::LABEL . ' returned an invalid content part');
                }
                if (($part['type'] ?? null) === 'output_text' && isset($part['text']) && is_string($part['text'])) {
                    $text .= $part['text'];
                }
            }
        }
        if (trim($text) === '') {
            throw new BedrockResponsesException(static::LABEL . ' returned no usable answer text');
        }
        return $text;
    }

    private function send(array $payload, bool $stream): ResponseInterface
    {
        if (!isset($payload['model']) || !is_string($payload['model']) || trim($payload['model']) === '') {
            throw new InvalidArgumentException(static::LABEL . ' requires a model ID');
        }
        if (!isset($payload['max_output_tokens']) || !is_int($payload['max_output_tokens']) || $payload['max_output_tokens'] < 1) {
            throw new InvalidArgumentException('max_output_tokens must be a positive integer');
        }
        if (array_key_exists('previous_response_id', $payload)) {
            throw new InvalidArgumentException(static::LABEL . ' continuation must replay input history');
        }
        $payload['store'] = false;
        $payload['stream'] = $stream;
        $body = json_encode($payload, JSON_UNESCAPED_UNICODE | JSON_THROW_ON_ERROR);
        $request = new Request('POST',
            $this->endpoint(),
            ['Content-Type' => 'application/json', 'Accept' => $stream ? 'text/event-stream' : 'application/json'],
            $body
        );

        $request = $this->authenticate($request);
        if ($this->http === null) {
            $this->http = new Client();
        }
        try {
            $response = $this->http->send($request, [
                'http_errors' => false,
                'allow_redirects' => false,
                'stream' => $stream,
                'connect_timeout' => 10,
                'read_timeout' => 900,
                'timeout' => 900,
            ]);
        } catch (GuzzleException $e) {
            // Do not expose signed headers, request bodies or transport URLs.
            throw new BedrockResponsesException(static::LABEL . ' transport failed');
        }
        $status = $response->getStatusCode();
        if ($status < 200 || $status >= 300) {
            $this->logHttpFailure($response);
            throw new BedrockResponsesException(static::LABEL . ' request failed (HTTP ' . $status . ')');
        }
        return $response;
    }

    protected function logHttpFailure(ResponseInterface $response): void
    {
        $response->getBody()->close();
    }
}

class BedrockResponsesTransport extends ResponsesTransport
{
    protected const LABEL = 'Bedrock Responses';

    private $region;
    private $credentials;

    public function __construct(string $region, ?ClientInterface $http = null, ?callable $credentials = null)
    {
        if (!preg_match('/^[a-z0-9]+(?:-[a-z0-9]+)+$/', $region)) {
            throw new InvalidArgumentException('Invalid AWS_REGION');
        }
        parent::__construct($http);
        $this->region = $region;
        $this->credentials = $credentials;
    }

    protected function endpoint(): string
    {
        return 'https://bedrock-runtime.' . $this->region . '.amazonaws.com/openai/v1/responses';
    }

    protected function authenticate(RequestInterface $request): RequestInterface
    {
        // The default provider memoizes and refreshes temporary credentials.
        $this->credentials = $this->credentials ?? CredentialProvider::defaultProvider();
        try {
            $credentials = call_user_func($this->credentials);
            if ($credentials instanceof PromiseInterface) {
                $credentials = $credentials->wait();
            }
            if (!$credentials instanceof CredentialsInterface) {
                throw new BedrockResponsesException('AWS credentials are unavailable for Bedrock Responses');
            }
            return (new SignatureV4('bedrock', $this->region))->signRequest($request, $credentials);
        } catch (Throwable $e) {
            // Credential-process errors can contain sensitive provider output.
            throw new BedrockResponsesException('AWS authentication failed for Bedrock Responses');
        }
    }

    /** Log bounded metadata only: provider messages may echo prompts or credentials. */
    protected function logHttpFailure(ResponseInterface $response): void
    {
        $detail = ['httpCode' => $response->getStatusCode()];
        $requestId = $response->getHeaderLine('x-amzn-requestid');
        if (preg_match('/^[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}$/i', $requestId)) {
            $detail['providerRequestId'] = $requestId;
        }
        try {
            $body = \GuzzleHttp\Psr7\Utils::copyToString($response->getBody(), 8193);
            $decoded = strlen($body) <= 8192 ? json_decode($body, true) : null;
            $error = is_array($decoded) ? ($decoded['error'] ?? $decoded) : null;
            if (is_array($error)) {
                foreach (['type', 'code', 'param'] as $field) {
                    $value = $error[$field] ?? null;
                    $pattern = $field === 'param'
                        ? '/^[a-zA-Z_][a-zA-Z0-9_.\[\]]{0,127}$/'
                        : '/^[a-zA-Z_][a-zA-Z0-9_]{0,63}$/';
                    if (is_string($value) && preg_match($pattern, $value)) {
                        $detail[$field] = $value;
                    }
                }
                // Extract protocol vocabulary, never copy the provider's free-form message.
                $message = $error['message'] ?? null;
                if (is_string($message) && preg_match_all('/\b(?:input_text|output_text|refusal|input_file)\b/', $message, $matches)) {
                    $detail['contentTypesMentioned'] = array_values(array_unique($matches[0]));
                }
            }
        } catch (Throwable $e) {
            $detail['detailUnavailable'] = true;
        } finally {
            $response->getBody()->close();
        }
        $message = 'Bedrock Responses HTTP failure: ' . json_encode($detail);
        if (function_exists('logForRequest')) {
            logForRequest($message);
        } else {
            error_log($message);
        }
    }
}
