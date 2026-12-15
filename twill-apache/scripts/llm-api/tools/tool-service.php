<?php
/**
 * Shared knowledge-base tool layer.
 *
 * Include-only file (no headers, no side effects). Holds the tool catalog
 * (tool-defs.template.json expanded per workspace by ToolDefsBuilder) and
 * the tool implementations, shared by two front doors:
 * - aws-claude-tools.php: the Bedrock streaming chat endpoint calls
 *   executeToolCall() directly, in-process.
 * - mcp.php: the MCP endpoint exposes the same tools over JSON-RPC
 *   (initialize / tools/list / tools/call).
 *
 * executeToolCall() takes an explicit $context instead of globals:
 *   ['sla' => CMSLAClient or compatible (getBackendClient/getUserToken),
 *    'workspace' => raw workspace id or null (null => 'user' scope),
 *    'settings' => settings array]
 */

require_once __DIR__ . '/../../vendor/autoload.php';
require_once __DIR__ . '/../../s3_client.php';
require_once __DIR__ . '/../../docmap-api/document_mapper.php';
require_once __DIR__ . '/../../workspace_customization.php';
require_once __DIR__ . '/skill_catalog.php';
require_once __DIR__ . '/tool_defs_builder.php';
require_once __DIR__ . '/kb-item-view.php';

/**
 * Batch cap for knowledge_base_get_item_details, mirrored by the tool's
 * maxItems in tool-defs.template.json — keep the two in step.
 */
define('KB_ITEM_DETAILS_MAX_URIS', 100);

/**
 * Overview sizes: the largest `limit`; the default `limit`, which is also the most items a result
 * may carry in the compact view (more are lean: kbLeanItemView()); and the per-type listing limit
 * that makes `open` a real count. The tool's `limit` maximum/default in tool-defs.template.json
 * mirror the first two.
 */
define('KB_OVERVIEW_MAX_ITEMS', 500);
// Keep at most CM_Backend::RESOURCES_BATCH_MAX: a compact result is described, with its
// neighbourhood, in one describe batch and one related-resources call.
define('KB_OVERVIEW_COMPACT_MAX_ITEMS', 100);
define('KB_OVERVIEW_LISTING_LIMIT', 1000);
/** knowledge_base_get_items: backend hits per call and the matched-text excerpt length. */
define('KB_GET_ITEMS_LIMIT', 40);
define('KB_MATCHED_TEXT_MAX', 160);

/**
 * View options derived from the workspace model: which status groups are booleans, and which one is the
 * importance flag. The importance tier exists only when the importance-role property is boolean-typed;
 * an enum importance property (e.g. priority) stays a verbatim property and orders nothing.
 */
function kbViewOptionsFor($customization) {
    $booleans = $customization->booleanPropertyIds();
    $importance = $customization->importancePropertyId();
    if ($importance === null || !in_array($importance, $booleans, true)) {
        $importance = null;
    }
    return ['booleanGroups' => $booleans, 'importanceGroup' => $importance];
}

/**
 * Error payload for a failed backend call, from getLastError(). A transport failure (httpCode 0)
 * carries the backend's internal address in its message, so that stays in the log only.
 */
function kbBackendFailure($backend, $error) {
    $last = $backend->getLastError();
    $message = is_array($last) ? (string) $last['message'] : 'no backend error recorded';
    error_log('executeToolCall: ' . $error . ': ' . substr($message, 0, 500));
    $httpCode = is_array($last) ? $last['httpCode'] : null;
    return [
        'error' => $error,
        'detail' => [
            'httpCode' => $httpCode,
            'message' => $httpCode === 0 ? 'Backend request failed before receiving a response' : substr($message, 0, 500)
        ]
    ];
}

/**
 * One-sentence warning for the result envelope when describeWithRelated() could not fetch the
 * neighbours of some or all of the returned items (its relatedUnavailable list), so the model does
 * not read a missing `related` as "no neighbours". Null when every neighbourhood was fetched.
 */
function kbRelatedUnavailableWarning($fetched, $returned) {
    $unavailable = is_array($fetched) ? count($fetched['relatedUnavailable'] ?? []) : 0;
    if ($unavailable === 0) {
        return null;
    }
    return 'Related items unavailable for ' . $unavailable . ' of ' . $returned . ' items (the related-resources fetch failed): a missing related list there does not mean the item has no neighbours.';
}

/**
 * Per-workspace tool catalog: tool-defs.template.json expanded with the
 * workspace's customization. Null falls back to the bundled board defaults,
 * so callers without workspace context keep today's behavior.
 */
function loadToolDefinitions($customization = null) {
    $c = $customization instanceof WorkspaceCustomization
        ? $customization : WorkspaceCustomization::defaults();
    return ToolDefsBuilder::build($c);
}

function normalizeName($name) {
    // Normalize the name to ensure it is a valid S3 key
    $normalized = preg_replace('/[^a-zA-Z0-9]/', '-', $name);
    $normalized = trim($normalized, '-');
    return $normalized ? $normalized : 'document';
}

/**
 * One Bedrock toolResult content block for an internal {result, contentType}.
 *
 * Bedrock types the block's `json` member as a Document ("Type: JSON value") but
 * accepts only a top-level JSON *object* there. A list, an empty array, a scalar
 * or null all come back as "The format of the value at
 * messages.N.content.0.toolResult.content.0.json is invalid. Provide a json
 * object for the field and try again", which kills the turn. The AWS SDK
 * forwards document shapes verbatim, so this is the last place able to enforce
 * it — tools should still name their own payload (see
 * knowledge_base_get_item_details); this is the backstop that keeps a
 * non-object from ever reaching the wire. The other members carry no such
 * constraint: `text` (activate_skill's markdown body) and `document` pass
 * through untouched.
 */
function buildToolResultContent($tool_result) {
    if (isset($tool_result['content']) && is_array($tool_result['content'])) {
        return $tool_result['content'];
    }

    $contentKey = isset($tool_result['contentType']) ? $tool_result['contentType'] : 'json';
    $value = $tool_result['result'] ?? null;

    if ($contentKey === 'json' && !is_object($value)
            && (!is_array($value) || array_is_list($value))) {
        $value = ['result' => $value];
    }

    return [[ $contentKey => $value ]];
}

/**
 * Inner payload for a {"status": …} stream line.
 * state ∈ "thinking" | "tool" | "responding".
 */
function buildStatusEvent($state) {
    return ['state' => $state];
}

/**
 * Inner payload for a {"model": …} stream line: the Bedrock model id serving the
 * turn. Diagnostics only — meant to be read by a human in the browser dev tools,
 * not rendered; clients ignore the envelope.
 */
function buildModelEvent($model) {
    return ['id' => (string) $model];
}

/**
 * Inner payload for a {"toolData": …} stream line.
 * phase ∈ "started" | "executing" | "completed". $context is attached only when
 * provided (the completed phase), and may be a string or an array.
 *
 * $debugFields: additive keys emitted only on debug-enabled turns (the
 * assistant-turn-trace contract): `input` on the executing line, `resultItemUris`
 * on the completed line. Never passed on non-debug turns, so the non-debug stream
 * stays byte-identical. Reserved keys (id/name/phase/context) cannot be overridden.
 */
function buildToolDataEvent($id, $name, $phase, $context = null, $debugFields = null) {
    $event = ['id' => $id, 'name' => $name, 'phase' => $phase];
    if ($context !== null) {
        $event['context'] = $context;
    }
    if (is_array($debugFields)) {
        foreach ($debugFields as $key => $value) {
            if (!array_key_exists($key, $event)) {
                $event[$key] = $value;
            }
        }
    }
    return $event;
}

/**
 * Collect knowledge-base item URIs from a tool result payload for the
 * assistant-turn-trace debug output: every string value under a `uri` key,
 * at any depth, document order, deduplicated. Only arrays are descended —
 * objects (e.g. the PSR-7 stream in document results) are skipped, so the
 * value is always json_encode-safe.
 */
function collectResultItemUris($value) {
    $uris = [];
    $walk = function ($node) use (&$walk, &$uris) {
        if (!is_array($node)) {
            return;
        }
        foreach ($node as $key => $child) {
            if ($key === 'uri' && is_string($child) && $child !== '') {
                $uris[] = $child;
            } else {
                $walk($child);
            }
        }
    };
    $walk($value);
    return array_values(array_unique($uris));
}

/**
 * assistant-turn-trace: replace raw file bytes in a conversation structure with a
 * typed placeholder, so a debug conversation record can be logged without dumping
 * attachment payloads into the server log.
 *
 * Converse documents, native Responses files and encrypted reasoning are
 * elided. JSON/text tool results and skills remain complete. Text-file provenance
 * is handled by the per-request Responses input adapter before this projection.
 *
 * The byte payload is a PSR-7 stream being served to Bedrock: this function
 * REPLACES the value and never reads it, so eliding cannot damage the request.
 */
function elideDocumentBytes($value) {
    if (!is_array($value)) {
        return $value;
    }
    if (($value['type'] ?? null) === 'input_file' && array_key_exists('file_data', $value)) {
        $value['file_data'] = ['_elided' => 'document bytes', 'name' => $value['filename'] ?? null, 'format' => 'pdf'];
    }
    if (($value['type'] ?? null) === 'reasoning' && array_key_exists('encrypted_content', $value)) {
        $value['encrypted_content'] = ['_elided' => 'encrypted reasoning'];
    }

    $out = [];
    foreach ($value as $key => $child) {
        if ($key === 'json') {
            // Structured tool data is not provider conversation metadata.
            $out[$key] = $child;
            continue;
        }
        if ($key === 'document' && is_array($child) && isset($child['source']['bytes'])) {
            $child['source']['bytes'] = [
                '_elided' => 'document bytes',
                'name' => isset($child['name']) ? $child['name'] : null,
                'format' => isset($child['format']) ? $child['format'] : null,
            ];
            $out[$key] = $child;
            continue;
        }
        $out[$key] = elideDocumentBytes($child);
    }
    return $out;
}

/**
 * assistant-turn-trace (D4): the opening of the skill body an activate_skill call
 * handed the model, as a parseable debug field. The `context` label beside it is
 * a human-readable string ("Returning skill content: … (...)") and is not a
 * usable channel for this.
 *
 * mb_substr, not substr: a byte-level cut would split a multibyte character and
 * produce invalid UTF-8 on the stream. Null for every other tool, and for an
 * activate_skill that errored (those return contentType json).
 */
function buildSkillPreview($toolName, $tool_result) {
    if ($toolName !== 'activate_skill') {
        return null;
    }
    $contentType = isset($tool_result['contentType']) ? $tool_result['contentType'] : null;
    if ($contentType !== 'text') {
        return null;
    }
    $content = isset($tool_result['result']) ? $tool_result['result'] : null;
    if (!is_string($content) || $content === '') {
        return null;
    }
    return mb_substr($content, 0, 300);
}

/**
 * Inner payload for a {"interaction": …} stream line, built from an ask_user tool
 * input. Returns null when the input is not a usable choice request (not an array,
 * or no valid options), so the caller can simply skip emitting it.
 *
 * Each option becomes {label, value}; value defaults to label. Options may also be
 * bare scalars (used as both label and value). selection defaults to "single",
 * prompt to "", allowFreeText to true.
 */
function buildInteractionEvent($id, $input) {
    if (!is_array($input) || empty($input['options']) || !is_array($input['options'])) {
        return null;
    }

    $options = [];
    foreach ($input['options'] as $option) {
        if (is_array($option) && isset($option['label']) && is_scalar($option['label'])) {
            $label = (string) $option['label'];
            $value = (isset($option['value']) && is_scalar($option['value'])) ? (string) $option['value'] : $label;
        } else if (is_scalar($option)) {
            $label = (string) $option;
            $value = $label;
        } else {
            continue;
        }
        $options[] = ['label' => $label, 'value' => $value];
    }

    if (empty($options)) {
        return null;
    }

    $selection = (isset($input['selection']) && $input['selection'] === 'multiple') ? 'multiple' : 'single';
    $prompt = (isset($input['prompt']) && is_scalar($input['prompt'])) ? (string) $input['prompt'] : '';
    $allowFreeText = array_key_exists('allowFreeText', $input) ? (bool) $input['allowFreeText'] : true;

    return [
        'id' => $id,
        'selection' => $selection,
        'prompt' => $prompt,
        'options' => $options,
        'allowFreeText' => $allowFreeText,
    ];
}

/**
 * URI list for a knowledge_base_get_item_details call. Reads the batch key
 * `item_uris` and the legacy singular `item_uri` (either may be a single string
 * or an array), drops non-strings and blanks, and deduplicates while keeping the
 * requested order. Not capped here — the caller reports what it drops.
 */
function normalizeItemDetailsUris($input) {
    $raw = [];
    foreach (['item_uris', 'item_uri'] as $key) {
        $value = is_array($input) ? ($input[$key] ?? null) : null;
        if ($value === null) continue;
        $raw = array_merge($raw, is_array($value) ? $value : [$value]);
    }

    $uris = [];
    foreach ($raw as $uri) {
        if (!is_string($uri)) continue;
        $uri = trim($uri);
        if ($uri !== '' && !in_array($uri, $uris, true)) {
            $uris[] = $uri;
        }
    }
    return $uris;
}

/**
 * Execute a tool call and return the result
 *
 * This function handles the execution of tool calls requested by Claude.
 * It dispatches to the appropriate implementation based on the tool name.
 *
 * To add a new tool:
 * 1. Add a new condition for your tool name
 * 2. Extract the required parameters from the input
 * 3. Implement the tool's functionality
 * 4. Return the result as an associative array
 *
 * @param string $id The unique ID of the tool call
 * @param string $name The name of the tool to execute
 * @param array $input The input parameters for the tool
 * @param array $context ['sla' => ..., 'workspace' => raw id or null, 'settings' => array]
 * @return array The result of the tool execution as an associative array
 */
function executeToolCall($id, $name, $input, $context = []) {
    $sla = $context['sla'] ?? null;
    $settings = $context['settings'] ?? [];
    $workspaceId = $context['workspace'] ?? null;

    $workspace = $workspaceId ? 'workspace:'.$workspaceId : 'user';

    $customization = ($context['customization'] ?? null) instanceof WorkspaceCustomization
        ? $context['customization'] : WorkspaceCustomization::defaults();

    error_log('executeToolCall: '.$name.', input: '.json_encode($input).' id: '.$id.' workspace: '.$workspace);

//    echo 'executing tool call with input:\n';
//    var_dump($input);
    // Sample implementation for the getBoardPreparationOverview tool
    if ($name === 'knowledge_base_open_topics_overview') {
        $backend = $sla ? $sla->getBackendClient() : null;
        if (!$backend) {
            return ['context' => 'Error backend client unavailable', 'result' => ['error' => 'Backend client unavailable'], 'contentType' => 'json'];
        }

        $sections = $input['includeSections'] ?? $customization->defaultOverviewSections();
        if (!is_array($sections)) {
            $sections = [$sections];
        }
        $sections = array_values(array_unique(array_map('trim', array_filter($sections, function ($s) {
            return is_string($s) && trim($s) !== '';
        }))));
        if (empty($sections)) {
            $sections = $customization->defaultOverviewSections();
        }
        $limit = KB_OVERVIEW_COMPACT_MAX_ITEMS; // the default: a call without `limit` stays compact
        if (isset($input['limit']) && is_numeric($input['limit']) && (int) $input['limit'] >= 1) {
            $limit = min(KB_OVERVIEW_MAX_ITEMS, (int) $input['limit']);
        }
        $notStatuses = $backend->openItemExclusions($customization);
        $viewOpts = kbViewOptionsFor($customization);

        // One newest-first listing per type: fulltext rows carry no type, and per-type counts need it.
        $listings = [];
        $counts = [];
        foreach ($sections as $type) {
            $uris = $backend->listResourcesSorted([$workspace], [$type], $notStatuses, KB_OVERVIEW_LISTING_LIMIT, '-created');
            if ($backend->getLastError() !== null) {
                error_log('knowledge_base_open_topics_overview: listing failed for ' . $type . ': ' . $backend->getLastError()['message']);
                $counts[$type] = ['open' => null, 'returned' => 0, 'omitted' => null];
                $listings[$type] = [];
                continue;
            }
            $open = count($uris);
            $counts[$type] = ['open' => $open >= KB_OVERVIEW_LISTING_LIMIT ? KB_OVERVIEW_LISTING_LIMIT . '+' : $open, 'returned' => 0, 'omitted' => 0];
            $listings[$type] = $uris;
        }
        // Not one listing succeeded: that is a failure, not an empty knowledge base.
        $anyListed = false;
        foreach ($counts as $typeCount) {
            if ($typeCount['open'] !== null) {
                $anyListed = true;
                break;
            }
        }
        if (!$anyListed) {
            $failure = kbBackendFailure($backend, 'Failed to list open items');
            return ['context' => 'Error ' . $failure['error'], 'result' => $failure, 'contentType' => 'json'];
        }

        // Round-robin across types, newest first, so a type with few items is never crowded out.
        $selected = [];
        $typeOf = [];
        for ($i = 0; count($selected) < $limit; $i++) {
            $progress = false;
            foreach ($sections as $type) {
                if (!isset($listings[$type][$i])) {
                    continue;
                }
                $progress = true;
                if (isset($typeOf[$listings[$type][$i]])) {
                    continue; // listed under an earlier type already: select a URI once
                }
                $selected[] = $listings[$type][$i];
                $typeOf[$listings[$type][$i]] = $type;
                if (count($selected) >= $limit) {
                    break;
                }
            }
            if (!$progress) {
                break;
            }
        }

        // More than the compact maximum: lean items (identity, lifecycle, dates). They show no
        // related items, so only descriptions are fetched (getResources() batches at 100).
        $lean = count($selected) > KB_OVERVIEW_COMPACT_MAX_ITEMS;
        $items = [];
        $created = [];
        $fetched = [];
        if (!empty($selected)) {
            if ($lean) {
                $described = $backend->getResources($selected, [$workspace]);
                $fetched = ['resources' => is_array($described) ? $described : [], 'related' => [], 'relatedUnavailable' => []];
            } else {
                $fetched = $backend->describeWithRelated($selected, [$workspace]);
            }
            if ($backend->getLastError() !== null && empty($fetched['resources'])) {
                $failure = kbBackendFailure($backend, 'Failed to describe open items');
                return ['context' => 'Error ' . $failure['error'], 'result' => $failure, 'contentType' => 'json'];
            }
            foreach ($fetched['resources'] as $resource) {
                $uri = $resource['id'] ?? null;
                if ($uri === null || !isset($typeOf[$uri])) {
                    continue;
                }
                $items[$typeOf[$uri]][] = kbItemView($resource, $fetched['related'][$uri] ?? [], 'compact', $viewOpts);
                $created[$uri] = $resource['createdAt'] ?? 0;
            }
        }

        $totalReturned = 0;
        $totalOpen = 0;
        $truncated = false;
        $labelParts = [];
        foreach ($sections as $type) {
            if (!empty($items[$type])) {
                $items[$type] = kbSortItems($items[$type], $created, $viewOpts['importanceGroup']);
                if ($lean) {
                    $items[$type] = array_map('kbLeanItemView', $items[$type]); // after sorting: the sort reads the importance flag
                }
            }
            $returned = count($items[$type] ?? []);
            $counts[$type]['returned'] = $returned;
            $open = $counts[$type]['open'];
            if (is_int($open)) {
                $counts[$type]['omitted'] = max(0, $open - $returned);
                $totalOpen += $open;
            } else if ($open !== null) {
                $counts[$type]['omitted'] = $open; // '1000+': the listing was full, the rest is unknown
                $totalOpen += KB_OVERVIEW_LISTING_LIMIT;
            }
            if (!empty($counts[$type]['omitted'])) {
                $truncated = true;
            }
            $totalReturned += $returned;
            $labelParts[] = $type . ' ' . $returned . '/' . ($open === null ? '?' : $open);
        }

        $result = [
            'type' => 'KnowledgeBaseOpenItemsOverview',
            'scope' => $workspace,
            'statusFilter' => 'open lifecycle statuses (' . implode(', ', $customization->openStatusIds()) . ') plus items with no status recorded (status: null); excluded: ' . implode(', ', $notStatuses),
            'ordering' => 'newest first (round-robin across the requested types); within a type: ' . ($viewOpts['importanceGroup'] !== null ? $viewOpts['importanceGroup'] . ' first, then newest itemDate' : 'newest itemDate first'),
            'limit' => $limit,
            'itemView' => $lean ? 'lean' : 'compact',
            'counts' => $counts,
            'truncated' => $truncated
        ];
        $relatedWarning = kbRelatedUnavailableWarning($fetched, $totalReturned);
        if ($relatedWarning !== null) {
            $result['warnings'] = [$relatedWarning];
        }
        $nextStep = [];
        if ($truncated) {
            $nextStep[] = 'Some open items were omitted (see counts); there is no next page. To see more of one type, call again with includeSections limited to that type and a limit up to ' . KB_OVERVIEW_MAX_ITEMS . '; for a specific topic use knowledge_base_get_items; tell the user how many items of each type were not shown.';
        }
        if ($lean) {
            $nextStep[] = 'More than ' . KB_OVERVIEW_COMPACT_MAX_ITEMS . ' items were returned, so each carries only uri, type, label, status and dates (itemView: lean). For the summary, change history, sources and related items of the items that matter, call knowledge_base_get_item_details with their uris (up to ' . KB_ITEM_DETAILS_MAX_URIS . ' per call).';
        } else if ($truncated) {
            $nextStep[] = 'Related items are labels only: follow one with knowledge_base_get_items (its label as the text), or call knowledge_base_get_item_details on an item for all its direct neighbours with uris and its change history.';
        }
        if (!empty($nextStep)) {
            $result['nextStep'] = implode(' ', $nextStep);
        }
        $result['items'] = $items;

        return [
            'context' => $totalReturned . ' of ' . $totalOpen . ' open items returned (' . implode(', ', $labelParts) . ')',
            'result' => $result,
            'contentType' => 'json'
        ];
    } else if ($name === 'knowledge_base_get_items') {
        if (!isset($input['itemDescriptions'])) {
            error_log('Missing itemDescriptions in executeToolCall: '.$name. ' id: '.$id.' workspace: '.$workspace.'');
            return [
                'context' => 'Error no item description provided',
                'result' => ['error' => 'No item description provided'],
                'contentType' => 'json'
            ];
        }
        $backend = $sla ? $sla->getBackendClient() : null;
        if (!$backend) {
            return ['context' => 'Error backend client unavailable', 'result' => ['error' => 'Backend client unavailable'], 'contentType' => 'json'];
        }
        $selected_sections = $input['itemTypes'] ?? $customization->itemTypeIds();
        if (!is_array($selected_sections)) {
            $selected_sections = [$selected_sections];
        }
        $query = (string) $input['itemDescriptions'];

        $hits = $backend->getSimilarResources($query, [$workspace], $selected_sections, ['deleted'], KB_GET_ITEMS_LIMIT);
        if ($backend->getLastError() !== null && empty($hits)) {
            $failure = kbBackendFailure($backend, 'Failed to search matching items');
            return ['context' => 'Error ' . $failure['error'], 'result' => $failure, 'contentType' => 'json'];
        }
        $uris = [];
        $snippetByUri = [];
        foreach ($hits as $hit) {
            $uri = (string) $hit['resourceUri'];
            if (isset($snippetByUri[$uri])) {
                continue;
            }
            $uris[] = $uri;
            $snippetByUri[$uri] = isset($hit['snippet']) && is_string($hit['snippet']) ? trim(preg_replace('/\s+/', ' ', $hit['snippet'])) : '';
        }

        $items = [];
        $fetched = [];
        if (!empty($uris)) {
            $fetched = $backend->describeWithRelated($uris, [$workspace]);
            if ($backend->getLastError() !== null && empty($fetched['resources'])) {
                $failure = kbBackendFailure($backend, 'Failed to describe matching items');
                return ['context' => 'Error ' . $failure['error'], 'result' => $failure, 'contentType' => 'json'];
            }
            $byUri = [];
            foreach ($fetched['resources'] as $resource) {
                if (isset($resource['id'])) {
                    $byUri[$resource['id']] = $resource;
                }
            }
            $viewOpts = kbViewOptionsFor($customization);
            foreach ($uris as $uri) {
                if (!isset($byUri[$uri])) {
                    continue;
                }
                $view = kbItemView($byUri[$uri], $fetched['related'][$uri] ?? [], 'compact', $viewOpts);
                $snippet = $snippetByUri[$uri];
                if ($snippet !== '' && $snippet !== $view['label']) {
                    $view['matchedText'] = mb_substr($snippet, 0, KB_MATCHED_TEXT_MAX);
                }
                $items[] = $view;
            }
        }

        $response = [
            'type' => 'KnowledgeBaseRelatedItems',
            'scope' => $workspace,
            'query' => mb_substr($query, 0, 200),
            'itemTypes' => isset($input['itemTypes']) ? $selected_sections : 'all',
            'ordering' => 'by semantic relevance to the query, best match first',
            'counts' => ['returned' => count($items), 'limit' => KB_GET_ITEMS_LIMIT]
        ];
        $relatedWarning = kbRelatedUnavailableWarning($fetched, count($items));
        if ($relatedWarning !== null) {
            $response['warnings'] = [$relatedWarning];
        }
        if (!empty($items)) {
            $response['nextStep'] = 'Related items are labels only: to follow one, call knowledge_base_get_items with its label; knowledge_base_get_item_details on an item returns all its direct neighbours with uris and its change history. Near-duplicate labels usually describe one underlying item: merge them and cite the most detailed one.';
        }
        $response['items'] = $items;
        return [
            'context' => count($items) . ' items found',
            'result' => $response,
            'contentType' => 'json'
        ];

    } else if ($name === 'knowledge_base_get_document_text') {
        if (!isset($input['document_uri']) || !$input['document_uri']) {
            error_log('Missing document_uri in executeToolCall: '.$name. ' id: '.$id.' workspace: '.$workspace.'');
            return [
                'context' => 'Error no document URI provided',
                'result' => ['error' => 'No document URI provided'],
                'contentType' => 'json'
            ];
        }

        $backend = $sla ? $sla->getBackendClient() : null;
        if (!$backend) {
            return [
                'context' => 'Error backend client unavailable',
                'result' => ['error' => 'Backend client unavailable'],
                'contentType' => 'json'
            ];
        }

        $resources = $backend->getResources([$input['document_uri']], [$workspace]);
        if (!is_array($resources) || empty($resources)) {
            return [
                'context' => 'Error document resource not found',
                'result' => ['error' => 'Document resource not found'],
                'contentType' => 'json'
            ];
        }

        $s3Key = null;
        $resource = $resources[0];
        $notes = isset($resource['notes']) && is_array($resource['notes']) ? $resource['notes'] : [];
        foreach ($notes as $note) {
            if (!is_array($note)) continue;
            $predicate = $note['note']['value']['subject']['uri'] ?? null;
            if ($predicate === 'http://rknown.com/data/DataProperty/S3Key' && isset($note['note']['value']['body'])) {
                $s3Key = $note['note']['value']['body'];
                break;
            }
        }

        if (!$s3Key) {
            return [
                'context' => 'Error source document URL not found',
                'result' => ['error' => 'Source document URL not found'],
                'contentType' => 'json'
            ];
        }

        $bucket = $settings['files_bucket'] ?? null;
        if (!$bucket) {
            return [
                'context' => 'Error files bucket not configured',
                'result' => ['error' => 'Files bucket not configured'],
                'contentType' => 'json'
            ];
        }

        try {
            $s3client = createS3Client([
                'version' => 'latest',
                'region'  => $settings['aws_region'] ?? 'us-east-1'
            ]);
            $object = $s3client->getObject(['Bucket' => $bucket, 'Key' => $s3Key]);
        } catch (\Exception $e) {
            error_log('Source document fetch failed for key ' . $s3Key . ': ' . $e->getMessage());
            return [
                'context' => 'Error fetching source document',
                'result' => ['error' => 'Source document fetch failed'],
                'contentType' => 'json'
            ];
        }

        $fileName = basename($s3Key);
        $label = $fileName;
        if (isset($resource['labels'][0]['value'])) {
            $label = $resource['labels'][0]['value'];
        } elseif (isset($resource['labels'][0]) && is_string($resource['labels'][0])) {
            $label = $resource['labels'][0];
        }
        $format = strtolower(pathinfo($fileName, PATHINFO_EXTENSION));

        return [
            'context' => 'Returning full source document: '.$label,
            'result' => [
                'name' => normalizeName($label),
                'format' => $format ?: 'txt',
                'source' => [
                    'bytes' => $object['Body']
                ]
            ],
            'contentType' => 'document'
        ];

    } else if ($name === 'knowledge_base_get_item_details') {
        $itemUris = normalizeItemDetailsUris($input);
        if (empty($itemUris)) {
            error_log('Missing item_uris in executeToolCall: '.$name. ' id: '.$id.' workspace: '.$workspace.'');
            return [
                'context' => 'Error no item URI provided',
                'result' => ['error' => 'No item URI provided'],
                'contentType' => 'json'
            ];
        }

        $backend = $sla ? $sla->getBackendClient() : null;
        if (!$backend) {
            return [
                'context' => 'Error backend client unavailable',
                'result' => ['error' => 'Backend client unavailable'],
                'contentType' => 'json'
            ];
        }

        $requestedCount = count($itemUris);
        $overflow = $requestedCount > KB_ITEM_DETAILS_MAX_URIS;
        if ($overflow) {
            $itemUris = array_slice($itemUris, 0, KB_ITEM_DETAILS_MAX_URIS);
            error_log('knowledge_base_get_item_details: '.$requestedCount.' URIs requested, capped at '.KB_ITEM_DETAILS_MAX_URIS.' id: '.$id.' workspace: '.$workspace);
        }

        $fetched = $backend->describeWithRelated($itemUris, [$workspace]);
        if ($backend->getLastError() !== null && empty($fetched['resources'])) {
            $failure = kbBackendFailure($backend, 'Failed to describe items');
            return ['context' => 'Error ' . $failure['error'], 'result' => $failure, 'contentType' => 'json'];
        }
        $byUri = [];
        foreach ($fetched['resources'] as $resource) {
            if (isset($resource['id'])) {
                $byUri[$resource['id']] = $resource;
            }
        }
        $viewOpts = kbViewOptionsFor($customization);
        $items = [];
        $notFound = [];
        foreach ($itemUris as $uri) {
            if (isset($byUri[$uri])) {
                $items[] = kbItemView($byUri[$uri], $fetched['related'][$uri] ?? [], 'full', $viewOpts);
            } else {
                $notFound[] = $uri;
            }
        }

        $resultContext = count($items) . ' of ' . count($itemUris) . ' items described.';
        if ($overflow) {
            $resultContext .= ' Only the first '.KB_ITEM_DETAILS_MAX_URIS.' of '.$requestedCount.' requested URIs were fetched.';
        }

        $payload = [
            'type' => 'KnowledgeBaseItemDetails',
            'scope' => $workspace,
            'ordering' => 'as requested; related items grouped by type in relevance order, capped per item (moreRelated = not shown); changes newest first',
            'counts' => ['requested' => count($itemUris), 'returned' => count($items), 'notFound' => $notFound]
        ];
        $relatedWarning = kbRelatedUnavailableWarning($fetched, count($items));
        if ($relatedWarning !== null) {
            $payload['warnings'] = [$relatedWarning];
        }
        $payload['items'] = $items;

        return [
            'context' => $resultContext,
            'result' => $payload,
            'contentType' => 'json'
        ];

    } else if ($name === 'knowledge_base_get_strategy_context') {
        $backend = $sla ? $sla->getBackendClient() : null;
        if (!$backend) {
            return [
                'context' => 'Error backend client unavailable',
                'result' => ['error' => 'Backend client unavailable'],
                'contentType' => 'json'
            ];
        }

        $result = $backend->buildKnowledgeBaseStrategyContext($input, [$workspace], $customization);

        if (isset($result['error'])) {
            return [
                'context' => 'Error '.$result['error'],
                'result' => $result,
                'contentType' => 'json'
            ];
        }

        return [
            'context' => $result['summary']['totalItems'].' strategic items returned.',
            'result' => $result,
            'contentType' => 'json'
        ];

    } else if ($name === 'get_current_datetime') {
        $serverTimezoneName = date_default_timezone_get();
        try {
            $serverTimezone = new DateTimeZone($serverTimezoneName);
        } catch (\Exception $e) {
            $serverTimezoneName = 'UTC';
            $serverTimezone = new DateTimeZone($serverTimezoneName);
        }

        $serverNow = new DateTimeImmutable('now', $serverTimezone);
        $utcNow = $serverNow->setTimezone(new DateTimeZone('UTC'));

        return [
            'context' => 'Current date and time returned',
            'result' => [
                'type' => 'CurrentDateTime',
                'serverTime' => [
                    'iso8601' => $serverNow->format(DateTimeInterface::ATOM),
                    'date' => $serverNow->format('Y-m-d'),
                    'time' => $serverNow->format('H:i:s'),
                    'timezone' => $serverTimezoneName,
                    'utcOffset' => $serverNow->format('P')
                ],
                'utcTime' => [
                    'iso8601' => $utcNow->format(DateTimeInterface::ATOM),
                    'date' => $utcNow->format('Y-m-d'),
                    'time' => $utcNow->format('H:i:s'),
                    'timezone' => 'UTC',
                    'utcOffset' => '+00:00'
                ],
                'unixTimestamp' => $serverNow->getTimestamp()
            ],
            'contentType' => 'json'
        ];

    } else if ($name === 'knowledge_base_write') {
        if (isset($input['document'])) {
            $mapper = new DocumentMapper($settings);
            $mapper->setUserToken('Bearer '.$sla->getUserToken());;
            $result = $mapper->uploadAndMapText($input['document'], $input['documentName'], $workspaceId, false, null, null, null, $customization->isFallback() ? null : $customization->raw());
            return [
                'context' => 'Data written',
                'result' => $result,
                'contentType' => 'json'
            ];
        }
        return [
            'context' => 'Error no document provided',
            'result' => ['error' => 'No document provided'],
            'contentType' => 'json'
        ];
    } else if ($name === 'activate_skill') {
        $skillName = $input['skillName'] ?? null;
        if (!$skillName) {
            return [
                'context' => 'Error missing skill name',
                'result' => ['error' => 'Missing skillName'],
                'contentType' => 'json'
            ];
        }

        $entry = is_string($skillName) ? SkillCatalog::find($customization, $skillName) : null;
        if (!$entry) {
            return [
                'context' => 'Error invalid skill name',
                'result' => ['error' => 'Invalid skillName'],
                'contentType' => 'json'
            ];
        }

        $content = SkillCatalog::body($entry);
        if ($content === null) {
            return [
                'context' => 'Error reading skill content',
                'result' => ['error' => 'Failed to read skill file'],
                'contentType' => 'json'
            ];
        }

        return [
            'context' => 'Returning skill content: ' . substr($content, 0, 100) . ' (...)',
            'result' => $content,
            'contentType' => 'text'
        ];
    }

    // Default response for unknown tools
    return [
        'context' => 'Error unknown tool',
        'result' => [
            'error' => 'Tool not implemented',
            'tool_name' => $name
        ],
        'contentType' => 'json'
    ];
}
