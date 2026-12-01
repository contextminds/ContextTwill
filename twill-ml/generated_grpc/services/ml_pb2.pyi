import datetime

from models.data import tag_pb2 as _tag_pb2
from models import user_pb2 as _user_pb2
from models import permissions_pb2 as _permissions_pb2
from models import scope_pb2 as _scope_pb2
from models import utils_pb2 as _utils_pb2
from models.ml import kg_pb2 as _kg_pb2
from models.ml import task_pb2 as _task_pb2
from models.data import status_pb2 as _status_pb2
from models.data import concept_pb2 as _concept_pb2
from google.protobuf import empty_pb2 as _empty_pb2
from google.protobuf import timestamp_pb2 as _timestamp_pb2
from google.protobuf.internal import containers as _containers
from google.protobuf import descriptor as _descriptor
from google.protobuf import message as _message
from collections.abc import Iterable as _Iterable, Mapping as _Mapping
from typing import ClassVar as _ClassVar, Optional as _Optional, Union as _Union

DESCRIPTOR: _descriptor.FileDescriptor

class MapResourcesRequest(_message.Message):
    __slots__ = ("kg", "user", "permissions", "scopes", "graphId", "resources", "options")
    KG_FIELD_NUMBER: _ClassVar[int]
    USER_FIELD_NUMBER: _ClassVar[int]
    PERMISSIONS_FIELD_NUMBER: _ClassVar[int]
    SCOPES_FIELD_NUMBER: _ClassVar[int]
    GRAPHID_FIELD_NUMBER: _ClassVar[int]
    RESOURCES_FIELD_NUMBER: _ClassVar[int]
    OPTIONS_FIELD_NUMBER: _ClassVar[int]
    kg: _kg_pb2.Kg
    user: _user_pb2.User
    permissions: _permissions_pb2.Permissions
    scopes: _containers.RepeatedCompositeFieldContainer[_scope_pb2.Scope]
    graphId: str
    resources: _containers.RepeatedCompositeFieldContainer[_kg_pb2.KgId]
    options: str
    def __init__(self, kg: _Optional[_Union[_kg_pb2.Kg, _Mapping]] = ..., user: _Optional[_Union[_user_pb2.User, _Mapping]] = ..., permissions: _Optional[_Union[_permissions_pb2.Permissions, _Mapping]] = ..., scopes: _Optional[_Iterable[_Union[_scope_pb2.Scope, _Mapping]]] = ..., graphId: _Optional[str] = ..., resources: _Optional[_Iterable[_Union[_kg_pb2.KgId, _Mapping]]] = ..., options: _Optional[str] = ...) -> None: ...

class ResourceMapping(_message.Message):
    __slots__ = ("sourceId", "targetUri", "targetLabel")
    SOURCEID_FIELD_NUMBER: _ClassVar[int]
    TARGETURI_FIELD_NUMBER: _ClassVar[int]
    TARGETLABEL_FIELD_NUMBER: _ClassVar[int]
    sourceId: _kg_pb2.KgId
    targetUri: str
    targetLabel: str
    def __init__(self, sourceId: _Optional[_Union[_kg_pb2.KgId, _Mapping]] = ..., targetUri: _Optional[str] = ..., targetLabel: _Optional[str] = ...) -> None: ...

class MapResourcesReply(_message.Message):
    __slots__ = ("mappedResources",)
    MAPPEDRESOURCES_FIELD_NUMBER: _ClassVar[int]
    mappedResources: _containers.RepeatedCompositeFieldContainer[ResourceMapping]
    def __init__(self, mappedResources: _Optional[_Iterable[_Union[ResourceMapping, _Mapping]]] = ...) -> None: ...

class DocToGraphStatusRequest(_message.Message):
    __slots__ = ("taskId",)
    TASKID_FIELD_NUMBER: _ClassVar[int]
    taskId: str
    def __init__(self, taskId: _Optional[str] = ...) -> None: ...

class DocToGraphResult(_message.Message):
    __slots__ = ("kg", "summary")
    KG_FIELD_NUMBER: _ClassVar[int]
    SUMMARY_FIELD_NUMBER: _ClassVar[int]
    kg: _kg_pb2.Kg
    summary: str
    def __init__(self, kg: _Optional[_Union[_kg_pb2.Kg, _Mapping]] = ..., summary: _Optional[str] = ...) -> None: ...

class DocToGraphStatusReply(_message.Message):
    __slots__ = ("taskInfo", "finishedAt", "result")
    TASKINFO_FIELD_NUMBER: _ClassVar[int]
    FINISHEDAT_FIELD_NUMBER: _ClassVar[int]
    RESULT_FIELD_NUMBER: _ClassVar[int]
    taskInfo: _task_pb2.TaskInfo
    finishedAt: _timestamp_pb2.Timestamp
    result: DocToGraphResult
    def __init__(self, taskInfo: _Optional[_Union[_task_pb2.TaskInfo, _Mapping]] = ..., finishedAt: _Optional[_Union[datetime.datetime, _timestamp_pb2.Timestamp, _Mapping]] = ..., result: _Optional[_Union[DocToGraphResult, _Mapping]] = ...) -> None: ...

class DocToGraphRequest(_message.Message):
    __slots__ = ("text", "s3_file", "user", "permissions", "scopes", "mapping", "options")
    TEXT_FIELD_NUMBER: _ClassVar[int]
    S3_FILE_FIELD_NUMBER: _ClassVar[int]
    USER_FIELD_NUMBER: _ClassVar[int]
    PERMISSIONS_FIELD_NUMBER: _ClassVar[int]
    SCOPES_FIELD_NUMBER: _ClassVar[int]
    MAPPING_FIELD_NUMBER: _ClassVar[int]
    OPTIONS_FIELD_NUMBER: _ClassVar[int]
    text: str
    s3_file: str
    user: _user_pb2.User
    permissions: _permissions_pb2.Permissions
    scopes: _containers.RepeatedCompositeFieldContainer[_scope_pb2.Scope]
    mapping: bool
    options: str
    def __init__(self, text: _Optional[str] = ..., s3_file: _Optional[str] = ..., user: _Optional[_Union[_user_pb2.User, _Mapping]] = ..., permissions: _Optional[_Union[_permissions_pb2.Permissions, _Mapping]] = ..., scopes: _Optional[_Iterable[_Union[_scope_pb2.Scope, _Mapping]]] = ..., mapping: bool = ..., options: _Optional[str] = ...) -> None: ...

class DocToGraphReply(_message.Message):
    __slots__ = ("taskId",)
    TASKID_FIELD_NUMBER: _ClassVar[int]
    taskId: str
    def __init__(self, taskId: _Optional[str] = ...) -> None: ...

class CompressDocumentRequest(_message.Message):
    __slots__ = ("s3_file", "maxOutputTokens", "options")
    S3_FILE_FIELD_NUMBER: _ClassVar[int]
    MAXOUTPUTTOKENS_FIELD_NUMBER: _ClassVar[int]
    OPTIONS_FIELD_NUMBER: _ClassVar[int]
    s3_file: str
    maxOutputTokens: int
    options: str
    def __init__(self, s3_file: _Optional[str] = ..., maxOutputTokens: _Optional[int] = ..., options: _Optional[str] = ...) -> None: ...

class CompressDocumentReply(_message.Message):
    __slots__ = ("chunk",)
    CHUNK_FIELD_NUMBER: _ClassVar[int]
    chunk: bytes
    def __init__(self, chunk: _Optional[bytes] = ...) -> None: ...

class MergeTextsAndCompressHeader(_message.Message):
    __slots__ = ("maxOutputTokens", "options")
    MAXOUTPUTTOKENS_FIELD_NUMBER: _ClassVar[int]
    OPTIONS_FIELD_NUMBER: _ClassVar[int]
    maxOutputTokens: int
    options: str
    def __init__(self, maxOutputTokens: _Optional[int] = ..., options: _Optional[str] = ...) -> None: ...

class MergeTextsAndCompressBody(_message.Message):
    __slots__ = ("documentIndex", "chunk")
    DOCUMENTINDEX_FIELD_NUMBER: _ClassVar[int]
    CHUNK_FIELD_NUMBER: _ClassVar[int]
    documentIndex: int
    chunk: bytes
    def __init__(self, documentIndex: _Optional[int] = ..., chunk: _Optional[bytes] = ...) -> None: ...

class MergeTextsAndCompressRequest(_message.Message):
    __slots__ = ("header", "body")
    HEADER_FIELD_NUMBER: _ClassVar[int]
    BODY_FIELD_NUMBER: _ClassVar[int]
    header: MergeTextsAndCompressHeader
    body: MergeTextsAndCompressBody
    def __init__(self, header: _Optional[_Union[MergeTextsAndCompressHeader, _Mapping]] = ..., body: _Optional[_Union[MergeTextsAndCompressBody, _Mapping]] = ...) -> None: ...

class DeleteGraphRequest(_message.Message):
    __slots__ = ("graphId",)
    GRAPHID_FIELD_NUMBER: _ClassVar[int]
    graphId: str
    def __init__(self, graphId: _Optional[str] = ...) -> None: ...

class DeleteFolderRequest(_message.Message):
    __slots__ = ("workspaceId", "folderId")
    WORKSPACEID_FIELD_NUMBER: _ClassVar[int]
    FOLDERID_FIELD_NUMBER: _ClassVar[int]
    workspaceId: str
    folderId: str
    def __init__(self, workspaceId: _Optional[str] = ..., folderId: _Optional[str] = ...) -> None: ...

class DeleteWorkspaceRequest(_message.Message):
    __slots__ = ("workspaceId",)
    WORKSPACEID_FIELD_NUMBER: _ClassVar[int]
    workspaceId: str
    def __init__(self, workspaceId: _Optional[str] = ...) -> None: ...

class UpdateResourceReply(_message.Message):
    __slots__ = ("ok", "error")
    OK_FIELD_NUMBER: _ClassVar[int]
    ERROR_FIELD_NUMBER: _ClassVar[int]
    ok: _empty_pb2.Empty
    error: _utils_pb2.Error
    def __init__(self, ok: _Optional[_Union[_empty_pb2.Empty, _Mapping]] = ..., error: _Optional[_Union[_utils_pb2.Error, _Mapping]] = ...) -> None: ...

class UpdateResourceRequest(_message.Message):
    __slots__ = ("resource_uri", "updated", "deleted")
    RESOURCE_URI_FIELD_NUMBER: _ClassVar[int]
    UPDATED_FIELD_NUMBER: _ClassVar[int]
    DELETED_FIELD_NUMBER: _ClassVar[int]
    resource_uri: str
    updated: DataUpdateResourceRequest
    deleted: bool
    def __init__(self, resource_uri: _Optional[str] = ..., updated: _Optional[_Union[DataUpdateResourceRequest, _Mapping]] = ..., deleted: bool = ...) -> None: ...

class DataUpdateResourceRequest(_message.Message):
    __slots__ = ("labels", "notes", "tags", "statuses", "createdAt", "lastModified", "graphs", "owners", "viewers", "workspaces", "folders", "private")
    LABELS_FIELD_NUMBER: _ClassVar[int]
    NOTES_FIELD_NUMBER: _ClassVar[int]
    TAGS_FIELD_NUMBER: _ClassVar[int]
    STATUSES_FIELD_NUMBER: _ClassVar[int]
    CREATEDAT_FIELD_NUMBER: _ClassVar[int]
    LASTMODIFIED_FIELD_NUMBER: _ClassVar[int]
    GRAPHS_FIELD_NUMBER: _ClassVar[int]
    OWNERS_FIELD_NUMBER: _ClassVar[int]
    VIEWERS_FIELD_NUMBER: _ClassVar[int]
    WORKSPACES_FIELD_NUMBER: _ClassVar[int]
    FOLDERS_FIELD_NUMBER: _ClassVar[int]
    PRIVATE_FIELD_NUMBER: _ClassVar[int]
    labels: _containers.RepeatedScalarFieldContainer[str]
    notes: _containers.RepeatedScalarFieldContainer[str]
    tags: _containers.RepeatedCompositeFieldContainer[_tag_pb2.Tag]
    statuses: _containers.RepeatedCompositeFieldContainer[_status_pb2.Status]
    createdAt: _timestamp_pb2.Timestamp
    lastModified: _timestamp_pb2.Timestamp
    graphs: _containers.RepeatedScalarFieldContainer[str]
    owners: _containers.RepeatedScalarFieldContainer[str]
    viewers: _containers.RepeatedScalarFieldContainer[str]
    workspaces: _containers.RepeatedScalarFieldContainer[str]
    folders: _containers.RepeatedScalarFieldContainer[str]
    private: bool
    def __init__(self, labels: _Optional[_Iterable[str]] = ..., notes: _Optional[_Iterable[str]] = ..., tags: _Optional[_Iterable[_Union[_tag_pb2.Tag, _Mapping]]] = ..., statuses: _Optional[_Iterable[_Union[_status_pb2.Status, _Mapping]]] = ..., createdAt: _Optional[_Union[datetime.datetime, _timestamp_pb2.Timestamp, _Mapping]] = ..., lastModified: _Optional[_Union[datetime.datetime, _timestamp_pb2.Timestamp, _Mapping]] = ..., graphs: _Optional[_Iterable[str]] = ..., owners: _Optional[_Iterable[str]] = ..., viewers: _Optional[_Iterable[str]] = ..., workspaces: _Optional[_Iterable[str]] = ..., folders: _Optional[_Iterable[str]] = ..., private: bool = ...) -> None: ...

class GetSimilarResourcesRequest(_message.Message):
    __slots__ = ("user", "permissions", "scopes", "text", "limit", "tags", "statuses", "lastModified")
    USER_FIELD_NUMBER: _ClassVar[int]
    PERMISSIONS_FIELD_NUMBER: _ClassVar[int]
    SCOPES_FIELD_NUMBER: _ClassVar[int]
    TEXT_FIELD_NUMBER: _ClassVar[int]
    LIMIT_FIELD_NUMBER: _ClassVar[int]
    TAGS_FIELD_NUMBER: _ClassVar[int]
    STATUSES_FIELD_NUMBER: _ClassVar[int]
    LASTMODIFIED_FIELD_NUMBER: _ClassVar[int]
    user: _user_pb2.User
    permissions: _permissions_pb2.Permissions
    scopes: _containers.RepeatedCompositeFieldContainer[_scope_pb2.Scope]
    text: str
    limit: int
    tags: _containers.RepeatedCompositeFieldContainer[_tag_pb2.Tag]
    statuses: _containers.RepeatedCompositeFieldContainer[_status_pb2.GroupStatusFilter]
    lastModified: _containers.RepeatedCompositeFieldContainer[_concept_pb2.TimestampFilter]
    def __init__(self, user: _Optional[_Union[_user_pb2.User, _Mapping]] = ..., permissions: _Optional[_Union[_permissions_pb2.Permissions, _Mapping]] = ..., scopes: _Optional[_Iterable[_Union[_scope_pb2.Scope, _Mapping]]] = ..., text: _Optional[str] = ..., limit: _Optional[int] = ..., tags: _Optional[_Iterable[_Union[_tag_pb2.Tag, _Mapping]]] = ..., statuses: _Optional[_Iterable[_Union[_status_pb2.GroupStatusFilter, _Mapping]]] = ..., lastModified: _Optional[_Iterable[_Union[_concept_pb2.TimestampFilter, _Mapping]]] = ...) -> None: ...

class SimilarResource(_message.Message):
    __slots__ = ("resource_uri", "snippet", "similarity", "rrf_score")
    RESOURCE_URI_FIELD_NUMBER: _ClassVar[int]
    SNIPPET_FIELD_NUMBER: _ClassVar[int]
    SIMILARITY_FIELD_NUMBER: _ClassVar[int]
    RRF_SCORE_FIELD_NUMBER: _ClassVar[int]
    resource_uri: str
    snippet: str
    similarity: float
    rrf_score: float
    def __init__(self, resource_uri: _Optional[str] = ..., snippet: _Optional[str] = ..., similarity: _Optional[float] = ..., rrf_score: _Optional[float] = ...) -> None: ...

class GetSimilarResourcesReply(_message.Message):
    __slots__ = ("resources",)
    RESOURCES_FIELD_NUMBER: _ClassVar[int]
    resources: _containers.RepeatedCompositeFieldContainer[SimilarResource]
    def __init__(self, resources: _Optional[_Iterable[_Union[SimilarResource, _Mapping]]] = ...) -> None: ...
