<?php

use Psr\Http\Message\StreamInterface;

/** Per-request adaptation of existing Bedrock messages and shared tool results. */
class BedrockResponsesInput
{
    const DOCUMENT_FORMATS = ['pdf', 'txt', 'md', 'csv', 'html'];
    private $materializedStreams;
    private $textDocumentLocations = [];

    public function __construct()
    {
        $this->materializedStreams = new SplObjectStorage();
    }

    public function messages(array $messages): array
    {
        $input = [];
        foreach ($messages as $message) {
            if (!is_array($message) || !in_array($message['role'] ?? null, ['user', 'assistant'], true)) {
                throw new InvalidArgumentException('Unsupported GPT message role');
            }
            $content = $message['content'] ?? null;
            if (is_string($content)) {
                $content = [['text' => $content]];
            }
            if (!is_array($content) || !self::isList($content) || $content === []) {
                throw new InvalidArgumentException('GPT message content must be text or a non-empty block list');
            }
            $parts = [];
            foreach ($content as $block) {
                if (!is_array($block) || count($block) !== 1) {
                    throw new InvalidArgumentException('Unsupported GPT message content block');
                }
                if (isset($block['text']) && is_string($block['text'])) {
                    $parts[] = ['type' => $message['role'] === 'assistant' ? 'output_text' : 'input_text',
                        'text' => $block['text']];
                } elseif (isset($block['document']) && is_array($block['document']) && $message['role'] === 'user') {
                    $parts[] = $this->document($block['document']);
                    $this->rememberTextDocument('message:' . count($input) . ':' . (count($parts) - 1), $block['document']);
                } else {
                    throw new InvalidArgumentException('Unsupported GPT message content block');
                }
            }
            $input[] = ['role' => $message['role'], 'content' => $parts];
        }
        return $input;
    }

    public function toolResult(string $callId, array $result): array
    {
        if ($callId === '') {
            throw new InvalidArgumentException('A tool call ID is required');
        }
        try {
            $blocks = $result['content'] ?? [[$result['contentType'] ?? 'json' => $result['result'] ?? null]];
            if (!is_array($blocks) || !self::isList($blocks) || $blocks === []) {
                throw new InvalidArgumentException('Tool result must contain a non-empty block list');
            }
            $parts = [];
            $hasDocument = false;
            foreach ($blocks as $block) {
                if (!is_array($block) || count($block) !== 1) {
                    throw new InvalidArgumentException('Unsupported GPT tool result content');
                }
                if (isset($block['document']) && is_array($block['document'])) {
                    $parts[] = $this->document($block['document']);
                    $this->rememberTextDocument('tool:' . $callId . ':' . (count($parts) - 1), $block['document']);
                    $hasDocument = true;
                } elseif (isset($block['text']) && is_string($block['text'])) {
                    $parts[] = ['type' => 'input_text', 'text' => $block['text']];
                } elseif (array_key_exists('json', $block)) {
                    $parts[] = ['type' => 'input_text', 'text' => self::encode($block['json'])];
                } else {
                    throw new InvalidArgumentException('Unsupported GPT tool result content');
                }
            }
            $output = count($parts) === 1 && !$hasDocument ? $parts[0]['text'] : $parts;
        } catch (InvalidArgumentException $e) {
            $output = self::encode(['error' => $e->getMessage()]);
        }
        return ['type' => 'function_call_output', 'call_id' => $callId, 'output' => $output];
    }

    public function request(array $selection, array $input, ?string $systemPrompt, int $maxTokens, array $tools = [], bool $summaries = false): array
    {
        $family = $selection['family'] ?? null;
        if (!isset($selection['id']) || !in_array($family, ['openai', 'litellm'], true)) {
            throw new InvalidArgumentException('A resolved Responses model selection is required');
        }
        if ($maxTokens < 1) {
            throw new InvalidArgumentException('max_output_tokens must be positive');
        }
        $payload = [
            'model' => $selection['id'], 'input' => $input,
            'max_output_tokens' => $maxTokens, 'store' => false,
        ];
        $reasoning = $selection['options']['reasoning'] ?? [];
        if (!isset($reasoning['effort'])) {
            throw new InvalidArgumentException('A resolved Responses reasoning effort is required');
        }
        if ($family === 'openai') {
            if ($summaries) {
                $reasoning['summary'] = 'auto';
            }
            $payload['include'] = ['reasoning.encrypted_content'];
        }
        $payload['reasoning'] = $reasoning;
        if ($systemPrompt !== null && $systemPrompt !== '') {
            $payload['instructions'] = $systemPrompt;
        }
        if ($tools !== []) {
            $payload['tools'] = [];
            foreach ($tools as $tool) {
                if (!is_array($tool) || !isset($tool['name'], $tool['input_schema'])
                        || !is_string($tool['name']) || !is_array($tool['input_schema'])) {
                    throw new InvalidArgumentException('Invalid GPT tool definition');
                }
                $schema = $tool['input_schema'];
                if (isset($schema['properties']) && $schema['properties'] === []) {
                    $schema['properties'] = new stdClass();
                }
                $payload['tools'][] = [
                    'type' => 'function', 'name' => $tool['name'],
                    'description' => $tool['description'] ?? '',
                    'parameters' => $schema, 'strict' => false,
                ];
            }
            $payload['parallel_tool_calls'] = false;
        }
        return $payload;
    }

    /** Keep only replayable fields, including opaque state and assistant phase. */
    public function replayOutput(array $output): array
    {
        $fields = [
            'reasoning' => ['type', 'id', 'summary', 'encrypted_content', 'status'],
            'function_call' => ['type', 'id', 'name', 'call_id', 'arguments', 'status'],
            'message' => ['type', 'id', 'role', 'content', 'status', 'phase'],
        ];
        $replay = [];
        foreach ($output as $item) {
            $type = is_array($item) ? ($item['type'] ?? null) : null;
            if (!is_string($type) || !isset($fields[$type])) {
                throw new InvalidArgumentException('Unsupported Responses output item for replay');
            }
            if ($type === 'function_call' && (!isset($item['call_id'], $item['name'], $item['arguments'])
                    || !is_string($item['call_id']) || $item['call_id'] === '' || !is_string($item['arguments']) || !is_string($item['name']))) {
                throw new InvalidArgumentException('Invalid function call for replay');
            }
            if ($type === 'message' && (($item['role'] ?? null) !== 'assistant' || !is_array($item['content'] ?? null))) {
                throw new InvalidArgumentException('Invalid assistant message for replay');
            }
            $replay[] = array_intersect_key($item, array_flip($fields[$type]));
        }
        return $replay;
    }

    public function continueInput(array $history, array $output, array $results): array
    {
        $replay = $this->replayOutput($output);
        $calls = [];
        foreach ($replay as $item) {
            if ($item['type'] !== 'function_call') {
                continue;
            }
            if ($item['name'] === 'ask_user') {
                throw new InvalidArgumentException('ask_user ends the turn without model continuation');
            }
            if (isset($calls[$item['call_id']])) {
                throw new InvalidArgumentException('Duplicate Responses tool call ID');
            }
            $calls[$item['call_id']] = false;
        }
        foreach ($results as $result) {
            $id = is_array($result) ? ($result['call_id'] ?? null) : null;
            if (($result['type'] ?? null) !== 'function_call_output' || !is_string($id)
                    || !array_key_exists($id, $calls) || $calls[$id] || !array_key_exists('output', $result)) {
                throw new InvalidArgumentException('Tool output must match a unique completed call');
            }
            $calls[$id] = true;
        }
        if (in_array(false, $calls, true)) {
            throw new InvalidArgumentException('A completed tool call has no output');
        }
        return array_merge($history, $replay, $results);
    }

    /** Diagnostics are a copy; file and encrypted state remain untouched for replay. */
    public function diagnosticInput(array $input): array
    {
        foreach ($input as $index => &$item) {
            if (($item['type'] ?? null) === 'reasoning' && isset($item['encrypted_content'])) {
                $item['encrypted_content'] = ['_elided' => 'encrypted reasoning'];
            }
            $isTool = ($item['type'] ?? null) === 'function_call_output';
            $key = $isTool ? 'output' : 'content';
            if (!is_array($item[$key] ?? null)) {
                continue;
            }
            foreach ($item[$key] as $partIndex => &$part) {
                if (($part['type'] ?? null) === 'input_file') {
                    $part['file_data'] = ['_elided' => 'document bytes', 'name' => $part['filename'] ?? 'document.pdf', 'format' => 'pdf'];
                }
                $location = $isTool ? 'tool:' . $item['call_id'] . ':' . $partIndex : 'message:' . $index . ':' . $partIndex;
                if (isset($this->textDocumentLocations[$location]) && ($part['type'] ?? null) === 'input_text') {
                    $part['text'] = ['_elided' => 'document bytes'] + $this->textDocumentLocations[$location];
                }
            }
            unset($part);
        }
        unset($item);
        return $input;
    }

    private function document(array $document): array
    {
        $format = strtolower((string) ($document['format'] ?? ''));
        if (!in_array($format, self::DOCUMENT_FORMATS, true)) {
            throw new InvalidArgumentException('Document format is unsupported by the GPT adapter');
        }
        if (!isset($document['source']) || !is_array($document['source']) || !array_key_exists('bytes', $document['source'])) {
            throw new InvalidArgumentException('GPT documents require source bytes');
        }
        $bytes = $this->documentBytes($document['source']['bytes']);
        if ($bytes === '') {
            throw new InvalidArgumentException('GPT document is empty');
        }
        if ($format === 'pdf') {
            return ['type' => 'input_file', 'filename' => 'document.pdf', 'file_data' => 'data:application/pdf;base64,' . base64_encode($bytes)];
        }
        if (preg_match('//u', $bytes) !== 1) {
            throw new InvalidArgumentException('GPT text documents require valid UTF-8');
        }
        return ['type' => 'input_text', 'text' => $bytes];
    }

    private function documentBytes($source): string
    {
        if (is_string($source)) {
            return $source;
        }
        if (!$source instanceof StreamInterface || !$source->isReadable()) {
            throw new InvalidArgumentException('GPT document bytes must be a string or readable stream');
        }
        if ($this->materializedStreams->contains($source)) {
            return $this->materializedStreams[$source];
        }
        try {
            if ($source->isSeekable()) {
                $position = $source->tell();
                try {
                    $source->rewind();
                    return $source->getContents();
                } finally {
                    $source->seek($position);
                }
            }
            // A single-use stream is materialized once and retained for this request.
            if ($source->tell() !== 0) {
                throw new InvalidArgumentException('GPT document stream has already been consumed');
            }
            $bytes = $source->getContents();
            $this->materializedStreams[$source] = $bytes;
            return $bytes;
        } catch (RuntimeException $e) {
            throw new InvalidArgumentException('Unable to read GPT document bytes');
        }
    }

    private function rememberTextDocument(string $location, array $document): void
    {
        $format = strtolower((string) ($document['format'] ?? ''));
        if ($format !== 'pdf') {
            $this->textDocumentLocations[$location] = ['name' => 'document.' . $format, 'format' => $format];
        }
    }

    private static function encode($value): string
    {
        try {
            return json_encode($value, JSON_UNESCAPED_UNICODE | JSON_THROW_ON_ERROR);
        } catch (JsonException $e) {
            throw new InvalidArgumentException('Tool result could not be encoded for GPT');
        }
    }

    private static function isList(array $value): bool
    {
        return $value === [] || array_keys($value) === range(0, count($value) - 1);
    }
}
