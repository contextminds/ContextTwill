<?php
// GENERATED CODE -- DO NOT EDIT!

namespace Org\Rknown\Backend\Core\Protobuf\Services;

/**
 */
class MlServiceClient extends \Grpc\BaseStub {

    /**
     * @param string $hostname hostname
     * @param array $opts channel options
     * @param \Grpc\Channel $channel (optional) re-use channel object
     */
    public function __construct($hostname, $opts, $channel = null) {
        parent::__construct($hostname, $opts, $channel);
    }

    /**
     * @param \Org\Rknown\Backend\Core\Protobuf\Services\DeleteFolderRequest $argument input argument
     * @param array $metadata metadata
     * @param array $options call options
     * @return \Google\Protobuf\GPBEmpty
     */
    public function DeleteFolder(\Org\Rknown\Backend\Core\Protobuf\Services\DeleteFolderRequest $argument,
      $metadata = [], $options = []) {
        return $this->_simpleRequest('/org.rknown.backend.core.protobuf.services.MlService/DeleteFolder',
        $argument,
        ['\Google\Protobuf\GPBEmpty', 'decode'],
        $metadata, $options);
    }

    /**
     * @param \Org\Rknown\Backend\Core\Protobuf\Services\DeleteWorkspaceRequest $argument input argument
     * @param array $metadata metadata
     * @param array $options call options
     * @return \Google\Protobuf\GPBEmpty
     */
    public function DeleteWorkspace(\Org\Rknown\Backend\Core\Protobuf\Services\DeleteWorkspaceRequest $argument,
      $metadata = [], $options = []) {
        return $this->_simpleRequest('/org.rknown.backend.core.protobuf.services.MlService/DeleteWorkspace',
        $argument,
        ['\Google\Protobuf\GPBEmpty', 'decode'],
        $metadata, $options);
    }

    /**
     * @param array $metadata metadata
     * @param array $options call options
     * @return \Org\Rknown\Backend\Core\Protobuf\Services\UpdateResourceReply
     */
    public function UpdateResource($metadata = [], $options = []) {
        return $this->_clientStreamRequest('/org.rknown.backend.core.protobuf.services.MlService/UpdateResource',
        ['\Org\Rknown\Backend\Core\Protobuf\Services\UpdateResourceReply','decode'],
        $metadata, $options);
    }

    /**
     * @param \Org\Rknown\Backend\Core\Protobuf\Services\DocToGraphRequest $argument input argument
     * @param array $metadata metadata
     * @param array $options call options
     * @return \Org\Rknown\Backend\Core\Protobuf\Services\DocToGraphReply
     */
    public function DocToGraph(\Org\Rknown\Backend\Core\Protobuf\Services\DocToGraphRequest $argument,
      $metadata = [], $options = []) {
        return $this->_simpleRequest('/org.rknown.backend.core.protobuf.services.MlService/DocToGraph',
        $argument,
        ['\Org\Rknown\Backend\Core\Protobuf\Services\DocToGraphReply', 'decode'],
        $metadata, $options);
    }

    /**
     * @param \Org\Rknown\Backend\Core\Protobuf\Services\DocToGraphStatusRequest $argument input argument
     * @param array $metadata metadata
     * @param array $options call options
     * @return \Org\Rknown\Backend\Core\Protobuf\Services\DocToGraphStatusReply
     */
    public function DocToGraphStatus(\Org\Rknown\Backend\Core\Protobuf\Services\DocToGraphStatusRequest $argument,
      $metadata = [], $options = []) {
        return $this->_simpleRequest('/org.rknown.backend.core.protobuf.services.MlService/DocToGraphStatus',
        $argument,
        ['\Org\Rknown\Backend\Core\Protobuf\Services\DocToGraphStatusReply', 'decode'],
        $metadata, $options);
    }

    /**
     * @param \Org\Rknown\Backend\Core\Protobuf\Services\MapResourcesRequest $argument input argument
     * @param array $metadata metadata
     * @param array $options call options
     * @return \Org\Rknown\Backend\Core\Protobuf\Services\MapResourcesReply
     */
    public function MapResources(\Org\Rknown\Backend\Core\Protobuf\Services\MapResourcesRequest $argument,
      $metadata = [], $options = []) {
        return $this->_simpleRequest('/org.rknown.backend.core.protobuf.services.MlService/MapResources',
        $argument,
        ['\Org\Rknown\Backend\Core\Protobuf\Services\MapResourcesReply', 'decode'],
        $metadata, $options);
    }

    /**
     * @param \Org\Rknown\Backend\Core\Protobuf\Services\GetSimilarResourcesRequest $argument input argument
     * @param array $metadata metadata
     * @param array $options call options
     * @return \Org\Rknown\Backend\Core\Protobuf\Services\GetSimilarResourcesReply
     */
    public function GetSimilarResources(\Org\Rknown\Backend\Core\Protobuf\Services\GetSimilarResourcesRequest $argument,
      $metadata = [], $options = []) {
        return $this->_simpleRequest('/org.rknown.backend.core.protobuf.services.MlService/GetSimilarResources',
        $argument,
        ['\Org\Rknown\Backend\Core\Protobuf\Services\GetSimilarResourcesReply', 'decode'],
        $metadata, $options);
    }

    /**
     * @param \Org\Rknown\Backend\Core\Protobuf\Services\CompressDocumentRequest $argument input argument
     * @param array $metadata metadata
     * @param array $options call options
     * @return \Org\Rknown\Backend\Core\Protobuf\Services\CompressDocumentReply
     */
    public function CompressDocument(\Org\Rknown\Backend\Core\Protobuf\Services\CompressDocumentRequest $argument,
      $metadata = [], $options = []) {
        return $this->_serverStreamRequest('/org.rknown.backend.core.protobuf.services.MlService/CompressDocument',
        $argument,
        ['\Org\Rknown\Backend\Core\Protobuf\Services\CompressDocumentReply', 'decode'],
        $metadata, $options);
    }

    /**
     * @param array $metadata metadata
     * @param array $options call options
     * @return \Org\Rknown\Backend\Core\Protobuf\Services\CompressDocumentReply
     */
    public function MergeTextsAndCompress($metadata = [], $options = []) {
        return $this->_bidiRequest('/org.rknown.backend.core.protobuf.services.MlService/MergeTextsAndCompress',
        ['\Org\Rknown\Backend\Core\Protobuf\Services\CompressDocumentReply','decode'],
        $metadata, $options);
    }

}
