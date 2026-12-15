<?php

require_once __DIR__ . '/workspace_customization.php';

class CM_Backend {
    protected $urlBase;
    protected $externalUrlBase;
    private $userData = NULL;

    protected $token = NULL;
    protected $settings = NULL;
    protected $lastError = NULL;
    private bool $logResponseErrors = true;

    function __construct($settings, bool $logResponseErrors = true) {
        $this->settings = $settings;
        $this->urlBase = $settings['cm_backend'];
        $this->externalUrlBase = $settings['external_api_url'];
        $this->logResponseErrors = $logResponseErrors;
    }
    
    function setUserToken($token) {
        $this->token = $token;
    }

    /**
     * Details of the most recent backend request failure, or null when that
     * request succeeded. Check it right after the call that may have failed —
     * any later backend call overwrites it. Keys: httpCode (0 when the request
     * never reached the backend), message, body (raw response body or null),
     * request (the request path).
     */
    function getLastError() {
        return $this->lastError;
    }

    /**
     * Fail fast when the backend is unreachable instead of holding a PHP
     * worker for the OS-level TCP timeout (60s+). Defaults: 5s connect,
     * 30s total; override per environment via the cm_backend_connect_timeout
     * and cm_backend_timeout settings (seconds).
     */
    protected function applyCurlTimeouts($ch) {
        $this->beat();
        curl_setopt($ch, CURLOPT_CONNECTTIMEOUT, $this->settings['cm_backend_connect_timeout'] ?? 5);
        curl_setopt($ch, CURLOPT_TIMEOUT, $this->settings['cm_backend_timeout'] ?? 300);
    }

    /** @var callable|null */
    private $heartbeat = null;

    /**
     * Optional liveness callback for queue workers: called before every
     * bounded backend request (each one starts in applyCurlTimeouts()), so a
     * long sequence of requests keeps the worker's queue claim fresh. The
     * callback's return value is ignored here; callers that must stop when
     * the claim is lost check it themselves.
     */
    function setHeartbeat($heartbeat) {
        $this->heartbeat = is_callable($heartbeat) ? $heartbeat : null;
    }

    /** Signal liveness; a failing heartbeat never fails the backend call. */
    protected function beat() {
        if ($this->heartbeat === null) {
            return;
        }
        try {
            ($this->heartbeat)();
        } catch (Throwable $e) {
            error_log('CM_Backend: heartbeat failed: ' . $e->getMessage());
        }
    }

    /**
     * Human-readable summary of a failed backend call, for use both in
     * lastError['message'] and directly in error_log() calls, so a log line
     * always carries the remote host's own error text instead of a bare HTTP
     * status. `$result` false means curl_exec itself failed (network/TLS/
     * timeout) before any HTTP response arrived; an empty string means a
     * response did arrive but its body was empty.
     */
    protected function describeCurlFailure($httpCode, $result, $curlError) {
        if ($result === false) {
            return 'cURL error: ' . ($curlError !== '' && $curlError !== null ? $curlError : '(no cURL error message available)');
        }
        if ($result === null || $result === '') {
            return "HTTP $httpCode (empty response body)";
        }
        return "HTTP $httpCode: $result";
    }

    /** Shared shape for lastError entries recorded by the cURL helpers. */
    protected function recordRequestFailure($requestPart, $httpCode, $result, $curlError) {
        $this->lastError = [
            'httpCode' => $httpCode,
            'message' => $this->describeCurlFailure($httpCode, $result, $curlError),
            'body' => $result === false ? null : $result,
            'request' => $requestPart
        ];
    }


    
    function curl_get_json ($requestPart, $method = 'GET', $params = [], $debug = false) {
        $this->lastError = null;

        $buildRepeatedQuery = function (array $params): string {
            $parts = [];
            foreach ($params as $key => $value) {
                if (is_array($value)) {
                    foreach ($value as $v) {
                        $parts[] = urlencode($key) . '=' . urlencode($v);
                    }
                } else {
                    $parts[] = urlencode($key) . '=' . urlencode($value);
                }
            }
            return implode('&', $parts);
        };
        //  Initiate curl
        $ch = curl_init();
        $this->applyCurlTimeouts($ch);

        $headers = array(
            'Authorization: '. $this->token
        );

        //Set the headers that we want our cURL client to use.
        // Will return the response, if false it print the response
        curl_setopt($ch, CURLOPT_RETURNTRANSFER, true);
        curl_setopt($ch, CURLOPT_URL, $this->urlBase . $requestPart);
        // Set the url
        $queryParams = '';
        if ($method == 'POST') {
            $headers[] = 'Content-Type: application/x-www-form-urlencoded';
            $queryParams = $buildRepeatedQuery($params);
             curl_setopt($ch, CURLOPT_POST, true);
            curl_setopt($ch, CURLOPT_POSTFIELDS, $queryParams);
        }
        curl_setopt($ch, CURLOPT_HTTPHEADER, $headers);

        if ($debug) {
            $verbose = fopen('php://temp', 'w+');
            curl_setopt($ch, CURLOPT_VERBOSE, true);
            curl_setopt($ch, CURLOPT_STDERR, $verbose);
        }

        $result=curl_exec($ch);

        if ($debug) {
            echo "GetJson Params:".$queryParams."\n";
            echo "Raw response:\n".$result."\n";
            rewind($verbose);
            $log = stream_get_contents($verbose);
            fclose($verbose);
            echo $log;
        }


        $httpCode = curl_getinfo($ch, CURLINFO_HTTP_CODE);
        if ($result === false || $httpCode < 200 || $httpCode >= 300) {
            $this->recordRequestFailure($requestPart, $httpCode, $result, curl_error($ch));
            $logMessage = $this->logResponseErrors ? $this->lastError['message'] : "HTTP $httpCode";
            error_log("CM_Backend::curl_get_json failed for $requestPart: " . $logMessage);
        }

        // Will dump a beauty json :3
        $json = null;
        if($result) {
            $json = json_decode($result, true);
            if ($json === null && json_last_error() !== JSON_ERROR_NONE && $this->lastError === null) {
                $this->lastError = [
                    'httpCode' => $httpCode,
                    'message' => 'Invalid JSON in response: ' . json_last_error_msg(),
                    'body' => $result,
                    'request' => $requestPart
                ];
            }
        }
        return $json;
    }
	
	function getMapsInWorkspace ($wsId) {
		return $this->curl_get_json('workspace/'.$wsId.'/graphs');
	}

	/**
	 * List workspaces the user has access to. Returns null on backend failure.
	 * Workspace ids are inside each item's 'id' array, under the 'name' key.
	 */
	function getWorkspaces () {
		return $this->curl_get_json('workspace');
	}
	
	function updateMap ($mapJson, $newTag) {
        if(!$this->isAdmin()) return 'Access denied for '.$this->getUserMail();
		
		$d = $mapJson;
		
        $postData='name='.urlencode($d['name']).'&comment='.urlencode($d['comment']).'&tags='.urlencode($newTag);
        $ch = curl_init();
        $this->applyCurlTimeouts($ch);
        
        $headers = array(
            'Authorization: '. $this->token
        );
		
        //Set the headers that we want our cURL client to use.
        curl_setopt($ch, CURLOPT_HTTPHEADER, $headers);
        // Will return the response, if false it print the response
        curl_setopt($ch, CURLOPT_RETURNTRANSFER, true);
        // Set the url
        curl_setopt($ch, CURLOPT_URL, $this->urlBase.'graphs/'.$this->getMapId($mapJson));    
        curl_setopt($ch, CURLOPT_POST, true);
        curl_setopt($ch, CURLOPT_POSTFIELDS, $postData);    
        // Execute
        $result=curl_exec($ch);
        
        return $result;
    }
	
	function getMapId ($mapJson) {
		foreach($mapJson['id'] as $idObject) {
			if (array_key_exists('name',$idObject)) {
				return $idObject['name'];
			}
		}
		return null;
	}
    
    function createWorkspace ($name) {
        if(!$this->isAdmin()) return 'Access denied for '.$this->getUserMail();
        $postData='name='.$name;
        $ch = curl_init();
        $this->applyCurlTimeouts($ch);
        
        $headers = array(
            'Authorization: '. $this->token
        );
        //Set the headers that we want our cURL client to use.
        curl_setopt($ch, CURLOPT_HTTPHEADER, $headers);
        // Will return the response, if false it print the response
        curl_setopt($ch, CURLOPT_RETURNTRANSFER, true);
        // Set the url
        curl_setopt($ch, CURLOPT_URL, $this->urlBase.'workspace');    
        curl_setopt($ch, CURLOPT_POST, true);
        curl_setopt($ch, CURLOPT_POSTFIELDS, $postData);    
        // Execute
        $result=curl_exec($ch);
        // Closing
        
        return $result;
    }
	
	function transferWorkspace ($wsName, $owner) {
		if(!$this->isAdmin()) return 'Access denied for '.$this->getUserMail();
        $postData='user='.$owner;
        $ch = curl_init();
        $this->applyCurlTimeouts($ch);
        
        $headers = array(
            'Authorization: '. $this->token
        );
        //Set the headers that we want our cURL client to use.
        curl_setopt($ch, CURLOPT_HTTPHEADER, $headers);
        // Will return the response, if false it print the response
        curl_setopt($ch, CURLOPT_RETURNTRANSFER, true);
        // Set the url
        curl_setopt($ch, CURLOPT_URL, $this->urlBase.'workspace/'.$wsName.'/transfer-ownership');    
        curl_setopt($ch, CURLOPT_POST, true);
        curl_setopt($ch, CURLOPT_POSTFIELDS, $postData);    
        // Execute
        $result=curl_exec($ch);
        // Closing
        
        return $result;	
	}
    
    function getUserMail() {
        $this->loadUserData();
        return $this->userData['email'] ?? null;
    }

    function loadUserData() {
        if(!$this->userData) $this->userData = $this->curl_get_json('user');
    }

    function getUserId() {
        $this->loadUserData();
        if (!$this->userData) return null;
        else {
            if (isset($this->userData['id']['name'])) return $this->userData['id']['name'];
            else if (isset($this->userData['id']) && is_array($this->userData['id'])) {
                $res = current(array_filter($this->userData['id'], function($value) {
                    return isset($value['name']);
                }));
                if ($res) return $res['name'];
            }
        }
        return null;
    }

    function getMapList() {
        return $this->curl_get_json('graphs');
    }
    
    function getMapMetadata($mapId) {
        return $this->curl_get_json('graphs/'.$mapId);
    }
    
    function isAdmin() {
        return in_array($this->getUserMail(), $this->settings['admins']);
    }
    
    function canWriteToMap($mapId) {
        if ($this->isAdmin()) return true;
        
        $mapJson = $this->getMapMetadata($mapId);
        $canWrite = false;
        if($mapJson && $mapJson['user'] && isset($mapJson['user'][1]['name']) && $this->getUserId() !== null && $mapJson['user'][1]['name'] == $this->getUserId()) $canWrite = true;
        return $canWrite;
    }
	
	function canWriteLogo($logoFileName) {
		return $logoFileName == $this->getUserId()."_logo";
	}

    function getResourcesFromText($text, $scopes = [], $stags = [], $notStatuses = [], $limit = 20, $debug = false) {
        $requestPart = 'similar-resources-from-text';

        $statusFilters = [];
        foreach ($notStatuses as $status) {
            $statusFilters[] = '!status:'.$status;
        }

        $params = [
            'text' => $text,
            'scope' => $scopes,
            'stag' => $stags,
            'status' => $statusFilters,
            'limit' => $limit
        ];

        $response = $this->curl_get_json($requestPart, 'POST', $params, $debug);

        $resourceUrls = [];
        if (is_array($response)) {
            foreach ($response as $item) {
                if (isset($item['resourceUri'])) {
                    $resourceUrls[] = $item['resourceUri'];
                }
            }
        } else {
            error_log('Get resources from text error: ' . print_r($response, true));
        }
        return $resourceUrls;
    }
	
	function listResources($scopes = [], $stags = [], $notStatuses = [], $limit = 100, $debug = false) {
		// Build the request URL with parameters
		$requestPart = 'resources/fulltext?text&limit=' . $limit . '&locale=en';
		
		// Add scopes to the request
		foreach ($scopes as $scope) {
			$requestPart .= '&scope=' . urlencode($scope);
		}
		
		// Add stags to the request
		foreach ($stags as $stag) {
			$requestPart .= '&stag=' . urlencode($stag);
		}

        foreach ($notStatuses as $status) {
            $requestPart .= '&status=!status:' . urlencode($status);
        }

		
		// Make the request
		$response = $this->curl_get_json($requestPart);
		
		// Extract resource URLs from the response
		$resourceUrls = [];
		if (is_array($response)) {
			foreach ($response as $item) {
				if (isset($item['resource'])) {
                    $resourceUrls[] = $item['resource'];
				}
			}
		}
		return $resourceUrls;
	}
	
	/**
	 * Describes resources by URI via POST /resources. The backend accepts at most
	 * RESOURCES_BATCH_MAX URIs per request ("Collection has greater size than max
	 * size: 100", HTTP 400), so longer lists are sent in consecutive batches, each
	 * with every scope, and the results are concatenated in request order.
	 *
	 * Returns the list of described resources ([] for no URIs, without a request),
	 * or NULL when any batch fails: non-200, transport error, or a body that is not
	 * a list. Never the backend's error body — it is an array, and callers'
	 * is_array() checks would read it as data. getLastError() then describes the
	 * failing batch. All-or-nothing: a partial list would read as "those resources
	 * don't exist".
	 */
	public function getResources($resourceUrls = [], $scopes = [], $debug = false) {
		$this->lastError = null;
		// Return empty array if no URLs provided
		if (empty($resourceUrls)) {
			return [];
		}

        if ($debug) echo "getResources - fetching for uris: ".implode(', ', $resourceUrls)."\n";

        $resources = [];
        foreach (array_chunk(array_values($resourceUrls), self::RESOURCES_BATCH_MAX) as $uriBatch) {
            // Prepare the POST data with this batch's resource URLs
            $postData = '';
            foreach ($uriBatch as $uri) {
                if (!empty($postData)) {
                    $postData .= '&';
                }
                $postData .= 'uri=' . urlencode($uri);
            }

            // Add scopes to the request
            foreach ($scopes as $scope) {
                $postData .= '&scope=' . urlencode($scope);
            }

            // Initialize cURL
            $ch = curl_init();
            $this->applyCurlTimeouts($ch);

            // Set headers
            $headers = array(
                'Authorization: ' . $this->token,
                'Content-Type: application/x-www-form-urlencoded'
            );

            // Set cURL options
            curl_setopt($ch, CURLOPT_HTTPHEADER, $headers);
            curl_setopt($ch, CURLOPT_RETURNTRANSFER, true);
            curl_setopt($ch, CURLOPT_URL, $this->urlBase . 'resources');
            curl_setopt($ch, CURLOPT_POST, true);
            curl_setopt($ch, CURLOPT_POSTFIELDS, $postData);

            // Execute the request
            $result = curl_exec($ch);

            $httpCode = curl_getinfo($ch, CURLINFO_HTTP_CODE);
            if ($httpCode != 200) {
                $this->recordRequestFailure('resources', $httpCode, $result, curl_error($ch));
                error_log('CM_Backend::getResources failed: ' . $this->lastError['message']);
                return null;
            }

            if ($debug) echo $result."\n";
            $batch = is_string($result) ? json_decode($result, true) : null;
            if (!is_array($batch) || ($batch !== [] && array_keys($batch) !== range(0, count($batch) - 1))) {
                $this->lastError = [
                    'httpCode' => $httpCode,
                    'message' => 'Response body is not a list of resources: ' . substr((string)$result, 0, 500),
                    'body' => $result,
                    'request' => 'resources'
                ];
                error_log('CM_Backend::getResources failed: ' . $this->lastError['message']);
                return null;
            }

            foreach ($batch as $resource) {
                $resources[] = $resource;
            }
        }

		return $resources;
	}
	
	function getResourceDetails($resourceUrls = [], $scopes = [], $debug = false, $includeInternalProps = false) {
		// Array to store the processed results
		$results = [];
		
		$response = $this->getResources($resourceUrls, $scopes, $debug);
		
		// Collect all resource URIs for batch related resources request
		$allResourceUris = [];

		// Process the response if valid
		if (is_array($response) && !empty($response)) {
			foreach ($response as $item) {
				$processedItem = [
					'uri' => $item['id'],
					'type' => '',
					'labels' => [],
                    'metadata' => [],
                    'properties' => [],
					'related-items' => []
				];
				
				// Collect URI for batch related resources request
				$allResourceUris[] = $item['id'];
				
				if (isset($item['createdAt'])) {
					$processedItem['metadata']['firstMentioned'] = $this->strategyContextFormatPropertyValue($item['createdAt']);
				}

				if (isset($item['lastEdit'])) {
					$processedItem['metadata']['lastMentionedInKB'] = $this->strategyContextFormatPropertyValue($item['lastEdit']);
				} elseif (isset($item['lastModified'])) {
					$processedItem['metadata']['lastMentionedInKB'] = $this->strategyContextFormatPropertyValue($item['lastModified']);
				}

				if (isset($item['statuses']) && is_array($item['statuses'])) {
					foreach ($item['statuses'] as $status) {
						if (isset($status['group']) && array_key_exists('value', $status)) {
							$processedItem['properties'][$status['group']] = $status['value']; // never reinterpret a value as an epoch
						}
					}
				}
				
				// Extract labels
				if (isset($item['labels']) && is_array($item['labels'])) {
					foreach ($item['labels'] as $label) {
						if (isset($label['value'])) {
							$processedItem['labels'][] = $label['value'];
						}
					}
				}

				if ((!array_key_exists('summary', $processedItem['properties']))) {
                    $processedItem['notes'] = [];
					foreach (($item['notes'] ?? []) as $note) {
						if (isset($note['note']['value']['body'])) {
                            $specialUri = $note['note']['value']['subject']['uri'] ?? null;
                            if ($includeInternalProps || ($specialUri !== "http://purl.org/dc/terms/description")) {
                                $processedItem['notes'][] = $note['note']['value']['body'];
                            } else {
                                $processedItem['notes'][]  = ['value' => $note['note']['value']['body'], 'predicate' => $specialUri];
                            }
						}
					}
				}
				
				// Extract tags
				if (isset($item['tags']) && is_array($item['tags'])) {
					foreach ($item['tags'] as $tag) {
						// Extract semantic tag (stag)
						if (isset($tag['tag']['type']) && $tag['tag']['type'] === 'semantic' && isset($tag['tag']['name'])) {
							$processedItem['type'] = $tag['tag']['name'];
						}
						// Extract regular tags
						elseif (isset($tag['tag']['name']) && (!isset($tag['tag']['type']) || $tag['tag']['type'] !== 'semantic')) {
							if (!isset($processedItem['tags'])) $processedItem['tags'] = [];
                            $processedItem['tags'][] = $tag['tag']['name'];
						}
					}
				}
				
				$results[] = $processedItem;
			}
		}
		
		// Get related resources for all URIs (optimized approach)
		if (!empty($allResourceUris)) {
			// Try batch approach first, fall back to individual calls if needed
			try {
				$batchRelatedResources = $this->getBatchRelatedResources($allResourceUris, $scopes);
			} catch (Throwable $e) {
				// Already logged inside getBatchRelatedResources; use the per-item fallback below
				$batchRelatedResources = [];
			}
           // $batchRelatedResources = [];
			
			// If batch approach doesn't provide proper grouping, fall back to individual calls
			if (empty($batchRelatedResources) || !$this->isValidBatchRelatedResponse($batchRelatedResources, $allResourceUris)) {
				// Fall back to individual calls for related resources
				foreach ($results as &$processedItem) {
					$relatedResources = $this->getRelatedResources($processedItem['uri'], $scopes);
					if (is_array($relatedResources)) {
						foreach ($relatedResources as $relatedResource) {
							if (isset($relatedResource['label']) && !empty($relatedResource['label'])) {
								$processedItem['related-items'][] = ['type' => $relatedResource['stag'], 'label' => $relatedResource['label']];
							}
						}
					}
                    usleep(100000);
				}
			} else {
				// Use batch results
				foreach ($results as &$processedItem) {
					if (isset($batchRelatedResources[$processedItem['uri']])) {
						foreach ($batchRelatedResources[$processedItem['uri']] as $relatedResource) {
							if (isset($relatedResource['label']) && !empty($relatedResource['label'])) {
								$processedItem['related-items'][] = ['type' => $relatedResource['stag'], 'label' => $relatedResource['label'], 'uri' => $relatedResource['uri']];
							}
						}
					}
				}
			}
		}
		
		return $results;
	}

	function getBatchRelatedResources($resourceUrls, $scopes = [], $debug = false, $limit = 100) {
		// Return empty array if no URLs provided
		if (empty($resourceUrls)) {
			return [];
		}
		
		// Prepare the POST data with all resource URLs in a single request
		$postData = 'limit=' . (int)$limit . '&ntag=deleted';
		foreach ($resourceUrls as $resourceUrl) {
			$postData .= '&resource=' . urlencode($resourceUrl);
		}
		
		// Add scopes to the request
		foreach ($scopes as $scope) {
			$postData .= '&scope=' . urlencode($scope);
		}

        $postData .= '&options=-d';
		
		// Initialize cURL
		$ch = curl_init();
		$this->applyCurlTimeouts($ch);

		// Set headers
		$headers = array(
			'Authorization: ' . $this->token,
			'Content-Type: application/x-www-form-urlencoded'
		);

		// Set cURL options
		curl_setopt($ch, CURLOPT_HTTPHEADER, $headers);
		curl_setopt($ch, CURLOPT_RETURNTRANSFER, true);
		curl_setopt($ch, CURLOPT_URL, $this->urlBase . 'related-resources');
		curl_setopt($ch, CURLOPT_POST, true);
		curl_setopt($ch, CURLOPT_POSTFIELDS, $postData);

		// Execute the request
		$result = curl_exec($ch);

        $httpCode = curl_getinfo($ch, CURLINFO_HTTP_CODE);
        if ($httpCode != 200) {
            $this->recordRequestFailure('related-resources', $httpCode, $result, curl_error($ch));
            $detail = 'CM_Backend::getBatchRelatedResources failed: ' . $this->lastError['message'];
            error_log($detail);
            throw new Exception($detail);
        }
		
		// Parse the JSON response
		$response = null;
		if ($result) {
			$response = json_decode($result, true);
		}

        if ($debug) {
            echo "Batch rel resources raw response:\n".$result."\n";
        }
		
		// Process the response and group by resource URL
		$groupedResults = [];
		if (is_array($response)) {
			foreach ($response as $item) {
				$processedItem = $this->buildRelatedResourceItem($item);
				if ($processedItem === null) {
					continue;
				}

				// Group by the source resource URL (assuming it's available in the response)
				// If not available in response, we'll need to handle this differently
				$sourceResource = isset($item['relatedResource']) ? $item['relatedResource'] : '';
                if (is_array($sourceResource)) {
                    foreach ($sourceResource as $sr) {
                        if (!isset($groupedResults[$sr])) {
                            $groupedResults[$sr] = [];
                        }
                        $groupedResults[$sr][] = $processedItem;
                    }
                } else {
                    if (!isset($groupedResults[$sourceResource])) {
                        $groupedResults[$sourceResource] = [];
                    }
                    $groupedResults[$sourceResource][] = $processedItem;
                }
			}
		}
		
		return $groupedResults;
	}

	/**
	 * Shared parsing for /related-resources response items.
	 * Returns ['stag', 'uri', 'label'] or null when the item should be skipped.
	 */
	private function buildRelatedResourceItem($item) {
		// Skip items without stags property
		if (!isset($item['data']['stags']) || !is_array($item['data']['stags']) || empty($item['data']['stags'])) {
			return null;
		}

		if (!isset($item['data']['relationType']) || $item['data']['relationType'] !== 'Direct') {
			return null;
		}

		$processedItem = [
			'stag' => $item['data']['stags'][0], // First value from stags array
			'uri' => $item['resource'] // Value of resource
		];

		// Extract the first label if available
		if (isset($item['labels']) && is_array($item['labels']) && !empty($item['labels']) && isset($item['labels'][0]['value'])) {
			$processedItem['label'] = $item['labels'][0]['value'];
		} else {
			$processedItem['label'] = '';
		}

		return $processedItem;
	}

	private function isValidBatchRelatedResponse($batchResponse, $expectedResourceUris) {
		// Check if the batch response is an array and not empty
		if (!is_array($batchResponse) || empty($batchResponse)) {
			return false;
		}
		
		// Check if we have at least some results for the expected resource URIs
		$foundValidResults = false;
		foreach ($expectedResourceUris as $uri) {
			if (isset($batchResponse[$uri]) && is_array($batchResponse[$uri])) {
				$foundValidResults = true;
				break;
			}
		}
		
		return $foundValidResults;
	}

	function getRelatedResources($resourceUrl, $scopes = [], $limit = 50) {
		// Prepare the POST data
		$postData = 'resource=' . urlencode($resourceUrl) . '&limit=' . (int)$limit . '&ntag=deleted';

		// Add scopes to the request
		foreach ($scopes as $scope) {
			$postData .= '&scope=' . urlencode($scope);
		}
		
		// Initialize cURL
		$ch = curl_init();
		$this->applyCurlTimeouts($ch);

		// Set headers
		$headers = array(
			'Authorization: ' . $this->token,
			'Content-Type: application/x-www-form-urlencoded'
		);

		// Set cURL options
		curl_setopt($ch, CURLOPT_HTTPHEADER, $headers);
		curl_setopt($ch, CURLOPT_RETURNTRANSFER, true);
		curl_setopt($ch, CURLOPT_URL, $this->urlBase . 'related-resources');
		curl_setopt($ch, CURLOPT_POST, true);
		curl_setopt($ch, CURLOPT_POSTFIELDS, $postData);

		// Execute the request
		$result = curl_exec($ch);

        $httpCode = curl_getinfo($ch, CURLINFO_HTTP_CODE);
        if ($httpCode != 200) {
            $this->recordRequestFailure('related-resources', $httpCode, $result, curl_error($ch));
            error_log('CM_Backend::getRelatedResources failed: ' . $this->lastError['message']);
        }
		
		// Parse the JSON response
		$response = null;
		if ($result) {
			$response = json_decode($result, true);
		}
		
		// Process the response if valid
		$processedResults = [];
		if (is_array($response)) {
			foreach ($response as $item) {
				$processedItem = $this->buildRelatedResourceItem($item);
				if ($processedItem === null) {
					continue;
				}

				$processedResults[] = $processedItem;
			}
		}

		return $processedResults;
	}

    /**
     * Strategy-specific status subsets the customization schema cannot express
     * (see design spec "Conventions the schema cannot express"). Both are
     * intersected with the workspace's declared lifecycle values, so
     * undeclared tokens no-op.
     * FETCH_EXCLUDED: statuses excluded when listing strategy resources.
     * INACTIVE: statuses making an item non-current — deliberately WITHOUT
     * 'approved', so approved strategy items stay current. 'completed' (a goal
     * reached; declared by the product-dev model, which has no 'accepted') is
     * inactive like 'resolved': still fetched, hidden unless includeHistorical.
     */
    const STRATEGY_FETCH_EXCLUDED = ['deleted', 'superseded', 'retired', 'archived'];
    const STRATEGY_INACTIVE = ['deleted', 'resolved', 'completed', 'archived', 'rejected', 'retired', 'ignored', 'superseded'];

    /** Backend cap on URIs per POST /resources ("Collection has greater size than max size: 100"). */
    const RESOURCES_BATCH_MAX = 100;

    /** related-resources `limit` bounds the rows for the WHOLE batch, so it scales with the batch (design D3). */
    const RELATED_FETCH_MIN = 500;
    const RELATED_FETCH_MAX = 1000;
    const RELATED_FETCH_PER_ITEM = 10;

    static function relatedFetchLimit($itemCount) {
        return min(self::RELATED_FETCH_MAX, max(self::RELATED_FETCH_MIN, self::RELATED_FETCH_PER_ITEM * (int)$itemCount));
    }

    /**
     * Error result for buildKnowledgeBaseStrategyContext, built from getLastError().
     * Transport-level failures (httpCode 0) embed the internal backend address in
     * the cURL message, so that stays in the log only; bodies are capped because
     * the backend can answer with a very large one.
     */
    private function strategyContextFailure($error) {
        $last = $this->lastError;
        $message = is_array($last) ? (string)$last['message'] : 'no backend error recorded';
        error_log('CM_Backend::buildKnowledgeBaseStrategyContext: ' . $error . ': ' . substr($message, 0, 500));

        $httpCode = is_array($last) ? $last['httpCode'] : null;
        return [
            'error' => $error,
            'detail' => [
                'httpCode' => $httpCode,
                'message' => $httpCode === 0
                    ? 'Backend request failed before receiving a response'
                    : substr($message, 0, 500)
            ]
        ];
    }

    protected function resolveCustomization($customization) {
        return $customization instanceof WorkspaceCustomization
            ? $customization : WorkspaceCustomization::defaults();
    }

    /** Shared by getActiveItems and FakeBackend so the derivation cannot drift. */
    protected function activeItemExclusions($includeHistory, $customization) {
        $c = $this->resolveCustomization($customization);
        return $includeHistory
            ? ['deleted']
            : array_values(array_unique(array_merge($c->closedStatusIds(), ['deleted'])));
    }

    /** Lifecycle values excluded when listing OPEN items: the customization's closed statuses plus 'deleted'. */
    function openItemExclusions($customization = null) {
        return $this->activeItemExclusions(false, $customization);
    }

    private function normalizeStrategyContextCategories($input, $allowed, $default) {
        $categories = $input['categories'] ?? $default;
        if (!is_array($categories)) {
            $categories = [$categories];
        }

        $selected = [];
        foreach ($categories as $category) {
            if (!is_scalar($category)) {
                continue;
            }
            $category = trim((string)$category);
            if ($category !== '' && in_array($category, $allowed, true) && !in_array($category, $selected, true)) {
                $selected[] = $category;
            }
        }

        if (empty($selected)) {
            return $default;
        }

        $ordered = [];
        foreach ($allowed as $category) {
            if (in_array($category, $selected, true)) {
                $ordered[] = $category;
            }
        }

        return $ordered;
    }

    private function normalizeStrategyContextDetail($input) {
        $detail = isset($input['detail']) && is_scalar($input['detail']) ? strtolower(trim((string)$input['detail'])) : 'standard';
        return in_array($detail, ['summary', 'standard', 'full'], true) ? $detail : 'standard';
    }

    private function normalizeStrategyContextBool($value, $default = false) {
        if ($value === null) {
            return $default;
        }
        if (is_bool($value)) {
            return $value;
        }
        if (is_scalar($value)) {
            return filter_var($value, FILTER_VALIDATE_BOOLEAN);
        }
        return $default;
    }

    private function strategyContextFormatPropertyValue($value) {
        if (is_numeric($value)) {
            $timestamp = (int)$value;
            $year = (int)date('Y', $timestamp);
            if ($year >= 1900 && $year <= 2200) {
                return date('Y-m-d H:i:s', $timestamp);
            }
        }
        return $value;
    }

    private function strategyContextFirstScalar($value) {
        if (is_array($value)) {
            foreach ($value as $item) {
                $scalar = $this->strategyContextFirstScalar($item);
                if ($scalar !== null && $scalar !== '') {
                    return $scalar;
                }
            }
            return null;
        }
        return is_scalar($value) ? $value : null;
    }

    private function strategyContextProperty($properties, $names) {
        foreach ($names as $name) {
            foreach ($properties as $key => $value) {
                if (strtolower((string)$key) === strtolower($name)) {
                    return $this->strategyContextFirstScalar($value);
                }
            }
        }
        return null;
    }

    private function strategyContextResourceProperties($resource) {
        $properties = [];
        if (!isset($resource['statuses']) || !is_array($resource['statuses'])) {
            return $properties;
        }

        foreach ($resource['statuses'] as $status) {
            if (!isset($status['group']) || !array_key_exists('value', $status)) {
                continue;
            }

            $group = $status['group'];
            $dateGroups = ['validfrom', 'validto', 'valid_from', 'valid_to', 'effectivefrom', 'effectiveto', 'effective_from', 'effective_to'];
            $value = in_array(strtolower((string)$group), $dateGroups, true) ? $this->strategyContextFormatPropertyValue($status['value']) : $status['value'];
            if (isset($properties[$group])) {
                if (!is_array($properties[$group])) {
                    $properties[$group] = [$properties[$group]];
                }
                $properties[$group][] = $value;
            } else {
                $properties[$group] = $value;
            }
        }

        return $properties;
    }

    private function strategyContextResourceLabel($resource) {
        if (isset($resource['labels']) && is_array($resource['labels'])) {
            foreach ($resource['labels'] as $label) {
                if (isset($label['value']) && is_scalar($label['value']) && trim((string)$label['value']) !== '') {
                    return (string)$label['value'];
                }
                if (is_string($label) && trim($label) !== '') {
                    return $label;
                }
            }
        }

        return isset($resource['id']) && is_scalar($resource['id']) ? (string)$resource['id'] : '';
    }

    private function strategyContextResourceSemanticTag($resource) {
        if (!isset($resource['tags']) || !is_array($resource['tags'])) {
            return null;
        }

        foreach ($resource['tags'] as $tag) {
            if (isset($tag['tag']['type']) && $tag['tag']['type'] === 'semantic' && isset($tag['tag']['name'])) {
                return $tag['tag']['name'];
            }
        }

        return null;
    }

    private function strategyContextResourceDescription($resource) {
        $fallback = null;
        if (!isset($resource['notes']) || !is_array($resource['notes'])) {
            return null;
        }

        foreach ($resource['notes'] as $note) {
            $body = $note['note']['value']['body'] ?? null;
            $predicate = $note['note']['value']['subject']['uri'] ?? null;

            if (!is_scalar($body) || trim((string)$body) === '') {
                continue;
            }

            $body = (string)$body;
            if ($fallback === null) {
                $fallback = $body;
            }

            if (in_array($predicate, [
                'http://purl.org/dc/terms/description',
                'http://rknown.com/data/DataProperty/initialDescription',
                'http://rknown.com/data/DataProperty/summary',
                'http://rknown.com/data/DataProperty/summaryUpdate'
            ], true)) {
                return $body;
            }
        }

        return $fallback;
    }

    private function normalizeStrategyStatus($status) {
        if (!is_scalar($status)) {
            return 'active';
        }

        $status = trim((string)$status);
        if ($status === '') {
            return 'active';
        }

        if (strpos($status, 'status:') === 0) {
            $status = substr($status, strlen('status:'));
        }

        return strtolower($status);
    }

    private function strategyContextBuildItem($resource, $detail) {
        $properties = $this->strategyContextResourceProperties($resource);
        $category = $this->strategyContextProperty($properties, ['strategicCategory', 'strategic_category', 'category']);
        if (!$category) {
            $category = $this->strategyContextResourceSemanticTag($resource);
        }

        $status = $this->normalizeStrategyStatus($this->strategyContextProperty($properties, ['status', 'state']));
        $item = [
            'uri' => isset($resource['id']) && is_scalar($resource['id']) ? (string)$resource['id'] : '',
            'label' => $this->strategyContextResourceLabel($resource),
            'strategicCategory' => $category,
            'status' => $status
        ];

        if ($detail === 'summary') {
            return $item;
        }

        $source = $this->strategyContextProperty($properties, ['source', 'provenanceSource', 'provenance_source']);
        $confidence = $this->strategyContextProperty($properties, ['confidence', 'provenanceConfidence', 'provenance_confidence']);
        if (is_numeric($confidence)) {
            $confidence = (float)$confidence;
        }

        $description = $this->strategyContextResourceDescription($resource);
        if ($description === null || trim((string)$description) === '') {
            $description = $this->strategyContextProperty($properties, ['summary', 'description', 'initialDescription', 'initial_description']);
        }

        $item['description'] = $description;
        $item['validFrom'] = $this->strategyContextProperty($properties, ['validFrom', 'valid_from', 'effectiveFrom', 'effective_from']);
        $item['validTo'] = $this->strategyContextProperty($properties, ['validTo', 'valid_to', 'effectiveTo', 'effective_to']);
        $item['provenance'] = [
            'source' => $source,
            'confidence' => $confidence
        ];

        if ($detail === 'full') {
            $item['relations'] = [];
            $item['alignedItems'] = [];
            $item['relatedItems'] = [];
        }

        return $item;
    }

    private function strategyContextIsCurrent($item, $inactiveStatuses) {
        if (isset($item['status']) && in_array($this->normalizeStrategyStatus($item['status']), $inactiveStatuses, true)) {
            return false;
        }

        return !isset($item['validTo']) || $item['validTo'] === null || trim((string)$item['validTo']) === '';
    }

    private function strategyContextRelationType($relatedItem) {
        $data = isset($relatedItem['data']) && is_array($relatedItem['data']) ? $relatedItem['data'] : [];
        foreach (['relationLabel', 'relationName', 'predicateLabel', 'predicateName', 'predicate', 'relation'] as $key) {
            if (isset($data[$key]) && is_scalar($data[$key]) && trim((string)$data[$key]) !== '') {
                return (string)$data[$key];
            }
        }

        return 'related';
    }

    private function strategyContextRelatedLabel($relatedItem) {
        if (isset($relatedItem['labels']) && is_array($relatedItem['labels'])) {
            foreach ($relatedItem['labels'] as $label) {
                if (isset($label['value']) && is_scalar($label['value']) && trim((string)$label['value']) !== '') {
                    return (string)$label['value'];
                }
            }
        }

        if (isset($relatedItem['label']) && is_scalar($relatedItem['label'])) {
            return (string)$relatedItem['label'];
        }

        return isset($relatedItem['resource']) && is_scalar($relatedItem['resource']) ? (string)$relatedItem['resource'] : '';
    }

    private function strategyContextRelatedStag($relatedItem) {
        if (isset($relatedItem['data']['stags']) && is_array($relatedItem['data']['stags']) && !empty($relatedItem['data']['stags'])) {
            return $relatedItem['data']['stags'][0];
        }

        return $relatedItem['stag'] ?? null;
    }

    private function strategyContextRelatedSources($relatedItem) {
        $sources = $relatedItem['relatedResource'] ?? ($relatedItem['relatedResources'] ?? null);
        if ($sources === null) {
            return [];
        }
        if (!is_array($sources)) {
            $sources = [$sources];
        }

        $normalized = [];
        foreach ($sources as $source) {
            if (is_scalar($source) && trim((string)$source) !== '') {
                $normalized[] = (string)$source;
            }
        }

        return $normalized;
    }

    private function strategyContextFetchRelatedItems($resourceUris, $scopes, $strategyCategories, $transactionalTypes) {
        if (empty($resourceUris)) {
            return [];
        }

        try {
            $related = $this->curl_get_json('related-resources', 'POST', [
                'limit' => 100,
                'resource' => $resourceUris,
                'scope' => $scopes,
                'options' => '-d'
            ]);
        } catch (\Throwable $e) {
            error_log('knowledge_base_get_strategy_context related-resources failed: ' . $e->getMessage());
            return [];
        }

        if (!is_array($related)) {
            return [];
        }

        $grouped = [];
        foreach ($related as $relatedItem) {
            if (!is_array($relatedItem)) {
                continue;
            }

            if (isset($relatedItem['data']['relationType']) && $relatedItem['data']['relationType'] !== 'Direct') {
                continue;
            }

            $targetUri = $relatedItem['resource'] ?? null;
            if (!is_scalar($targetUri) || trim((string)$targetUri) === '') {
                continue;
            }
            $targetUri = (string)$targetUri;
            $stag = $this->strategyContextRelatedStag($relatedItem);
            $entry = [
                'uri' => $targetUri,
                'label' => $this->strategyContextRelatedLabel($relatedItem),
                'type' => $stag,
                'relationType' => $this->strategyContextRelationType($relatedItem)
            ];

            foreach ($this->strategyContextRelatedSources($relatedItem) as $sourceUri) {
                if (!isset($grouped[$sourceUri])) {
                    $grouped[$sourceUri] = [
                        'relations' => [],
                        'alignedItems' => [],
                        'relatedItems' => []
                    ];
                }

                if (in_array($stag, $strategyCategories, true)) {
                    $grouped[$sourceUri]['relations'][] = $entry;
                } else if (in_array($stag, $transactionalTypes, true)) {
                    $grouped[$sourceUri]['alignedItems'][] = $entry;
                } else {
                    $grouped[$sourceUri]['relatedItems'][] = $entry;
                }
            }
        }

        return $grouped;
    }

    function buildKnowledgeBaseStrategyContext($input, $scopes, $customization = null) {
        $c = $this->resolveCustomization($customization);
        $allowedCategories = $c->strategicCategoryIds();
        $declaredStatuses = array_merge($c->openStatusIds(), $c->closedStatusIds());

        $categories = $this->normalizeStrategyContextCategories($input, $allowedCategories, $c->defaultStrategyCategoryIds());
        $detail = $this->normalizeStrategyContextDetail($input);
        $includeHistorical = $this->normalizeStrategyContextBool($input['includeHistorical'] ?? null, false);
        $notStatuses = $includeHistorical
            ? ['deleted']
            : array_values(array_intersect(self::STRATEGY_FETCH_EXCLUDED, array_merge($declaredStatuses, ['deleted'])));
        $inactiveStatuses = array_values(array_intersect(self::STRATEGY_INACTIVE, array_merge($declaredStatuses, ['deleted'])));

        $resourceUris = $this->listResources($scopes, $c->strategyCarrierTypeIds(), $notStatuses, 500);
        if ($this->lastError !== null) {
            return $this->strategyContextFailure('Failed to list strategy items');
        }
        if (!is_array($resourceUris)) {
            $resourceUris = [];
        }

        // getResources() batches under the backend's 100-URI cap and returns NULL
        // if any batch fails. That fails the whole call: a partial or empty
        // strategy would be indistinguishable from "no strategy defined".
        $resources = $this->getResources($resourceUris, $scopes);
        if (!is_array($resources)) {
            return $this->strategyContextFailure('Failed to fetch strategy items');
        }

        $items = [];
        foreach ($categories as $category) {
            $items[$category] = [];
        }

        $itemUris = [];
        foreach ($resources as $resource) {
            if (!is_array($resource)) {
                continue;
            }

            $standardItem = $this->strategyContextBuildItem($resource, 'standard');
            if (!in_array($standardItem['strategicCategory'], $categories, true)) {
                continue;
            }

            if (!$includeHistorical && !$this->strategyContextIsCurrent($standardItem, $inactiveStatuses)) {
                continue;
            }

            $item = $detail === 'standard' ? $standardItem : $this->strategyContextBuildItem($resource, $detail);
            $items[$item['strategicCategory']][] = $item;
            if (!empty($item['uri'])) {
                $itemUris[] = $item['uri'];
            }
        }

        if ($detail === 'full' && !empty($items)) {
            $relatedByUri = $this->strategyContextFetchRelatedItems($itemUris, $scopes, $allowedCategories, $c->itemTypeIds('transactional'));
            foreach ($items as &$categoryItems) {
                foreach ($categoryItems as &$item) {
                    if (isset($relatedByUri[$item['uri']])) {
                        $item['relations'] = $relatedByUri[$item['uri']]['relations'];
                        $item['alignedItems'] = $relatedByUri[$item['uri']]['alignedItems'];
                        $item['relatedItems'] = $relatedByUri[$item['uri']]['relatedItems'];
                    }
                }
                unset($item);
            }
            unset($categoryItems);
        }

        $categoryCounts = [];
        $totalItems = 0;
        foreach ($categories as $category) {
            $categoryCounts[$category] = count($items[$category]);
            $totalItems += $categoryCounts[$category];
        }

        return [
            'type' => 'KnowledgeBaseStrategyContext',
            'description' => 'Long-term strategic context from the knowledge graph.',
            'scope' => $scopes,
            'filters' => [
                'categories' => $categories,
                'detail' => $detail,
                'includeHistorical' => $includeHistorical,
                'notRequested' => array_values(array_diff($allowedCategories, $categories))
            ],
            'summary' => [
                'totalItems' => $totalItems,
                'categoryCounts' => $categoryCounts
            ],
            'items' => $items
        ];
    }
	
	function getActiveItems($stags = [], $scopes = [], $debug = false, $includeHistory = false, $customization = null) {
        $notStatuses = $this->activeItemExclusions($includeHistory, $customization);
        $response = $this->getResourceDetails($this->listResources($scopes, $stags, $notStatuses, 100, $debug), $scopes, $debug);
        return $response;
    }

    function getDescribedItemsFromText($text, $stags = [], $scopes = [], $notStatuses = [], $limit = 40, $debug = false) {
        $response = $this->getResourceDetails($this->getResourcesFromText($text, $scopes, $stags, $notStatuses, $limit, $debug), $scopes, $debug);
        return $response;
    }

    /**
     * Fulltext listing with an explicit sort directive (`-created`, `-modified`, `+created`, ...).
     * Same filters and error recording as listResources(); returns resource URIs in backend
     * order, [] on failure (getLastError() set).
     */
    function listResourcesSorted($scopes = [], $stags = [], $notStatuses = [], $limit = 100, $sort = null) {
        $requestPart = 'resources/fulltext?text&limit=' . (int)$limit . '&locale=en';
        foreach ($scopes as $scope) {
            $requestPart .= '&scope=' . urlencode($scope);
        }
        foreach ($stags as $stag) {
            $requestPart .= '&stag=' . urlencode($stag);
        }
        foreach ($notStatuses as $status) {
            $requestPart .= '&status=!status:' . urlencode($status);
        }
        if (is_string($sort) && $sort !== '') {
            $requestPart .= '&sort=' . urlencode($sort);
        }
        $response = $this->curl_get_json($requestPart);
        $resourceUrls = [];
        if (is_array($response)) {
            foreach ($response as $item) {
                if (isset($item['resource'])) {
                    $resourceUrls[] = $item['resource'];
                }
            }
        }
        return $resourceUrls;
    }

    /** Raw similarity hits ({resourceUri, snippet, similarity, rrfScore}) in backend rank order; [] on failure. */
    function getSimilarResources($text, $scopes = [], $stags = [], $notStatuses = [], $limit = 40) {
        $statusFilters = [];
        foreach ($notStatuses as $status) {
            $statusFilters[] = '!status:' . $status;
        }
        $response = $this->curl_get_json('similar-resources-from-text', 'POST', [
            'text' => $text,
            'scope' => $scopes,
            'stag' => $stags,
            'status' => $statusFilters,
            'limit' => $limit
        ]);
        $hits = [];
        if (is_array($response)) {
            foreach ($response as $hit) {
                if (is_array($hit) && isset($hit['resourceUri'])) {
                    $hits[] = $hit;
                }
            }
        }
        return $hits;
    }

    /**
     * Raw descriptions plus typed direct neighbours for up to RESOURCES_BATCH_MAX URIs, in one
     * related-resources call whose limit scales with the batch (relatedFetchLimit). Returns
     * ['resources'          => described resources in backend order,
     *  'related'            => [uri => [['uri' => ..., 'label' => ..., 'type' => <stag>], ...]],
     *  'relatedUnavailable' => described URIs whose neighbours could not be fetched, in order].
     * A failed describe returns ['resources' => [], 'related' => [], 'relatedUnavailable' => []] with
     * getLastError() set.
     * Falls back to per-item related calls (limit 200) when the batch call fails or groups nothing. The
     * fallback stops at the first failed call - transport-level (httpCode 0) or non-2xx - and keeps the
     * neighbours fetched before it: that URI and every one after it go under relatedUnavailable, so an
     * outage costs one timeout per tool call instead of one per item.
     * Callers must treat a failure as `getLastError() !== null && empty(resources)`: a failed related
     * fetch leaves lastError set while the resources are complete, and shows in relatedUnavailable.
     */
    function describeWithRelated($resourceUrls = [], $scopes = []) {
        $resources = $this->getResources($resourceUrls, $scopes);
        if (!is_array($resources) || $this->lastError !== null) {
            return ['resources' => [], 'related' => [], 'relatedUnavailable' => []];
        }
        $uris = [];
        foreach ($resources as $resource) {
            if (is_array($resource) && isset($resource['id'])) {
                $uris[] = $resource['id'];
            }
        }
        $related = [];
        $unavailable = [];
        if (!empty($uris)) {
            try {
                $grouped = $this->getBatchRelatedResources($uris, $scopes, false, self::relatedFetchLimit(count($uris)));
            } catch (Throwable $e) {
                $grouped = []; // already logged inside getBatchRelatedResources
            }
            if (empty($grouped) || !$this->isValidBatchRelatedResponse($grouped, $uris)) {
                $grouped = [];
                foreach ($uris as $i => $uri) {
                    $this->lastError = null; // getRelatedResources only records failures: clear the batch call's first
                    $neighbours = $this->getRelatedResources($uri, $scopes, 200);
                    if ($this->lastError !== null) {
                        // transport-level (httpCode 0) or non-2xx: the remaining calls would fail the same way
                        $unavailable = array_slice($uris, $i);
                        break;
                    }
                    $grouped[$uri] = $neighbours;
                    usleep(100000);
                }
            }
            foreach ($grouped as $source => $neighbours) {
                $related[$source] = [];
                foreach ((array)$neighbours as $neighbour) {
                    if (!empty($neighbour['label'])) {
                        $related[$source][] = ['uri' => $neighbour['uri'], 'label' => $neighbour['label'], 'type' => $neighbour['stag']];
                    }
                }
            }
        }
        return ['resources' => $resources, 'related' => $related, 'relatedUnavailable' => $unavailable];
    }
}
