<?php
// GENERATED CODE -- DO NOT EDIT!

namespace Org\Rknown\Backend\Core\Protobuf\Services;

/**
 */
class SlaServiceClient extends \Grpc\BaseStub {

    /**
     * @param string $hostname hostname
     * @param array $opts channel options
     * @param \Grpc\Channel $channel (optional) re-use channel object
     */
    public function __construct($hostname, $opts, $channel = null) {
        parent::__construct($hostname, $opts, $channel);
    }

    /**
     * @param \Org\Rknown\Backend\Core\Protobuf\Models\Sla\Entity $argument input argument
     * @param array $metadata metadata
     * @param array $options call options
     * @return \Org\Rknown\Backend\Core\Protobuf\Services\SubscriptionReply
     */
    public function Subscription(\Org\Rknown\Backend\Core\Protobuf\Models\Sla\Entity $argument,
      $metadata = [], $options = []) {
        return $this->_simpleRequest('/org.rknown.backend.core.protobuf.services.SlaService/Subscription',
        $argument,
        ['\Org\Rknown\Backend\Core\Protobuf\Services\SubscriptionReply', 'decode'],
        $metadata, $options);
    }

    /**
     * @param \Org\Rknown\Backend\Core\Protobuf\Models\Sla\Entity $argument input argument
     * @param array $metadata metadata
     * @param array $options call options
     * @return \Org\Rknown\Backend\Core\Protobuf\Models\Sla\EntityCounters
     */
    public function Restrictions(\Org\Rknown\Backend\Core\Protobuf\Models\Sla\Entity $argument,
      $metadata = [], $options = []) {
        return $this->_simpleRequest('/org.rknown.backend.core.protobuf.services.SlaService/Restrictions',
        $argument,
        ['\Org\Rknown\Backend\Core\Protobuf\Models\Sla\EntityCounters', 'decode'],
        $metadata, $options);
    }

    /**
     * @param \Org\Rknown\Backend\Core\Protobuf\Services\AccumulateRequest $argument input argument
     * @param array $metadata metadata
     * @param array $options call options
     * @return \Google\Protobuf\GPBEmpty
     */
    public function Accumulate(\Org\Rknown\Backend\Core\Protobuf\Services\AccumulateRequest $argument,
      $metadata = [], $options = []) {
        return $this->_simpleRequest('/org.rknown.backend.core.protobuf.services.SlaService/Accumulate',
        $argument,
        ['\Google\Protobuf\GPBEmpty', 'decode'],
        $metadata, $options);
    }

    /**
     * @param \Org\Rknown\Backend\Core\Protobuf\Models\Sla\Event $argument input argument
     * @param array $metadata metadata
     * @param array $options call options
     * @return \Org\Rknown\Backend\Core\Protobuf\Services\AskForEventReply
     */
    public function AskForEvent(\Org\Rknown\Backend\Core\Protobuf\Models\Sla\Event $argument,
      $metadata = [], $options = []) {
        return $this->_simpleRequest('/org.rknown.backend.core.protobuf.services.SlaService/AskForEvent',
        $argument,
        ['\Org\Rknown\Backend\Core\Protobuf\Services\AskForEventReply', 'decode'],
        $metadata, $options);
    }

    /**
     * @param \Org\Rknown\Backend\Core\Protobuf\Models\Sla\Event $argument input argument
     * @param array $metadata metadata
     * @param array $options call options
     * @return \Google\Protobuf\GPBEmpty
     */
    public function EventPerformed(\Org\Rknown\Backend\Core\Protobuf\Models\Sla\Event $argument,
      $metadata = [], $options = []) {
        return $this->_simpleRequest('/org.rknown.backend.core.protobuf.services.SlaService/EventPerformed',
        $argument,
        ['\Google\Protobuf\GPBEmpty', 'decode'],
        $metadata, $options);
    }

    /**
     * @param \Org\Rknown\Backend\Core\Protobuf\Services\PurchaseRequest $argument input argument
     * @param array $metadata metadata
     * @param array $options call options
     * @return \Google\Protobuf\GPBEmpty
     */
    public function Purchase(\Org\Rknown\Backend\Core\Protobuf\Services\PurchaseRequest $argument,
      $metadata = [], $options = []) {
        return $this->_simpleRequest('/org.rknown.backend.core.protobuf.services.SlaService/Purchase',
        $argument,
        ['\Google\Protobuf\GPBEmpty', 'decode'],
        $metadata, $options);
    }

    /**
     * @param \Org\Rknown\Backend\Core\Protobuf\Services\RevalidateRequest $argument input argument
     * @param array $metadata metadata
     * @param array $options call options
     * @return \Google\Protobuf\GPBEmpty
     */
    public function Revalidate(\Org\Rknown\Backend\Core\Protobuf\Services\RevalidateRequest $argument,
      $metadata = [], $options = []) {
        return $this->_simpleRequest('/org.rknown.backend.core.protobuf.services.SlaService/Revalidate',
        $argument,
        ['\Google\Protobuf\GPBEmpty', 'decode'],
        $metadata, $options);
    }

    /**
     * @param \Org\Rknown\Backend\Core\Protobuf\Services\RegisterRequest $argument input argument
     * @param array $metadata metadata
     * @param array $options call options
     * @return \Google\Protobuf\GPBEmpty
     */
    public function Register(\Org\Rknown\Backend\Core\Protobuf\Services\RegisterRequest $argument,
      $metadata = [], $options = []) {
        return $this->_simpleRequest('/org.rknown.backend.core.protobuf.services.SlaService/Register',
        $argument,
        ['\Google\Protobuf\GPBEmpty', 'decode'],
        $metadata, $options);
    }

    /**
     * @param \Org\Rknown\Backend\Core\Protobuf\Services\CancelAllSubscriptionsRequest $argument input argument
     * @param array $metadata metadata
     * @param array $options call options
     * @return \Google\Protobuf\GPBEmpty
     */
    public function CancelAllSubscriptions(\Org\Rknown\Backend\Core\Protobuf\Services\CancelAllSubscriptionsRequest $argument,
      $metadata = [], $options = []) {
        return $this->_simpleRequest('/org.rknown.backend.core.protobuf.services.SlaService/CancelAllSubscriptions',
        $argument,
        ['\Google\Protobuf\GPBEmpty', 'decode'],
        $metadata, $options);
    }

    /**
     * @param \Org\Rknown\Backend\Core\Protobuf\Models\Sla\Entity $argument input argument
     * @param array $metadata metadata
     * @param array $options call options
     * @return \Google\Protobuf\GPBEmpty
     */
    public function DeleteEntity(\Org\Rknown\Backend\Core\Protobuf\Models\Sla\Entity $argument,
      $metadata = [], $options = []) {
        return $this->_simpleRequest('/org.rknown.backend.core.protobuf.services.SlaService/DeleteEntity',
        $argument,
        ['\Google\Protobuf\GPBEmpty', 'decode'],
        $metadata, $options);
    }

}
