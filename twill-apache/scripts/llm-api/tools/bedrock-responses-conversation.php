<?php

require_once __DIR__ . '/bedrock-responses-stream.php';

/** Request-owned Responses tool cycle, using the existing tool and envelope layer. */
class BedrockResponsesConversation
{
    private $transport;
    private $input;
    private $history = [];
    private $finalText = '';
    private $usage = 0;

    public function __construct(ResponsesTransport $transport, ?BedrockResponsesInput $input = null)
    {
        $this->transport = $transport;
        $this->input = $input ?? new BedrockResponsesInput();
    }

    /** The caller supplies its already-filtered catalog and authenticated context. */
    public function run(array $messages, ?string $systemPrompt, array $tools, array $selection, array $context,
                        ?callable $emit = null, bool $debug = false, ?callable $execute = null, ?callable $trace = null,
                        int $maxTokens = 64000): array
    {
        $emit = $emit ?? static function (array $envelope) {
            echo json_encode($envelope, JSON_UNESCAPED_UNICODE | JSON_INVALID_UTF8_SUBSTITUTE | JSON_PARTIAL_OUTPUT_ON_ERROR) . "\n";
            if (($envelope['toolData']['phase'] ?? null) === 'executing') {
                echo "\n";
            }
            flush();
        };
        $execute = $execute ?? 'executeToolCall';
        $this->usage = 0;
        $this->history = $messages;
        $this->finalText = '';
        try {
            $history = $this->input->messages($messages);
            $reason = $this->turn($history, $systemPrompt, $tools, $selection, $context, $emit, $debug, $execute, $trace, $maxTokens);
        } catch (BedrockResponsesException | InvalidArgumentException $e) {
            $this->record($debug, $trace, $this->finalText);
            $emit(['error' => $e->getMessage()]);
            $reason = 'stream-error';
        }
        return ['reason' => $reason, 'usage' => $this->usage];
    }

    private function turn(array $history, ?string $systemPrompt, array $tools, array $selection, array $context,
                          callable $emit, bool $debug, callable $execute, ?callable $trace, int $maxTokens): string
    {
        $this->history = $history;
        $this->finalText = '';
        $this->record($debug, $trace);
        $payload = $this->input->request($selection, $history, $systemPrompt, $maxTokens, $tools, true);
        $emit(['model' => buildModelEvent($selection['id'])]);
        if ($debug) {
            $diagnostic = $payload;
            $diagnostic['input'] = $this->input->diagnosticInput($history);
            $emit(['debug' => ['responsesApiParams' => $diagnostic]]);
        }
        $emit(['status' => buildStatusEvent('thinking')]);
        $responding = false;
        $handoffPending = false;
        $started = [];
        $stream = new BedrockResponsesStream();
        try {
            $response = $stream->read($this->transport->stream($payload),
                function (array $event) use ($emit, $tools, &$responding, &$handoffPending, &$started) {
                    if ($event['type'] === 'usage') {
                        $tokens = $event['usage']['total_tokens'] ?? 0;
                        if (is_int($tokens) && $tokens > 0) {
                            $this->usage += $tokens;
                        }
                    } elseif (!$handoffPending && $event['type'] === 'text') {
                        if (!$responding) {
                            $emit(['status' => buildStatusEvent('responding')]);
                            $responding = true;
                        }
                        $emit(['data' => $event['text']]);
                        $this->finalText .= $event['text'];
                    } elseif (!$handoffPending && $event['type'] === 'reasoning_summary') {
                        $emit(['reasoning' => ['text' => $event['text']]]);
                    } elseif ($event['type'] === 'tool_started' && $tools !== []) {
                        if ($event['name'] === 'ask_user') {
                            $handoffPending = true;
                        } elseif (!$handoffPending && !isset($started[$event['id']])) {
                            $emit(['status' => buildStatusEvent('tool')]);
                            $emit(['toolData' => buildToolDataEvent($event['id'], $event['name'], 'started')]);
                            $started[$event['id']] = true;
                        }
                    }
                }
            );
        } catch (BedrockResponsesException $e) {
            if ($debug) {
                $this->history = array_merge($history, $stream->outputSoFar());
            }
            throw $e;
        }
        if ($debug) {
            $this->history = array_merge($history, $this->input->replayOutput($response['output']));
            $this->record($debug, $trace);
        }

        $calls = array_values(array_filter($response['output'], static function ($item) {
            return $item['type'] === 'function_call';
        }));
        if ($calls === []) {
            $this->record($debug, $trace, $this->finalText);
            return 'final-text';
        }
        if ($tools === []) {
            throw new BedrockResponsesException('Bedrock Responses requested a tool on a tools-free turn');
        }
        $allowed = array_fill_keys(array_column($tools, 'name'), true);
        $results = [];
        foreach ($calls as $call) {
            $input = null;
            $error = null;
            try {
                if (!isset($allowed[$call['name']])) {
                    $error = 'Tool not implemented';
                } else {
                    $object = json_decode($call['arguments'], false, 512, JSON_THROW_ON_ERROR);
                    if (!$object instanceof stdClass) {
                        $error = 'Tool arguments must be a JSON object';
                    } else {
                        $input = json_decode($call['arguments'], true, 512, JSON_THROW_ON_ERROR);
                    }
                }
            } catch (JsonException $e) {
                $error = 'Tool arguments must be a valid JSON object';
            }
            if ($call['name'] === 'ask_user') {
                $interaction = $error === null ? buildInteractionEvent($call['call_id'], $input) : null;
                $this->record($debug, $trace, $this->finalText);
                if ($interaction === null) {
                    throw new BedrockResponsesException($error ?? 'Invalid ask_user interaction');
                }
                $emit(['interaction' => $interaction]);
                return 'ask-user';
            }
            $emit(['toolData' => buildToolDataEvent($call['call_id'], $call['name'], 'executing', null, $debug ? ['input' => $input] : null)]);
            if ($error !== null) {
                $result = ['contentType' => 'json', 'result' => ['error' => $error], 'context' => $error];
            } else {
                try {
                    $result = $execute($call['call_id'], $call['name'], $input, $context);
                } catch (Throwable $e) {
                    // Tool exceptions may contain backend URLs or user credentials.
                    $result = ['contentType' => 'json', 'result' => ['error' => 'Tool execution failed'], 'context' => 'Tool execution failed'];
                }
                if (!is_array($result)) {
                    $result = ['contentType' => 'json', 'result' => ['error' => 'Invalid tool result'], 'context' => 'Invalid tool result'];
                }
            }
            $results[] = $this->input->toolResult($call['call_id'], $result);
            if ($debug) {
                $this->history[] = $results[count($results) - 1];
                $this->record($debug, $trace);
            }
            $debugFields = null;
            if ($debug) {
                $debugFields = ['resultItemUris' => collectResultItemUris($result['result'] ?? null)];
                $preview = buildSkillPreview($call['name'], $result);
                if ($preview !== null) {
                    $debugFields['skillPreview'] = $preview;
                }
            }
            $emit(['toolData' => buildToolDataEvent($call['call_id'], $call['name'], 'completed', $result['context'] ?? null, $debugFields)]);
            $emit(['data' => " \n\n "]);
        }
        $history = $this->input->continueInput($history, $response['output'], $results);
        return $this->turn($history, $systemPrompt, $tools, $selection, $context, $emit, $debug, $execute, $trace, $maxTokens);
    }

    private function record(bool $debug, ?callable $trace, ?string $finalText = null): void
    {
        if ($debug && $trace !== null) {
            $trace(elideDocumentBytes($this->input->diagnosticInput($this->history)), $finalText);
        }
    }
}
