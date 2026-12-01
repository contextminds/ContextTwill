<?php

use Psr\Http\Message\StreamInterface;

require_once __DIR__ . '/bedrock-responses-transport.php';
require_once __DIR__ . '/bedrock-responses-input.php';

/** SSE framing is independent of HTTP read boundaries and JSON decoding. */
class BedrockSseParser
{
    private $buffer = '';
    private $data = [];
    private $event = null;
    private $id = null;
    private $firstLine = true;

    public function push(string $bytes): array
    {
        $this->buffer .= $bytes;
        $frames = [];
        while (($end = strpos($this->buffer, "\n")) !== false) {
            $line = substr($this->buffer, 0, $end);
            $this->buffer = substr($this->buffer, $end + 1);
            if (substr($line, -1) === "\r") {
                $line = substr($line, 0, -1);
            }
            if ($this->firstLine) {
                $line = preg_replace('/^\xEF\xBB\xBF/', '', $line);
                $this->firstLine = false;
            }
            if ($line === '') {
                if ($this->data !== []) {
                    $frames[] = ['event' => $this->event, 'id' => $this->id, 'data' => implode("\n", $this->data)];
                }
                $this->data = [];
                $this->event = null;
                $this->id = null;
                continue;
            }
            if ($line[0] === ':') {
                continue;
            }
            $colon = strpos($line, ':');
            $field = $colon === false ? $line : substr($line, 0, $colon);
            $value = $colon === false ? '' : substr($line, $colon + 1);
            if (substr($value, 0, 1) === ' ') {
                $value = substr($value, 1);
            }
            if ($field === 'data') {
                $this->data[] = $value;
            } elseif ($field === 'event') {
                $this->event = $value;
            } elseif ($field === 'id' && strpos($value, "\0") === false) {
                $this->id = $value;
            }
        }
        return $frames;
    }

    public function finish(): void
    {
        if ($this->buffer !== '' || $this->data !== []) {
            throw new BedrockResponsesException('Bedrock Responses stream ended inside an SSE frame');
        }
    }
}

/** Emits neutral progress/text events; never executes streamed function calls. */
class BedrockResponsesStream
{
    private $items = [];
    private $text = [];
    private $summaries = [];
    private $arguments = [];
    private $startedCalls = [];
    private $seenSequences = [];
    private $lastSequence = -1;

    public function read(StreamInterface $body, callable $emit): array
    {
        try {
            return $this->consume($this->chunks($body), $emit);
        } finally {
            $body->close();
        }
    }

    /** Partial native state for error diagnostics, never for model continuation. */
    public function outputSoFar(): array
    {
        $items = $this->items;
        foreach ($this->text as $key => $text) {
            list($index, $part) = explode(':', $key);
            $items[$index]['content'][$part] = ['type' => 'output_text', 'text' => $text];
        }
        foreach ($this->summaries as $key => $text) {
            list($index, $part) = explode(':', $key);
            $items[$index]['summary'][$part] = ['type' => 'summary_text', 'text' => $text];
        }
        foreach ($this->arguments as $index => $arguments) {
            $items[$index]['arguments'] = $arguments;
        }
        $fields = [
            'message' => ['type', 'id', 'role', 'content', 'phase', 'status'],
            'function_call' => ['type', 'id', 'call_id', 'name', 'arguments', 'status'],
            'reasoning' => ['type', 'id', 'summary', 'encrypted_content', 'status'],
        ];
        ksort($items, SORT_NUMERIC);
        foreach ($items as &$item) {
            $item = array_intersect_key($item, array_flip($fields[$item['type'] ?? ''] ?? ['id']));
        }
        unset($item);
        return array_values($items);
    }

    public function consume(iterable $chunks, callable $emit): array
    {
        $this->items = $this->text = $this->summaries = $this->arguments = $this->startedCalls = $this->seenSequences = [];
        $this->lastSequence = -1;
        $parser = new BedrockSseParser();
        foreach ($chunks as $chunk) {
            if (!is_string($chunk)) {
                throw new BedrockResponsesException('Bedrock Responses returned an invalid stream chunk');
            }
            foreach ($parser->push($chunk) as $frame) {
                $response = $this->event($frame, $emit);
                if ($response !== null) {
                    return $response;
                }
            }
        }
        $parser->finish();
        throw new BedrockResponsesException('Bedrock Responses stream ended without successful completion');
    }

    private function chunks(StreamInterface $body): iterable
    {
        while (!$body->eof()) {
            try {
                $bytes = $body->read(8192);
            } catch (RuntimeException $e) {
                throw new BedrockResponsesException('Bedrock Responses stream read failed');
            }
            if ($bytes === '' && !$body->eof()) {
                throw new BedrockResponsesException('Bedrock Responses stream stopped before completion');
            }
            yield $bytes;
        }
    }

    private function event(array $frame, callable $emit): ?array
    {
        if ($frame['data'] === '[DONE]') {
            throw new BedrockResponsesException('Bedrock Responses stream ended without successful completion');
        }
        try {
            $event = json_decode($frame['data'], true, 512, JSON_THROW_ON_ERROR);
        } catch (JsonException $e) {
            throw new BedrockResponsesException('Bedrock Responses returned invalid SSE JSON');
        }
        if (!is_array($event) || !is_string($event['type'] ?? null)) {
            throw new BedrockResponsesException('Bedrock Responses returned an invalid SSE event');
        }
        $type = $event['type'];
        if ($frame['event'] !== null && $frame['event'] !== '' && $frame['event'] !== 'message' && $frame['event'] !== $type) {
            throw new BedrockResponsesException('Bedrock Responses SSE event type does not match its payload');
        }
        // Event IDs can repeat; the provider's sequence number identifies a delivery.
        if (isset($event['sequence_number'])) {
            $sequence = $event['sequence_number'];
            if (!is_int($sequence) || $sequence < 0) {
                throw new BedrockResponsesException('Invalid Responses event sequence');
            }
            $hash = hash('sha256', $frame['data']);
            if (isset($this->seenSequences[$sequence])) {
                if ($this->seenSequences[$sequence] !== $hash) {
                    throw new BedrockResponsesException('Conflicting Responses event sequence');
                }
                return null;
            }
            if ($sequence < $this->lastSequence) {
                throw new BedrockResponsesException('Responses events arrived out of order');
            }
            $this->seenSequences[$sequence] = $hash;
            $this->lastSequence = $sequence;
        }
        if ($type === 'error' || $type === 'response.failed') {
            throw new BedrockResponsesException('Bedrock Responses did not complete successfully');
        }
        if ($type === 'response.incomplete') {
            throw new BedrockResponsesException('Bedrock Responses did not complete within the requested output or provider limits');
        }
        if ($type === 'response.created' || $type === 'response.in_progress') {
            $emit(['type' => 'progress', 'state' => 'thinking']);
        } elseif ($type === 'response.output_item.added' || $type === 'response.output_item.done') {
            $index = $this->index($event, 'output_index');
            $this->item($index, $event['item'] ?? null, $type === 'response.output_item.done', $emit);
        } elseif ($type === 'response.output_text.delta' || $type === 'response.output_text.done') {
            $index = $this->bindItem($event, 'message');
            $part = $this->index($event, 'content_index');
            $done = $type === 'response.output_text.done';
            $this->fragment($this->text, $index . ':' . $part, $event[$done ? 'text' : 'delta'] ?? null, $done, 'text', $emit);
        } elseif ($type === 'response.reasoning_summary_text.delta' || $type === 'response.reasoning_summary_text.done') {
            $index = $this->bindItem($event, 'reasoning');
            $part = $this->index($event, 'summary_index');
            $done = $type === 'response.reasoning_summary_text.done';
            $this->fragment($this->summaries, $index . ':' . $part, $event[$done ? 'text' : 'delta'] ?? null, $done, 'reasoning_summary', $emit);
        } elseif ($type === 'response.function_call_arguments.delta' || $type === 'response.function_call_arguments.done') {
            $index = $this->bindItem($event, 'function_call');
            $done = $type === 'response.function_call_arguments.done';
            $this->fragment($this->arguments, (string) $index, $event[$done ? 'arguments' : 'delta'] ?? null, $done, null, $emit);
        } elseif ($type === 'response.completed') {
            return $this->complete($event['response'] ?? null, $emit);
        }
        // Content-part notifications and hidden reasoning deltas are not public text.
        return null;
    }

    private function complete($response, callable $emit): array
    {
        if (!is_array($response) || ($response['status'] ?? null) !== 'completed'
                || !is_array($response['output'] ?? null) || $response['output'] === []
                || array_keys($response['output']) !== range(0, count($response['output']) - 1)) {
            throw new BedrockResponsesException('Bedrock Responses returned an invalid completion');
        }
        // Final snapshots carry replay state that may not have appeared in deltas.
        $this->requireFinalParts($this->text, $response['output'], 'content', 'output_text');
        $this->requireFinalParts($this->summaries, $response['output'], 'summary', 'summary_text');
        foreach ($response['output'] as $index => $item) {
            $this->item($index, $item, true, $emit);
        }
        foreach (array_keys($this->items) as $index) {
            if (!array_key_exists($index, $response['output'])) {
                throw new BedrockResponsesException('Responses completion omitted a streamed item');
            }
        }
        try {
            (new BedrockResponsesInput())->replayOutput($response['output']);
        } catch (InvalidArgumentException $e) {
            throw new BedrockResponsesException('Bedrock Responses returned invalid replay state');
        }
        $callIds = [];
        foreach ($response['output'] as $item) {
            if ($item['type'] === 'function_call') {
                if (isset($callIds[$item['call_id']])) {
                    throw new BedrockResponsesException('Duplicate Responses tool call ID');
                }
                $callIds[$item['call_id']] = true;
            }
        }
        if ($callIds === []) {
            BedrockResponsesTransport::answerText($response);
        }
        if (isset($response['usage'])) {
            if (!is_array($response['usage'])) {
                throw new BedrockResponsesException('Bedrock Responses returned invalid usage');
            }
            $emit(['type' => 'usage', 'usage' => $response['usage']]);
        }
        return $response;
    }

    private function item(int $index, $item, bool $done, callable $emit): void
    {
        if (!is_array($item) || !is_string($item['id'] ?? null) || $item['id'] === ''
                || !in_array($item['type'] ?? null, ['message', 'reasoning', 'function_call'], true)) {
            throw new BedrockResponsesException('Bedrock Responses returned an invalid output item');
        }
        if ($done && isset($item['status']) && $item['status'] !== 'completed') {
            throw new BedrockResponsesException('Responses output item did not complete');
        }
        $this->bindItem(['output_index' => $index, 'item_id' => $item['id']], $item['type']);
        $known = $this->items[$index];
        foreach (['type', 'call_id', 'name'] as $field) {
            if (isset($known[$field], $item[$field]) && $known[$field] !== $item[$field]) {
                throw new BedrockResponsesException('Responses item identity changed during streaming');
            }
        }
        $this->items[$index] = array_merge($known, $item);
        if ($item['type'] === 'function_call') {
            if (!is_string($item['call_id'] ?? null) || $item['call_id'] === '' || !is_string($item['name'] ?? null) || $item['name'] === '') {
                throw new BedrockResponsesException('Bedrock Responses returned an invalid function call');
            }
            if (!isset($this->startedCalls[$index])) {
                $emit(['type' => 'tool_started', 'id' => $item['call_id'], 'name' => $item['name']]);
                $this->startedCalls[$index] = true;
            }
            if ($done) {
                $this->fragment($this->arguments, (string) $index, $item['arguments'] ?? null, true, null, $emit);
            }
        } elseif ($item['type'] === 'message' && $done) {
            if (!is_array($item['content'] ?? null)) {
                throw new BedrockResponsesException('Bedrock Responses returned invalid message content');
            }
            foreach ($item['content'] as $partIndex => $part) {
                if (!is_array($part)) {
                    throw new BedrockResponsesException('Bedrock Responses returned an invalid content part');
                }
                if (($part['type'] ?? null) === 'output_text') {
                    $this->fragment($this->text, $index . ':' . $partIndex, $part['text'] ?? null, true, 'text', $emit);
                }
            }
        } elseif ($item['type'] === 'reasoning' && $done) {
            if (!is_array($item['summary'] ?? [])) {
                throw new BedrockResponsesException('Bedrock Responses returned an invalid reasoning summary');
            }
            foreach ($item['summary'] ?? [] as $partIndex => $part) {
                if (!is_array($part)) {
                    throw new BedrockResponsesException('Bedrock Responses returned an invalid reasoning summary part');
                }
                if (($part['type'] ?? null) === 'summary_text') {
                    $this->fragment($this->summaries, $index . ':' . $partIndex, $part['text'] ?? null, true, 'reasoning_summary', $emit);
                }
            }
        }
    }

    private function bindItem(array $event, ?string $expectedType = null): int
    {
        $index = $this->index($event, 'output_index');
        $id = $event['item_id'] ?? null;
        if (!is_string($id) || $id === '' || (isset($this->items[$index]['id']) && $this->items[$index]['id'] !== $id)) {
            throw new BedrockResponsesException('Responses event has an invalid output item ID');
        }
        foreach ($this->items as $otherIndex => $item) {
            if ($otherIndex !== $index && $item['id'] === $id) {
                throw new BedrockResponsesException('Responses item ID has conflicting output indexes');
            }
        }
        $this->items[$index]['id'] = $id;
        if ($expectedType !== null) {
            if (isset($this->items[$index]['type']) && $this->items[$index]['type'] !== $expectedType) {
                throw new BedrockResponsesException('Responses event has a conflicting output item type');
            }
            $this->items[$index]['type'] = $expectedType;
        }
        return $index;
    }

    private function requireFinalParts(array $fragments, array $output, string $field, string $type): void
    {
        foreach ($fragments as $key => $text) {
            list($index, $part) = explode(':', $key);
            if (($output[$index][$field][$part]['type'] ?? null) !== $type) {
                throw new BedrockResponsesException('Responses completion omitted streamed content');
            }
        }
    }

    private function fragment(array &$buffer, string $key, $value, bool $done, ?string $type, callable $emit): void
    {
        if (!is_string($value)) {
            throw new BedrockResponsesException('Bedrock Responses returned an invalid text fragment');
        }
        $before = $buffer[$key] ?? '';
        if ($done) {
            if (substr($value, 0, strlen($before)) !== $before) {
                throw new BedrockResponsesException('Responses final content conflicts with streamed fragments');
            }
            $delta = substr($value, strlen($before));
            $buffer[$key] = $value;
        } else {
            $delta = $value;
            $buffer[$key] = $before . $value;
        }
        if ($type !== null && $delta !== '') {
            $emit(['type' => $type, 'text' => $delta]);
        }
    }

    private function index(array $event, string $key): int
    {
        if (!isset($event[$key]) || !is_int($event[$key]) || $event[$key] < 0) {
            throw new BedrockResponsesException('Bedrock Responses returned an invalid event index');
        }
        return $event[$key];
    }
}
