<?php
// GENERATED CODE -- DO NOT EDIT!

namespace Org\Rknown\Backend\Core\Protobuf\Services;

/**
 */
class EmbeddingServiceClient extends \Grpc\BaseStub {

    /**
     * @param string $hostname hostname
     * @param array $opts channel options
     * @param \Grpc\Channel $channel (optional) re-use channel object
     */
    public function __construct($hostname, $opts, $channel = null) {
        parent::__construct($hostname, $opts, $channel);
    }

    /**
     * @param \Org\Rknown\Backend\Core\Protobuf\Services\EncodeTextRequest $argument input argument
     * @param array $metadata metadata
     * @param array $options call options
     * @return \Org\Rknown\Backend\Core\Protobuf\Services\EncodeTextReply
     */
    public function EncodeText(\Org\Rknown\Backend\Core\Protobuf\Services\EncodeTextRequest $argument,
      $metadata = [], $options = []) {
        return $this->_simpleRequest('/org.rknown.backend.core.protobuf.services.EmbeddingService/EncodeText',
        $argument,
        ['\Org\Rknown\Backend\Core\Protobuf\Services\EncodeTextReply', 'decode'],
        $metadata, $options);
    }

    /**
     * @param \Org\Rknown\Backend\Core\Protobuf\Services\DocToEmbeddingsRequest $argument input argument
     * @param array $metadata metadata
     * @param array $options call options
     * @return \Org\Rknown\Backend\Core\Protobuf\Services\DocToEmbeddingsReply
     */
    public function DocToEmbeddings(\Org\Rknown\Backend\Core\Protobuf\Services\DocToEmbeddingsRequest $argument,
      $metadata = [], $options = []) {
        return $this->_simpleRequest('/org.rknown.backend.core.protobuf.services.EmbeddingService/DocToEmbeddings',
        $argument,
        ['\Org\Rknown\Backend\Core\Protobuf\Services\DocToEmbeddingsReply', 'decode'],
        $metadata, $options);
    }

}
