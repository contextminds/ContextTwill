from models import graph_pb2 as _graph_pb2
from models import graphViewer_pb2 as _graphViewer_pb2
from models import user_pb2 as _user_pb2
from models import folder_pb2 as _folder_pb2
from models import scope_pb2 as _scope_pb2
from models import workspace_pb2 as _workspace_pb2
from models import permissions_pb2 as _permissions_pb2
from models.data import concept_pb2 as _concept_pb2
from models.data import path_pb2 as _path_pb2
from models.data import tag_pb2 as _tag_pb2
from models.rdf import model_pb2 as _model_pb2
from models.rdf import tripleItem_pb2 as _tripleItem_pb2
from models.rdf import triple_pb2 as _triple_pb2
from models import boosted_pb2 as _boosted_pb2
from models.data import status_pb2 as _status_pb2
from google.protobuf import empty_pb2 as _empty_pb2
from google.protobuf.internal import containers as _containers
from google.protobuf.internal import enum_type_wrapper as _enum_type_wrapper
from google.protobuf import descriptor as _descriptor
from google.protobuf import message as _message
from collections.abc import Iterable as _Iterable, Mapping as _Mapping
from typing import ClassVar as _ClassVar, Optional as _Optional, Union as _Union

DESCRIPTOR: _descriptor.FileDescriptor

class RelatedNodesSortByType(int, metaclass=_enum_type_wrapper.EnumTypeWrapper):
    __slots__ = ()
    RELATED_NODES_SORT_BY_SCORE: _ClassVar[RelatedNodesSortByType]
    RELATED_NODES_SORT_BY_CREATED: _ClassVar[RelatedNodesSortByType]
    RELATED_NODES_SORT_BY_MODIFIED: _ClassVar[RelatedNodesSortByType]

class FulltextSortByType(int, metaclass=_enum_type_wrapper.EnumTypeWrapper):
    __slots__ = ()
    FULLTEXT_SORT_BY_RELEVANCE: _ClassVar[FulltextSortByType]
    FULLTEXT_SORT_BY_SCORE: _ClassVar[FulltextSortByType]
    FULLTEXT_SORT_BY_CREATED: _ClassVar[FulltextSortByType]
    FULLTEXT_SORT_BY_MODIFIED: _ClassVar[FulltextSortByType]
RELATED_NODES_SORT_BY_SCORE: RelatedNodesSortByType
RELATED_NODES_SORT_BY_CREATED: RelatedNodesSortByType
RELATED_NODES_SORT_BY_MODIFIED: RelatedNodesSortByType
FULLTEXT_SORT_BY_RELEVANCE: FulltextSortByType
FULLTEXT_SORT_BY_SCORE: FulltextSortByType
FULLTEXT_SORT_BY_CREATED: FulltextSortByType
FULLTEXT_SORT_BY_MODIFIED: FulltextSortByType

class ResolveSameAsResourcesRequest(_message.Message):
    __slots__ = ("user", "permissions", "scope", "sources", "target", "newLabel")
    USER_FIELD_NUMBER: _ClassVar[int]
    PERMISSIONS_FIELD_NUMBER: _ClassVar[int]
    SCOPE_FIELD_NUMBER: _ClassVar[int]
    SOURCES_FIELD_NUMBER: _ClassVar[int]
    TARGET_FIELD_NUMBER: _ClassVar[int]
    NEWLABEL_FIELD_NUMBER: _ClassVar[int]
    user: _user_pb2.User
    permissions: _permissions_pb2.Permissions
    scope: _scope_pb2.Scope
    sources: _containers.RepeatedScalarFieldContainer[str]
    target: str
    newLabel: str
    def __init__(self, user: _Optional[_Union[_user_pb2.User, _Mapping]] = ..., permissions: _Optional[_Union[_permissions_pb2.Permissions, _Mapping]] = ..., scope: _Optional[_Union[_scope_pb2.Scope, _Mapping]] = ..., sources: _Optional[_Iterable[str]] = ..., target: _Optional[str] = ..., newLabel: _Optional[str] = ...) -> None: ...

class GraphUpdateRequest(_message.Message):
    __slots__ = ("graph", "hasIsPrivate", "isPrivate", "hasViewers", "viewers", "hasName", "name")
    GRAPH_FIELD_NUMBER: _ClassVar[int]
    HASISPRIVATE_FIELD_NUMBER: _ClassVar[int]
    ISPRIVATE_FIELD_NUMBER: _ClassVar[int]
    HASVIEWERS_FIELD_NUMBER: _ClassVar[int]
    VIEWERS_FIELD_NUMBER: _ClassVar[int]
    HASNAME_FIELD_NUMBER: _ClassVar[int]
    NAME_FIELD_NUMBER: _ClassVar[int]
    graph: _graph_pb2.Graph
    hasIsPrivate: bool
    isPrivate: bool
    hasViewers: bool
    viewers: _containers.RepeatedCompositeFieldContainer[_graphViewer_pb2.GraphViewer]
    hasName: bool
    name: str
    def __init__(self, graph: _Optional[_Union[_graph_pb2.Graph, _Mapping]] = ..., hasIsPrivate: bool = ..., isPrivate: bool = ..., hasViewers: bool = ..., viewers: _Optional[_Iterable[_Union[_graphViewer_pb2.GraphViewer, _Mapping]]] = ..., hasName: bool = ..., name: _Optional[str] = ...) -> None: ...

class GraphTransferOwnershipRequest(_message.Message):
    __slots__ = ("graph", "user")
    GRAPH_FIELD_NUMBER: _ClassVar[int]
    USER_FIELD_NUMBER: _ClassVar[int]
    graph: _graph_pb2.Graph
    user: _user_pb2.User
    def __init__(self, graph: _Optional[_Union[_graph_pb2.Graph, _Mapping]] = ..., user: _Optional[_Union[_user_pb2.User, _Mapping]] = ...) -> None: ...

class DataCopyToRequest(_message.Message):
    __slots__ = ("user", "ids", "target")
    class IdsCouple(_message.Message):
        __slots__ = ("source", "target")
        SOURCE_FIELD_NUMBER: _ClassVar[int]
        TARGET_FIELD_NUMBER: _ClassVar[int]
        source: str
        target: str
        def __init__(self, source: _Optional[str] = ..., target: _Optional[str] = ...) -> None: ...
    USER_FIELD_NUMBER: _ClassVar[int]
    IDS_FIELD_NUMBER: _ClassVar[int]
    TARGET_FIELD_NUMBER: _ClassVar[int]
    user: _user_pb2.User
    ids: _containers.RepeatedCompositeFieldContainer[DataCopyToRequest.IdsCouple]
    target: WorkspaceOrFolder
    def __init__(self, user: _Optional[_Union[_user_pb2.User, _Mapping]] = ..., ids: _Optional[_Iterable[_Union[DataCopyToRequest.IdsCouple, _Mapping]]] = ..., target: _Optional[_Union[WorkspaceOrFolder, _Mapping]] = ...) -> None: ...

class WorkspaceOrFolder(_message.Message):
    __slots__ = ("workspace", "folder")
    WORKSPACE_FIELD_NUMBER: _ClassVar[int]
    FOLDER_FIELD_NUMBER: _ClassVar[int]
    workspace: _workspace_pb2.Workspace
    folder: _folder_pb2.Folder
    def __init__(self, workspace: _Optional[_Union[_workspace_pb2.Workspace, _Mapping]] = ..., folder: _Optional[_Union[_folder_pb2.Folder, _Mapping]] = ...) -> None: ...

class DataInsertGraphDataRequest(_message.Message):
    __slots__ = ("graph", "data", "waitForIndexing")
    GRAPH_FIELD_NUMBER: _ClassVar[int]
    DATA_FIELD_NUMBER: _ClassVar[int]
    WAITFORINDEXING_FIELD_NUMBER: _ClassVar[int]
    graph: _graph_pb2.Graph
    data: _model_pb2.Model
    waitForIndexing: bool
    def __init__(self, graph: _Optional[_Union[_graph_pb2.Graph, _Mapping]] = ..., data: _Optional[_Union[_model_pb2.Model, _Mapping]] = ..., waitForIndexing: bool = ...) -> None: ...

class DataDescribeResourceRequest(_message.Message):
    __slots__ = ("user", "resources", "scopes", "permissions")
    USER_FIELD_NUMBER: _ClassVar[int]
    RESOURCES_FIELD_NUMBER: _ClassVar[int]
    SCOPES_FIELD_NUMBER: _ClassVar[int]
    PERMISSIONS_FIELD_NUMBER: _ClassVar[int]
    user: _user_pb2.User
    resources: _containers.RepeatedScalarFieldContainer[str]
    scopes: _containers.RepeatedCompositeFieldContainer[_scope_pb2.Scope]
    permissions: _permissions_pb2.Permissions
    def __init__(self, user: _Optional[_Union[_user_pb2.User, _Mapping]] = ..., resources: _Optional[_Iterable[str]] = ..., scopes: _Optional[_Iterable[_Union[_scope_pb2.Scope, _Mapping]]] = ..., permissions: _Optional[_Union[_permissions_pb2.Permissions, _Mapping]] = ...) -> None: ...

class DataDescribeResourceReply(_message.Message):
    __slots__ = ("describedResources",)
    DESCRIBEDRESOURCES_FIELD_NUMBER: _ClassVar[int]
    describedResources: _containers.RepeatedCompositeFieldContainer[_concept_pb2.DescribedConcept]
    def __init__(self, describedResources: _Optional[_Iterable[_Union[_concept_pb2.DescribedConcept, _Mapping]]] = ...) -> None: ...

class DataRelatedTypesRequest(_message.Message):
    __slots__ = ("relatedNodesRequest", "fulltextRequest")
    RELATEDNODESREQUEST_FIELD_NUMBER: _ClassVar[int]
    FULLTEXTREQUEST_FIELD_NUMBER: _ClassVar[int]
    relatedNodesRequest: DataRelatedNodesRequest
    fulltextRequest: DataFulltextRequest
    def __init__(self, relatedNodesRequest: _Optional[_Union[DataRelatedNodesRequest, _Mapping]] = ..., fulltextRequest: _Optional[_Union[DataFulltextRequest, _Mapping]] = ...) -> None: ...

class RelatedNodesSortBy(_message.Message):
    __slots__ = ("type", "desc")
    TYPE_FIELD_NUMBER: _ClassVar[int]
    DESC_FIELD_NUMBER: _ClassVar[int]
    type: RelatedNodesSortByType
    desc: bool
    def __init__(self, type: _Optional[_Union[RelatedNodesSortByType, str]] = ..., desc: bool = ...) -> None: ...

class DataRelatedNodesRequest(_message.Message):
    __slots__ = ("user", "resources", "boostingResources", "types", "notTypes", "limit", "scopes", "permissions", "options", "sort")
    USER_FIELD_NUMBER: _ClassVar[int]
    RESOURCES_FIELD_NUMBER: _ClassVar[int]
    BOOSTINGRESOURCES_FIELD_NUMBER: _ClassVar[int]
    TYPES_FIELD_NUMBER: _ClassVar[int]
    NOTTYPES_FIELD_NUMBER: _ClassVar[int]
    LIMIT_FIELD_NUMBER: _ClassVar[int]
    SCOPES_FIELD_NUMBER: _ClassVar[int]
    PERMISSIONS_FIELD_NUMBER: _ClassVar[int]
    OPTIONS_FIELD_NUMBER: _ClassVar[int]
    SORT_FIELD_NUMBER: _ClassVar[int]
    user: _user_pb2.User
    resources: _containers.RepeatedCompositeFieldContainer[_boosted_pb2.BoostedString]
    boostingResources: _containers.RepeatedCompositeFieldContainer[_path_pb2.BoostingResource]
    types: _containers.RepeatedCompositeFieldContainer[_tag_pb2.Tag]
    notTypes: _containers.RepeatedCompositeFieldContainer[_tag_pb2.Tag]
    limit: int
    scopes: _containers.RepeatedCompositeFieldContainer[_scope_pb2.Scope]
    permissions: _permissions_pb2.Permissions
    options: _containers.RepeatedScalarFieldContainer[str]
    sort: _containers.RepeatedCompositeFieldContainer[RelatedNodesSortBy]
    def __init__(self, user: _Optional[_Union[_user_pb2.User, _Mapping]] = ..., resources: _Optional[_Iterable[_Union[_boosted_pb2.BoostedString, _Mapping]]] = ..., boostingResources: _Optional[_Iterable[_Union[_path_pb2.BoostingResource, _Mapping]]] = ..., types: _Optional[_Iterable[_Union[_tag_pb2.Tag, _Mapping]]] = ..., notTypes: _Optional[_Iterable[_Union[_tag_pb2.Tag, _Mapping]]] = ..., limit: _Optional[int] = ..., scopes: _Optional[_Iterable[_Union[_scope_pb2.Scope, _Mapping]]] = ..., permissions: _Optional[_Union[_permissions_pb2.Permissions, _Mapping]] = ..., options: _Optional[_Iterable[str]] = ..., sort: _Optional[_Iterable[_Union[RelatedNodesSortBy, _Mapping]]] = ...) -> None: ...

class DataRelatedTypesReply(_message.Message):
    __slots__ = ("relatedTypes",)
    RELATEDTYPES_FIELD_NUMBER: _ClassVar[int]
    relatedTypes: _containers.RepeatedCompositeFieldContainer[_path_pb2.PathRelatedType]
    def __init__(self, relatedTypes: _Optional[_Iterable[_Union[_path_pb2.PathRelatedType, _Mapping]]] = ...) -> None: ...

class DataRelatedNodesReply(_message.Message):
    __slots__ = ("relatedNodes",)
    RELATEDNODES_FIELD_NUMBER: _ClassVar[int]
    relatedNodes: _containers.RepeatedCompositeFieldContainer[_path_pb2.PathRelatedNode]
    def __init__(self, relatedNodes: _Optional[_Iterable[_Union[_path_pb2.PathRelatedNode, _Mapping]]] = ...) -> None: ...

class DataPathsRequest(_message.Message):
    __slots__ = ("user", "graphResources", "exclude", "limit", "scopes", "permissions")
    USER_FIELD_NUMBER: _ClassVar[int]
    GRAPHRESOURCES_FIELD_NUMBER: _ClassVar[int]
    EXCLUDE_FIELD_NUMBER: _ClassVar[int]
    LIMIT_FIELD_NUMBER: _ClassVar[int]
    SCOPES_FIELD_NUMBER: _ClassVar[int]
    PERMISSIONS_FIELD_NUMBER: _ClassVar[int]
    user: _user_pb2.User
    graphResources: _containers.RepeatedScalarFieldContainer[str]
    exclude: _containers.RepeatedCompositeFieldContainer[_triple_pb2.TripleString]
    limit: int
    scopes: _containers.RepeatedCompositeFieldContainer[_scope_pb2.Scope]
    permissions: _permissions_pb2.Permissions
    def __init__(self, user: _Optional[_Union[_user_pb2.User, _Mapping]] = ..., graphResources: _Optional[_Iterable[str]] = ..., exclude: _Optional[_Iterable[_Union[_triple_pb2.TripleString, _Mapping]]] = ..., limit: _Optional[int] = ..., scopes: _Optional[_Iterable[_Union[_scope_pb2.Scope, _Mapping]]] = ..., permissions: _Optional[_Union[_permissions_pb2.Permissions, _Mapping]] = ...) -> None: ...

class FulltextSortBy(_message.Message):
    __slots__ = ("type", "desc")
    TYPE_FIELD_NUMBER: _ClassVar[int]
    DESC_FIELD_NUMBER: _ClassVar[int]
    type: FulltextSortByType
    desc: bool
    def __init__(self, type: _Optional[_Union[FulltextSortByType, str]] = ..., desc: bool = ...) -> None: ...

class DataFulltextRequest(_message.Message):
    __slots__ = ("user", "text", "limit", "scopes", "tags", "notTags", "statusFilter", "timestampFilter", "permissions", "sort")
    USER_FIELD_NUMBER: _ClassVar[int]
    TEXT_FIELD_NUMBER: _ClassVar[int]
    LIMIT_FIELD_NUMBER: _ClassVar[int]
    SCOPES_FIELD_NUMBER: _ClassVar[int]
    TAGS_FIELD_NUMBER: _ClassVar[int]
    NOTTAGS_FIELD_NUMBER: _ClassVar[int]
    STATUSFILTER_FIELD_NUMBER: _ClassVar[int]
    TIMESTAMPFILTER_FIELD_NUMBER: _ClassVar[int]
    PERMISSIONS_FIELD_NUMBER: _ClassVar[int]
    SORT_FIELD_NUMBER: _ClassVar[int]
    user: _user_pb2.User
    text: str
    limit: int
    scopes: _containers.RepeatedCompositeFieldContainer[_scope_pb2.Scope]
    tags: _containers.RepeatedCompositeFieldContainer[_tag_pb2.Tag]
    notTags: _containers.RepeatedCompositeFieldContainer[_tag_pb2.Tag]
    statusFilter: _containers.RepeatedCompositeFieldContainer[_status_pb2.GroupStatusFilter]
    timestampFilter: _containers.RepeatedCompositeFieldContainer[_concept_pb2.TimestampFilter]
    permissions: _permissions_pb2.Permissions
    sort: _containers.RepeatedCompositeFieldContainer[FulltextSortBy]
    def __init__(self, user: _Optional[_Union[_user_pb2.User, _Mapping]] = ..., text: _Optional[str] = ..., limit: _Optional[int] = ..., scopes: _Optional[_Iterable[_Union[_scope_pb2.Scope, _Mapping]]] = ..., tags: _Optional[_Iterable[_Union[_tag_pb2.Tag, _Mapping]]] = ..., notTags: _Optional[_Iterable[_Union[_tag_pb2.Tag, _Mapping]]] = ..., statusFilter: _Optional[_Iterable[_Union[_status_pb2.GroupStatusFilter, _Mapping]]] = ..., timestampFilter: _Optional[_Iterable[_Union[_concept_pb2.TimestampFilter, _Mapping]]] = ..., permissions: _Optional[_Union[_permissions_pb2.Permissions, _Mapping]] = ..., sort: _Optional[_Iterable[_Union[FulltextSortBy, _Mapping]]] = ...) -> None: ...

class DataFulltextReply(_message.Message):
    __slots__ = ("concepts",)
    CONCEPTS_FIELD_NUMBER: _ClassVar[int]
    concepts: _containers.RepeatedCompositeFieldContainer[FulltextResultItem]
    def __init__(self, concepts: _Optional[_Iterable[_Union[FulltextResultItem, _Mapping]]] = ...) -> None: ...

class FulltextResultItem(_message.Message):
    __slots__ = ("resource", "labels", "scopes", "tags", "score")
    RESOURCE_FIELD_NUMBER: _ClassVar[int]
    LABELS_FIELD_NUMBER: _ClassVar[int]
    SCOPES_FIELD_NUMBER: _ClassVar[int]
    TAGS_FIELD_NUMBER: _ClassVar[int]
    SCORE_FIELD_NUMBER: _ClassVar[int]
    resource: _tripleItem_pb2.TripleItemPrefixedUri
    labels: _containers.RepeatedCompositeFieldContainer[_tripleItem_pb2.TripleItemText]
    scopes: _containers.RepeatedCompositeFieldContainer[_scope_pb2.Scope]
    tags: _containers.RepeatedCompositeFieldContainer[_tag_pb2.Tag]
    score: float
    def __init__(self, resource: _Optional[_Union[_tripleItem_pb2.TripleItemPrefixedUri, _Mapping]] = ..., labels: _Optional[_Iterable[_Union[_tripleItem_pb2.TripleItemText, _Mapping]]] = ..., scopes: _Optional[_Iterable[_Union[_scope_pb2.Scope, _Mapping]]] = ..., tags: _Optional[_Iterable[_Union[_tag_pb2.Tag, _Mapping]]] = ..., score: _Optional[float] = ...) -> None: ...

class FolderAddGraphRequest(_message.Message):
    __slots__ = ("graph", "folder")
    GRAPH_FIELD_NUMBER: _ClassVar[int]
    FOLDER_FIELD_NUMBER: _ClassVar[int]
    graph: _graph_pb2.Graph
    folder: _folder_pb2.Folder
    def __init__(self, graph: _Optional[_Union[_graph_pb2.Graph, _Mapping]] = ..., folder: _Optional[_Union[_folder_pb2.Folder, _Mapping]] = ...) -> None: ...

class FolderRemoveGraphRequest(_message.Message):
    __slots__ = ("graph", "folder")
    GRAPH_FIELD_NUMBER: _ClassVar[int]
    FOLDER_FIELD_NUMBER: _ClassVar[int]
    graph: _graph_pb2.Graph
    folder: _folder_pb2.Folder
    def __init__(self, graph: _Optional[_Union[_graph_pb2.Graph, _Mapping]] = ..., folder: _Optional[_Union[_folder_pb2.Folder, _Mapping]] = ...) -> None: ...

class UpdateReply(_message.Message):
    __slots__ = ("success",)
    SUCCESS_FIELD_NUMBER: _ClassVar[int]
    success: bool
    def __init__(self, success: bool = ...) -> None: ...
