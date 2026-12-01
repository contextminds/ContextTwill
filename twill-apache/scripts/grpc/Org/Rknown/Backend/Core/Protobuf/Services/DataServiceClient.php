<?php
// GENERATED CODE -- DO NOT EDIT!

namespace Org\Rknown\Backend\Core\Protobuf\Services;

/**
 */
class DataServiceClient extends \Grpc\BaseStub {

    /**
     * @param string $hostname hostname
     * @param array $opts channel options
     * @param \Grpc\Channel $channel (optional) re-use channel object
     */
    public function __construct($hostname, $opts, $channel = null) {
        parent::__construct($hostname, $opts, $channel);
    }

    /**
     * @param \Org\Rknown\Backend\Core\Protobuf\Services\GraphUpdateRequest $argument input argument
     * @param array $metadata metadata
     * @param array $options call options
     * @return \Google\Protobuf\GPBEmpty
     */
    public function GraphUpdate(\Org\Rknown\Backend\Core\Protobuf\Services\GraphUpdateRequest $argument,
      $metadata = [], $options = []) {
        return $this->_simpleRequest('/org.rknown.backend.core.protobuf.services.DataService/GraphUpdate',
        $argument,
        ['\Google\Protobuf\GPBEmpty', 'decode'],
        $metadata, $options);
    }

    /**
     * @param \Org\Rknown\Backend\Core\Protobuf\Models\Graph $argument input argument
     * @param array $metadata metadata
     * @param array $options call options
     * @return \Google\Protobuf\GPBEmpty
     */
    public function GraphDelete(\Org\Rknown\Backend\Core\Protobuf\Models\Graph $argument,
      $metadata = [], $options = []) {
        return $this->_simpleRequest('/org.rknown.backend.core.protobuf.services.DataService/GraphDelete',
        $argument,
        ['\Google\Protobuf\GPBEmpty', 'decode'],
        $metadata, $options);
    }

    /**
     * @param \Org\Rknown\Backend\Core\Protobuf\Services\GraphTransferOwnershipRequest $argument input argument
     * @param array $metadata metadata
     * @param array $options call options
     * @return \Google\Protobuf\GPBEmpty
     */
    public function GraphTransferOwnership(\Org\Rknown\Backend\Core\Protobuf\Services\GraphTransferOwnershipRequest $argument,
      $metadata = [], $options = []) {
        return $this->_simpleRequest('/org.rknown.backend.core.protobuf.services.DataService/GraphTransferOwnership',
        $argument,
        ['\Google\Protobuf\GPBEmpty', 'decode'],
        $metadata, $options);
    }

    /**
     * @param \Org\Rknown\Backend\Core\Protobuf\Services\DataCopyToRequest $argument input argument
     * @param array $metadata metadata
     * @param array $options call options
     * @return \Google\Protobuf\GPBEmpty
     */
    public function DataCopyTo(\Org\Rknown\Backend\Core\Protobuf\Services\DataCopyToRequest $argument,
      $metadata = [], $options = []) {
        return $this->_simpleRequest('/org.rknown.backend.core.protobuf.services.DataService/DataCopyTo',
        $argument,
        ['\Google\Protobuf\GPBEmpty', 'decode'],
        $metadata, $options);
    }

    /**
     * @param \Org\Rknown\Backend\Core\Protobuf\Services\DataInsertGraphDataRequest $argument input argument
     * @param array $metadata metadata
     * @param array $options call options
     * @return \Google\Protobuf\GPBEmpty
     */
    public function DataInsertGraphData(\Org\Rknown\Backend\Core\Protobuf\Services\DataInsertGraphDataRequest $argument,
      $metadata = [], $options = []) {
        return $this->_simpleRequest('/org.rknown.backend.core.protobuf.services.DataService/DataInsertGraphData',
        $argument,
        ['\Google\Protobuf\GPBEmpty', 'decode'],
        $metadata, $options);
    }

    /**
     * @param \Org\Rknown\Backend\Core\Protobuf\Models\Graph $argument input argument
     * @param array $metadata metadata
     * @param array $options call options
     * @return \Org\Rknown\Backend\Core\Protobuf\Models\Rdf\Model
     */
    public function DataGet(\Org\Rknown\Backend\Core\Protobuf\Models\Graph $argument,
      $metadata = [], $options = []) {
        return $this->_simpleRequest('/org.rknown.backend.core.protobuf.services.DataService/DataGet',
        $argument,
        ['\Org\Rknown\Backend\Core\Protobuf\Models\Rdf\Model', 'decode'],
        $metadata, $options);
    }

    /**
     * @param \Org\Rknown\Backend\Core\Protobuf\Services\DataDescribeResourceRequest $argument input argument
     * @param array $metadata metadata
     * @param array $options call options
     * @return \Org\Rknown\Backend\Core\Protobuf\Services\DataDescribeResourceReply
     */
    public function DataDescribeResource(\Org\Rknown\Backend\Core\Protobuf\Services\DataDescribeResourceRequest $argument,
      $metadata = [], $options = []) {
        return $this->_simpleRequest('/org.rknown.backend.core.protobuf.services.DataService/DataDescribeResource',
        $argument,
        ['\Org\Rknown\Backend\Core\Protobuf\Services\DataDescribeResourceReply', 'decode'],
        $metadata, $options);
    }

    /**
     * @param \Org\Rknown\Backend\Core\Protobuf\Services\DataRelatedNodesRequest $argument input argument
     * @param array $metadata metadata
     * @param array $options call options
     * @return \Org\Rknown\Backend\Core\Protobuf\Services\DataRelatedNodesReply
     */
    public function DataRelatedNodes(\Org\Rknown\Backend\Core\Protobuf\Services\DataRelatedNodesRequest $argument,
      $metadata = [], $options = []) {
        return $this->_simpleRequest('/org.rknown.backend.core.protobuf.services.DataService/DataRelatedNodes',
        $argument,
        ['\Org\Rknown\Backend\Core\Protobuf\Services\DataRelatedNodesReply', 'decode'],
        $metadata, $options);
    }

    /**
     * @param \Org\Rknown\Backend\Core\Protobuf\Services\DataRelatedTypesRequest $argument input argument
     * @param array $metadata metadata
     * @param array $options call options
     * @return \Org\Rknown\Backend\Core\Protobuf\Services\DataRelatedTypesReply
     */
    public function DataRelatedTypes(\Org\Rknown\Backend\Core\Protobuf\Services\DataRelatedTypesRequest $argument,
      $metadata = [], $options = []) {
        return $this->_simpleRequest('/org.rknown.backend.core.protobuf.services.DataService/DataRelatedTypes',
        $argument,
        ['\Org\Rknown\Backend\Core\Protobuf\Services\DataRelatedTypesReply', 'decode'],
        $metadata, $options);
    }

    /**
     * @param \Org\Rknown\Backend\Core\Protobuf\Services\DataPathsRequest $argument input argument
     * @param array $metadata metadata
     * @param array $options call options
     * @return \Org\Rknown\Backend\Core\Protobuf\Models\Data\DirectPath
     */
    public function DataPaths(\Org\Rknown\Backend\Core\Protobuf\Services\DataPathsRequest $argument,
      $metadata = [], $options = []) {
        return $this->_serverStreamRequest('/org.rknown.backend.core.protobuf.services.DataService/DataPaths',
        $argument,
        ['\Org\Rknown\Backend\Core\Protobuf\Models\Data\DirectPath', 'decode'],
        $metadata, $options);
    }

    /**
     * @param \Org\Rknown\Backend\Core\Protobuf\Services\DataFulltextRequest $argument input argument
     * @param array $metadata metadata
     * @param array $options call options
     * @return \Org\Rknown\Backend\Core\Protobuf\Services\DataFulltextReply
     */
    public function DataFulltext(\Org\Rknown\Backend\Core\Protobuf\Services\DataFulltextRequest $argument,
      $metadata = [], $options = []) {
        return $this->_simpleRequest('/org.rknown.backend.core.protobuf.services.DataService/DataFulltext',
        $argument,
        ['\Org\Rknown\Backend\Core\Protobuf\Services\DataFulltextReply', 'decode'],
        $metadata, $options);
    }

    /**
     * @param \Org\Rknown\Backend\Core\Protobuf\Models\Workspace $argument input argument
     * @param array $metadata metadata
     * @param array $options call options
     * @return \Google\Protobuf\GPBEmpty
     */
    public function WorkspaceDelete(\Org\Rknown\Backend\Core\Protobuf\Models\Workspace $argument,
      $metadata = [], $options = []) {
        return $this->_simpleRequest('/org.rknown.backend.core.protobuf.services.DataService/WorkspaceDelete',
        $argument,
        ['\Google\Protobuf\GPBEmpty', 'decode'],
        $metadata, $options);
    }

    /**
     * @param \Org\Rknown\Backend\Core\Protobuf\Services\FolderAddGraphRequest $argument input argument
     * @param array $metadata metadata
     * @param array $options call options
     * @return \Google\Protobuf\GPBEmpty
     */
    public function FolderAddGraph(\Org\Rknown\Backend\Core\Protobuf\Services\FolderAddGraphRequest $argument,
      $metadata = [], $options = []) {
        return $this->_simpleRequest('/org.rknown.backend.core.protobuf.services.DataService/FolderAddGraph',
        $argument,
        ['\Google\Protobuf\GPBEmpty', 'decode'],
        $metadata, $options);
    }

    /**
     * @param \Org\Rknown\Backend\Core\Protobuf\Services\FolderRemoveGraphRequest $argument input argument
     * @param array $metadata metadata
     * @param array $options call options
     * @return \Google\Protobuf\GPBEmpty
     */
    public function FolderRemoveGraph(\Org\Rknown\Backend\Core\Protobuf\Services\FolderRemoveGraphRequest $argument,
      $metadata = [], $options = []) {
        return $this->_simpleRequest('/org.rknown.backend.core.protobuf.services.DataService/FolderRemoveGraph',
        $argument,
        ['\Google\Protobuf\GPBEmpty', 'decode'],
        $metadata, $options);
    }

    /**
     * @param \Org\Rknown\Backend\Core\Protobuf\Models\Folder $argument input argument
     * @param array $metadata metadata
     * @param array $options call options
     * @return \Google\Protobuf\GPBEmpty
     */
    public function FolderDelete(\Org\Rknown\Backend\Core\Protobuf\Models\Folder $argument,
      $metadata = [], $options = []) {
        return $this->_simpleRequest('/org.rknown.backend.core.protobuf.services.DataService/FolderDelete',
        $argument,
        ['\Google\Protobuf\GPBEmpty', 'decode'],
        $metadata, $options);
    }

    /**
     * @param \Google\Protobuf\GPBEmpty $argument input argument
     * @param array $metadata metadata
     * @param array $options call options
     * @return \Org\Rknown\Backend\Core\Protobuf\Services\UpdateReply
     */
    public function Update(\Google\Protobuf\GPBEmpty $argument,
      $metadata = [], $options = []) {
        return $this->_simpleRequest('/org.rknown.backend.core.protobuf.services.DataService/Update',
        $argument,
        ['\Org\Rknown\Backend\Core\Protobuf\Services\UpdateReply', 'decode'],
        $metadata, $options);
    }

    /**
     * @param \Org\Rknown\Backend\Core\Protobuf\Services\ResolveSameAsResourcesRequest $argument input argument
     * @param array $metadata metadata
     * @param array $options call options
     * @return \Google\Protobuf\GPBEmpty
     */
    public function ResolveSameAsResources(\Org\Rknown\Backend\Core\Protobuf\Services\ResolveSameAsResourcesRequest $argument,
      $metadata = [], $options = []) {
        return $this->_simpleRequest('/org.rknown.backend.core.protobuf.services.DataService/ResolveSameAsResources',
        $argument,
        ['\Google\Protobuf\GPBEmpty', 'decode'],
        $metadata, $options);
    }

}
