import datetime

from models.id import id_pb2 as _id_pb2
from google.protobuf import timestamp_pb2 as _timestamp_pb2
from google.protobuf.internal import containers as _containers
from google.protobuf import descriptor as _descriptor
from google.protobuf import message as _message
from collections.abc import Iterable as _Iterable, Mapping as _Mapping
from typing import ClassVar as _ClassVar, Optional as _Optional, Union as _Union

DESCRIPTOR: _descriptor.FileDescriptor

class Graph(_message.Message):
    __slots__ = ("id", "user", "workspace", "name", "isPrivate", "linkSharing", "lastEdit", "created", "comment", "tags")
    ID_FIELD_NUMBER: _ClassVar[int]
    USER_FIELD_NUMBER: _ClassVar[int]
    WORKSPACE_FIELD_NUMBER: _ClassVar[int]
    NAME_FIELD_NUMBER: _ClassVar[int]
    ISPRIVATE_FIELD_NUMBER: _ClassVar[int]
    LINKSHARING_FIELD_NUMBER: _ClassVar[int]
    LASTEDIT_FIELD_NUMBER: _ClassVar[int]
    CREATED_FIELD_NUMBER: _ClassVar[int]
    COMMENT_FIELD_NUMBER: _ClassVar[int]
    TAGS_FIELD_NUMBER: _ClassVar[int]
    id: _id_pb2.Id
    user: _id_pb2.Id
    workspace: _id_pb2.Id
    name: str
    isPrivate: bool
    linkSharing: bool
    lastEdit: _timestamp_pb2.Timestamp
    created: _timestamp_pb2.Timestamp
    comment: str
    tags: _containers.RepeatedScalarFieldContainer[str]
    def __init__(self, id: _Optional[_Union[_id_pb2.Id, _Mapping]] = ..., user: _Optional[_Union[_id_pb2.Id, _Mapping]] = ..., workspace: _Optional[_Union[_id_pb2.Id, _Mapping]] = ..., name: _Optional[str] = ..., isPrivate: bool = ..., linkSharing: bool = ..., lastEdit: _Optional[_Union[datetime.datetime, _timestamp_pb2.Timestamp, _Mapping]] = ..., created: _Optional[_Union[datetime.datetime, _timestamp_pb2.Timestamp, _Mapping]] = ..., comment: _Optional[str] = ..., tags: _Optional[_Iterable[str]] = ...) -> None: ...
