import datetime

from google.protobuf import timestamp_pb2 as _timestamp_pb2
from google.protobuf.internal import containers as _containers
from google.protobuf import descriptor as _descriptor
from google.protobuf import message as _message
from collections.abc import Iterable as _Iterable, Mapping as _Mapping
from typing import ClassVar as _ClassVar, Optional as _Optional, Union as _Union

DESCRIPTOR: _descriptor.FileDescriptor

class TaskLog(_message.Message):
    __slots__ = ("timestamp", "name", "msg")
    TIMESTAMP_FIELD_NUMBER: _ClassVar[int]
    NAME_FIELD_NUMBER: _ClassVar[int]
    MSG_FIELD_NUMBER: _ClassVar[int]
    timestamp: _timestamp_pb2.Timestamp
    name: str
    msg: str
    def __init__(self, timestamp: _Optional[_Union[datetime.datetime, _timestamp_pb2.Timestamp, _Mapping]] = ..., name: _Optional[str] = ..., msg: _Optional[str] = ...) -> None: ...

class TaskInfo(_message.Message):
    __slots__ = ("startedAt", "progress", "logs", "partialResults")
    STARTEDAT_FIELD_NUMBER: _ClassVar[int]
    PROGRESS_FIELD_NUMBER: _ClassVar[int]
    LOGS_FIELD_NUMBER: _ClassVar[int]
    PARTIALRESULTS_FIELD_NUMBER: _ClassVar[int]
    startedAt: _timestamp_pb2.Timestamp
    progress: float
    logs: _containers.RepeatedCompositeFieldContainer[TaskLog]
    partialResults: _containers.RepeatedScalarFieldContainer[str]
    def __init__(self, startedAt: _Optional[_Union[datetime.datetime, _timestamp_pb2.Timestamp, _Mapping]] = ..., progress: _Optional[float] = ..., logs: _Optional[_Iterable[_Union[TaskLog, _Mapping]]] = ..., partialResults: _Optional[_Iterable[str]] = ...) -> None: ...
