<?php

/**
 * Shared, deliberately small PHP-side LLM mock.
 *
 * The Python service has its own mock. This file covers only LLM calls made by
 * PHP and the model options PHP forwards to document extraction/compression.
 */

function llmMockEnabled(): bool
{
    $value = getenv('LLM_MOCK');
    if ($value === false) {
        return false;
    }

    $normalized = strtolower(trim((string)$value));
    if (in_array($normalized, ['1', 'true', 'yes', 'on'], true)) {
        return true;
    }
    if (in_array($normalized, ['', '0', 'false', 'no', 'off'], true)) {
        return false;
    }

    throw new RuntimeException('Environment variable LLM_MOCK must be one of: 1, true, yes, on, 0, false, no, off');
}

function llmMockForceOptions(array $options): array
{
    if (!llmMockEnabled()) {
        return $options;
    }

    $options['llm_model'] = 'MOCK';
    $options['llm_mapping_model'] = 'MOCK';
    return $options;
}

function llmMockLastUserText(array $requestData): string
{
    $messages = isset($requestData['messages']) && is_array($requestData['messages'])
        ? $requestData['messages'] : [];

    for ($i = count($messages) - 1; $i >= 0; $i--) {
        $message = $messages[$i];
        if (!is_array($message) || ($message['role'] ?? null) !== 'user') {
            continue;
        }

        $content = $message['content'] ?? '';
        if (is_scalar($content)) {
            return (string)$content;
        }
        if (!is_array($content)) {
            return '';
        }

        $parts = [];
        foreach ($content as $block) {
            if (is_array($block) && isset($block['text']) && is_scalar($block['text'])) {
                $parts[] = (string)$block['text'];
            }
        }
        return implode("\n", $parts);
    }

    return '';
}

function llmMockContainsAny(string $text, array $needles): bool
{
    foreach ($needles as $needle) {
        if (strpos($text, $needle) !== false) {
            return true;
        }
    }
    return false;
}

function llmMockScenario(array $requestData): string
{
    $tools = isset($requestData['toolsToUse']) && is_array($requestData['toolsToUse'])
        ? array_values($requestData['toolsToUse']) : [];
    if ($tools === ['ask_user']) {
        return 'interaction';
    }
    if (!empty($requestData['attachments'])) {
        return 'attachment';
    }

    $text = strtolower(llmMockLastUserText($requestData));
    if (llmMockContainsAny($text, ['zapiš', 'ulož', 'vytvoř', 'přidej', 'save ', 'create ', 'add ', 'log '])) {
        return 'write';
    }
    if (llmMockContainsAny($text, ['compliance', 'audit', 'shod', 'regulat', 'kontrol'])) {
        return 'compliance';
    }
    if (llmMockContainsAny($text, ['rizik', 'risk', 'hrozb'])) {
        return 'risk';
    }
    if (llmMockContainsAny($text, ['úkol', 'task', 'action item', 'termín'])) {
        return 'task';
    }
    if (llmMockContainsAny($text, ['rozhod', 'decision', 'schvál'])) {
        return 'decision';
    }
    if (llmMockContainsAny($text, ['strateg', 'cíl', 'goal', 'objective', 'mission', 'vize'])) {
        return 'strategy';
    }
    return 'general';
}

function llmMockIsCzech(array $requestData): bool
{
    $text = llmMockLastUserText($requestData);
    return preg_match('/[áčďéěíňóřšťúůýž]/iu', $text) === 1
        || llmMockContainsAny(strtolower($text), ['jak ', 'kter', 'prosím', 'ukaž', 'vypiš', 'shrň']);
}

function llmMockResponseText(string $scenario, bool $czech): string
{
    $responses = $czech ? [
        'attachment' => "# Souhrn přílohy (MOCK)\n\nPříloha byla rozpoznána, ale v mock režimu se její obsah neposílá do LLM. Syntetický souhrn: dokument obsahuje podklady k plánování, několik otevřených bodů a doporučení k dalšímu projednání.",
        'write' => "# Návrh zápisu (MOCK)\n\nPožadavek na zápis byl rozpoznán. Mock režim vrací syntetické potvrzení a sám nic neukládá: položka má stav **active**, prioritu **medium** a termín za 14 dní.",
        'compliance' => "# Přehled shody (MOCK)\n\n- Dva požadavky jsou ve shodě.\n- Jeden požadavek je částečně splněn a vyžaduje doložení evidence.\n- Otevřené auditní zjištění má střední závažnost a doporučený termín nápravy do 30 dnů.",
        'risk' => "# Přehled rizik (MOCK)\n\n1. **Provozní kapacita** – vysoký dopad, střední pravděpodobnost.\n2. **Zpoždění klíčového projektu** – střední dopad, vlastník COO.\n3. **Nedokončená regulatorní dokumentace** – vyžaduje kontrolu před příštím jednáním.",
        'task' => "# Otevřené úkoly (MOCK)\n\n- Připravit aktualizovaný rozpočet – vlastník CFO, stav in progress.\n- Doplnit podklady k auditu – termín za 14 dní.\n- Uzavřít akční body z posledního jednání – priorita high.",
        'decision' => "# Rozhodnutí (MOCK)\n\n- Rozpočet dalšího období byl synteticky označen jako schválený.\n- Rozhodnutí o investici zůstává otevřené do doplnění analýzy.\n- Vlastníkem navazujícího kroku je vedení společnosti.",
        'strategy' => "# Strategický kontext (MOCK)\n\nHlavním syntetickým cílem je stabilní růst při zachování provozní odolnosti. Aktuální iniciativy jsou převážně v souladu se strategií; otevřenou otázkou zůstává kapacita a pořadí investic.",
        'general' => "# Mock odpověď\n\nLLM mock je aktivní. Dotaz byl přijat a byla vrácena syntetická odpověď bez kontaktování živého modelu. Pro konkrétnější výstup použijte v dotazu například rizika, úkoly, rozhodnutí, strategii nebo compliance.",
    ] : [
        'attachment' => "# Attachment summary (MOCK)\n\nThe attachment was recognized, but its content is not sent to an LLM in mock mode. Synthetic summary: the document contains planning material, several open items, and recommendations for follow-up.",
        'write' => "# Proposed write (MOCK)\n\nA write request was recognized. Mock mode returns a synthetic confirmation and does not persist anything itself: the item has status **active**, priority **medium**, and a due date in 14 days.",
        'compliance' => "# Compliance overview (MOCK)\n\n- Two requirements are compliant.\n- One requirement is partially compliant and needs supporting evidence.\n- One open audit finding has medium severity and a recommended remediation date within 30 days.",
        'risk' => "# Risk overview (MOCK)\n\n1. **Operational capacity** – high impact, medium likelihood.\n2. **Key project delay** – medium impact, owned by the COO.\n3. **Incomplete regulatory documentation** – requires review before the next meeting.",
        'task' => "# Open tasks (MOCK)\n\n- Prepare the updated budget – owner CFO, status in progress.\n- Complete the audit evidence – due in 14 days.\n- Close action items from the previous meeting – high priority.",
        'decision' => "# Decisions (MOCK)\n\n- The next-period budget is synthetically marked as approved.\n- The investment decision remains open pending additional analysis.\n- Management owns the follow-up action.",
        'strategy' => "# Strategy context (MOCK)\n\nThe primary synthetic objective is stable growth while maintaining operational resilience. Current initiatives are broadly aligned; capacity and investment sequencing remain open questions.",
        'general' => "# Mock response\n\nThe LLM mock is active. The request was accepted and a synthetic response was returned without contacting a live model. For a more specific result, mention risks, tasks, decisions, strategy, or compliance.",
    ];

    return $responses[$scenario] ?? $responses['general'];
}

function llmMockToolAvailable(array $tools, string $name): bool
{
    foreach ($tools as $tool) {
        if (is_array($tool) && ($tool['name'] ?? null) === $name) {
            return true;
        }
    }
    return false;
}

function llmMockResourceLabel(array $item): string
{
    if (isset($item['label']) && is_scalar($item['label'])) {
        return trim((string)$item['label']);
    }
    if (isset($item['labels']) && is_array($item['labels'])) {
        foreach ($item['labels'] as $label) {
            if (is_scalar($label) && trim((string)$label) !== '') {
                return trim((string)$label);
            }
            if (is_array($label) && isset($label['value']) && is_scalar($label['value'])) {
                return trim((string)$label['value']);
            }
        }
    }
    return 'Knowledge base item';
}

function llmMockResourceLinks($toolResult, bool $czech): string
{
    $items = $toolResult['result']['items'] ?? [];
    if (!is_array($items)) {
        return '';
    }

    $links = [];
    foreach ($items as $item) {
        if (!is_array($item) || !isset($item['uri']) || !is_string($item['uri'])
            || strpos($item['uri'], 'http://rknown.com/') !== 0) {
            continue;
        }

        $label = str_replace(['\\', '[', ']'], ['\\\\', '\\[', '\\]'], llmMockResourceLabel($item));
        $type = isset($item['type']) && is_scalar($item['type']) && (string)$item['type'] !== ''
            ? ' — ' . (string)$item['type'] : '';
        $links[] = '- [' . $label . '](' . str_replace(' ', '%20', $item['uri']) . ')' . $type;
        if (count($links) >= 5) {
            break;
        }
    }

    if (empty($links)) {
        return '';
    }

    $heading = $czech ? 'Související položky znalostní báze' : 'Related knowledge base items';
    return "\n\n## $heading\n\n" . implode("\n", $links);
}

function llmMockResultItemUris($toolResult): array
{
    $items = $toolResult['result']['items'] ?? [];
    if (!is_array($items)) {
        return [];
    }

    $uris = [];
    foreach ($items as $item) {
        if (is_array($item) && isset($item['uri']) && is_string($item['uri'])) {
            $uris[$item['uri']] = true;
        }
    }
    return array_keys($uris);
}

function llmMockFindResources(array $requestData, array $toolContext, array $tools, bool $debug)
{
    $query = trim(llmMockLastUserText($requestData));
    if ($query === '' || !llmMockToolAvailable($tools, 'knowledge_base_get_items')) {
        return null;
    }

    $id = 'mock-tool-get-items-1';
    $name = 'knowledge_base_get_items';
    $input = ['itemDescriptions' => $query];

    echo json_encode(['status' => buildStatusEvent('tool')]) . "\n";
    echo json_encode(['toolData' => buildToolDataEvent($id, $name, 'started')]) . "\n";
    $debugFields = $debug ? ['input' => $input] : null;
    echo json_encode(['toolData' => buildToolDataEvent($id, $name, 'executing', null, $debugFields)]) . "\n\n";
    flush();

    try {
        $toolResult = executeToolCall($id, $name, $input, $toolContext);
    } catch (Throwable $e) {
        error_log('PHP LLM mock resource lookup failed: ' . $e->getMessage());
        $toolResult = [
            'context' => 'Resource lookup failed; returning the synthetic response without links.',
            'result' => ['error' => 'Resource lookup failed'],
            'contentType' => 'json',
        ];
    }

    $completedDebugFields = $debug
        ? ['resultItemUris' => llmMockResultItemUris($toolResult)] : null;
    echo json_encode(['toolData' => buildToolDataEvent(
        $id,
        $name,
        'completed',
        $toolResult['context'] ?? null,
        $completedDebugFields
    )]) . "\n";
    flush();

    return $toolResult;
}

function emitMockClaudeTurn(array $requestData, bool $debug = false, array $toolContext = [], array $tools = []): void
{
    $scenario = llmMockScenario($requestData);
    $czech = llmMockIsCzech($requestData);

    header('X-Twill-LLM-Mock: true');
    echo json_encode(['model' => ['id' => 'mock']]) . "\n";

    if ($debug) {
        echo json_encode(['debug' => ['llmMock' => ['enabled' => true, 'scenario' => $scenario]]]) . "\n";
    }

    if ($scenario === 'interaction') {
        $prompt = $czech ? 'Pro jaký typ jednání mám připravit podklady?' : 'Which meeting should I prepare the material for?';
        $options = $czech
            ? ['Představenstvo', 'Výbor pro audit', 'Výbor pro rizika']
            : ['Board of Directors', 'Audit Committee', 'Risk Committee'];
        echo json_encode(['status' => ['state' => 'responding']]) . "\n";
        echo json_encode(['data' => $prompt]) . "\n";
        echo json_encode(['interaction' => [
            'id' => 'mock-interaction-1',
            'selection' => 'single',
            'prompt' => $prompt,
            'options' => array_map(static function ($label) {
                return ['label' => $label, 'value' => $label];
            }, $options),
            'allowFreeText' => true,
        ]]) . "\n";
        flush();
        return;
    }

    $toolResult = llmMockFindResources($requestData, $toolContext, $tools, $debug);
    $responseText = llmMockResponseText($scenario, $czech)
        . llmMockResourceLinks($toolResult, $czech);

    echo json_encode(['status' => ['state' => 'responding']]) . "\n";
    echo json_encode(['data' => $responseText], JSON_UNESCAPED_UNICODE | JSON_UNESCAPED_SLASHES) . "\n";
    flush();
}

function llmMockInferDocumentDate(string $filename, string $bytes, string $format)
{
    $searchText = $filename;
    if (in_array(strtolower($format), ['txt', 'md', 'csv', 'html'], true)) {
        $searchText .= "\n" . substr($bytes, 0, 100000);
    }

    if (preg_match('/\b(19\d{2}|20\d{2})[-_.](\d{2})[-_.](\d{2})\b/', $searchText, $m) === 1
        && checkdate((int)$m[2], (int)$m[3], (int)$m[1])) {
        return $m[1] . '-' . $m[2] . '-' . $m[3];
    }
    if (preg_match('/\b(\d{1,2})[.]\s*(\d{1,2})[.]\s*((?:19|20)\d{2})\b/', $searchText, $m) === 1
        && checkdate((int)$m[2], (int)$m[1], (int)$m[3])) {
        return sprintf('%04d-%02d-%02d', $m[3], $m[2], $m[1]);
    }

    return null;
}
