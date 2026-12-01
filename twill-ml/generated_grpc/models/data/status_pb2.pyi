import datetime

from google.protobuf import timestamp_pb2 as _timestamp_pb2
from google.protobuf.internal import containers as _containers
from google.protobuf import descriptor as _descriptor
from google.protobuf import message as _message
from collections.abc import Iterable as _Iterable, Mapping as _Mapping
from typing import ClassVar as _ClassVar, Optional as _Optional, Union as _Union

DESCRIPTOR: _descriptor.FileDescriptor

class Status(_message.Message):
    __slots__ = ("value", "group", "timestamp")
    VALUE_FIELD_NUMBER: _ClassVar[int]
    GROUP_FIELD_NUMBER: _ClassVar[int]
    TIMESTAMP_FIELD_NUMBER: _ClassVar[int]
    value: str
    group: str
    timestamp: _timestamp_pb2.Timestamp
    def __init__(self, value: _Optional[str] = ..., group: _Optional[str] = ..., timestamp: _Optional[_Union[datetime.datetime, _timestamp_pb2.Timestamp, _Mapping]] = ...) -> None: ...

class GroupStatusFilter(_message.Message):
    __slots__ = ("group", "conditions")
    GROUP_FIELD_NUMBER: _ClassVar[int]
    CONDITIONS_FIELD_NUMBER: _ClassVar[int]
    group: str
    conditions: _containers.RepeatedCompositeFieldContainer[GroupConditionStatusFilter]
    def __init__(self, group: _Optional[str] = ..., conditions: _Optional[_Iterable[_Union[GroupConditionStatusFilter, _Mapping]]] = ...) -> None: ...

class GroupConditionStatusFilter(_message.Message):
    __slots__ = ("value", "include")
    VALUE_FIELD_NUMBER: _ClassVar[int]
    INCLUDE_FIELD_NUMBER: _ClassVar[int]
    value: str
    include: bool
    def __init__(self, value: _Optional[str] = ..., include: bool = ...) -> None: ...
