<?php
error_reporting(E_ALL ^ E_DEPRECATED);

require_once 'vendor/autoload.php';
use Nette\Caching\Cache;
require_once 'settings.php';
require_once 'cm_backend_client.php';

class CMSLAClient {

    private $service_name;
    private Cache $userid_cache;
    private bool $debug;
    private $last_restrictions;
    /**
     * @var mixed|null
     */
    private $user_id;
    private int $user_level;
    private $token;

    private $cm_backend_client;

    function __construct($service_name, $debug = false, bool $authenticate = true) {
		global $settings;
//		$this->sla_cache = new Cache($storage, 'Sla Counters');
		$this->service_name = $service_name;
		$this->user_level = 0;
        $this->debug = $debug;
//		$this->limits = $limits;


		$this->user_id = null;
        if (!$authenticate) return;
        $storage = new Nette\Caching\Storages\FileStorage(sys_get_temp_dir());
        $this->userid_cache = new Cache($storage, 'User Ids');
		$auth = self::resolveAuthorizationHeader(
			function_exists('apache_request_headers') ? (apache_request_headers() ?: []) : [],
			$_SERVER
		);

		if ($auth) {
            $this->validateTokenAndStoreId($auth);
		}
	}

    /**
     * Find the Authorization header value regardless of the header-name
     * casing the client used — HTTP/2 delivers all header names lowercase,
     * so a case-sensitive lookup silently misses valid tokens. Falls back to
     * the CGI/FastCGI $_SERVER vars for SAPIs without apache_request_headers().
     * Returns null when no Authorization value is present. Every caller that
     * pre-checks the header before constructing CMSLAClient must use this
     * same resolver, or the two views of the request can disagree.
     */
    static function resolveAuthorizationHeader($headers, $server) {
        foreach ((array)$headers as $name => $value) {
            if (strcasecmp((string)$name, 'Authorization') === 0 && $value !== '') return $value;
        }
        if (!empty($server['HTTP_AUTHORIZATION'])) return $server['HTTP_AUTHORIZATION'];
        if (!empty($server['REDIRECT_HTTP_AUTHORIZATION'])) return $server['REDIRECT_HTTP_AUTHORIZATION'];
        return null;
    }

    private function initBackendClient($token, bool $logResponseErrors = true) {
        global $settings;
        $cm = new CM_Backend($settings, $logResponseErrors);
        $cm->setUserToken($token);
        $this->cm_backend_client = $cm;
        return $cm;
    }

    /** Resolve the caller without extending the validity of a cached identity. */
    static function authenticateUncached(string $serviceName, string $authorization): ?self {
        $client = new self($serviceName, false, false);
        $backend = $client->initBackendClient($authorization, false);
        $userId = $backend->getUserId();
        $failure = $backend->getLastError();
        if (in_array($failure['httpCode'] ?? null, [401, 403], true)) {
            return null;
        }
        if ($failure !== null || !$userId) {
            throw new RuntimeException('Could not verify Twill credentials.');
        }
        $client->token = $authorization;
        $client->user_id = $userId;
        $client->user_level = 1;
        return $client;
    }

    function getIdFromBackend($token) {
        return $this->initBackendClient($token)->getUserId();
    }

    function getBackendClient() {
        return $this->cm_backend_client;
    }

    function validateTokenAndStoreId($token) {
        $this->user_level = 1;
        $this->user_id = $this->userid_cache->load($token);
        $this->token = $token;
        if(!$this->user_id) {
            $this->user_id = $this->getIdFromBackend($token);
        } else {
            $this->initBackendClient($token);
        }
        if(!$this->user_id) {
            if($_SERVER['REQUEST_METHOD']!='OPTIONS') http_response_code(401);
            die("Unauthorized");
        } else {
            $this->userid_cache->save($token, $this->user_id, [
                $this->userid_cache::EXPIRE => '1 hour',
            ]);
        }
    }

	function getKey() {
		return $this->user_id.'__'.$this->service_name;
	}

    function getUserId() {
        return $this->user_id;
    }

    function getUserToken() {
        return str_replace("Bearer ", '', $this->token);
    }

    function dummySlaValidateAndIncrement() {
        if ($this->user_id) return true;
        else return false;
    }

    // switched to dummy because of errors
    function validateSlaAndIncrement($incrementSize = 1) {
        return true;
    }
    function validateSlaAndIncrementReal($incrementSize = 1) {
        global $settings;
		if(isset($settings['debug']) && $settings['debug']) return $this->dummySlaValidateAndIncrement();

        $host = $settings['sla_service'];

        $client = new Org\Rknown\Backend\Core\Protobuf\Services\SlaServiceClient($host, [
            'credentials' => Grpc\ChannelCredentials::createInsecure()
        ]);

//ENTITY - user, workspace or ip
        $entity = null;
        if ($this->user_level > 0) {
            $entityUser = new Org\Rknown\Backend\Core\Protobuf\Models\Sla\EntityUser();
            $entityUser->setId($this->user_id);
            $entity = new Org\Rknown\Backend\Core\Protobuf\Models\Sla\Entity();
            $entity->setUser($entityUser);
        } else {
            $entityUser = new Org\Rknown\Backend\Core\Protobuf\Models\Sla\EntityIp();
            $entityUser->setId($this->user_id);
            $entity = new Org\Rknown\Backend\Core\Protobuf\Models\Sla\Entity();
            $entity->setIp($entityUser);
        }

        list($response, $status) = $client->AskForEvent((new Org\Rknown\Backend\Core\Protobuf\Models\Sla\Event())->setId($this->service_name)->setEntity($entity))->wait();
        if ($response && $response->getIsValid()) {
			if ($incrementSize == 1) $client->EventPerformed((new Org\Rknown\Backend\Core\Protobuf\Models\Sla\Event())->setId($this->service_name)->setEntity($entity))->wait();
			else list($accResponse, $accStatus) = $client->Accumulate((new Org\Rknown\Backend\Core\Protobuf\Services\AccumulateRequest())->setEntity($entity)->setAccumulatedUnits([(new Org\Rknown\Backend\Core\Protobuf\Models\Sla\AccumulatedUnits())->setDelta((new Org\Rknown\Backend\Core\Protobuf\Models\Sla\AccumulatedUnitsDelta())->setId($this->service_name.'Requests')->setDelta($incrementSize))]))->wait();
		}

        if($this->debug) {
            echo "<h3>cm_sla.php</h3>";
            echo "client id $this->user_id, $this->user_level";
        }

        $this->last_restrictions = $response ? $response->getEventRestrictions() : null;

        return ($response && $response->getIsValid()) ? true : false;
    }

    function getLastRestrictions() {
        return $this->last_restrictions;
    }

    function dieWith402() {
        if($_SERVER['REQUEST_METHOD']!='OPTIONS') http_response_code(402);
        die('You ran out of allowed credits for this time period');
    }
}

class RequestCache {

	private $cache;

	function __construct($namespace) {
		$storage = new Nette\Caching\Storages\FileStorage(sys_get_temp_dir());
		$this->cache = new Cache($storage, $namespace);
	}
	
	function get($key) {
		return $this->cache->load($key);
	}
	
	function set($key, $value, $duration) {
		$this->cache->save($key, $value, [
			$this->cache::EXPIRE => $duration,
		]);
	}

    function clean() {
        $this->cache->clean([
            $this->cache::All => true,
        ]);
    }
}
	
	


