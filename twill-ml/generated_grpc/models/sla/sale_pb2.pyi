import datetime

from models.sla import recurrence_pb2 as _recurrence_pb2
from google.protobuf import timestamp_pb2 as _timestamp_pb2
from google.protobuf import descriptor as _descriptor
from google.protobuf import message as _message
from collections.abc import Mapping as _Mapping
from typing import ClassVar as _ClassVar, Optional as _Optional, Union as _Union

DESCRIPTOR: _descriptor.FileDescriptor

class Sale(_message.Message):
    __slots__ = ("id", "subscription", "started", "recurrence", "source", "trialEnd")
    ID_FIELD_NUMBER: _ClassVar[int]
    SUBSCRIPTION_FIELD_NUMBER: _ClassVar[int]
    STARTED_FIELD_NUMBER: _ClassVar[int]
    RECURRENCE_FIELD_NUMBER: _ClassVar[int]
    SOURCE_FIELD_NUMBER: _ClassVar[int]
    TRIALEND_FIELD_NUMBER: _ClassVar[int]
    id: str
    subscription: str
    started: _timestamp_pb2.Timestamp
    recurrence: _recurrence_pb2.Recurrence
    source: str
    trialEnd: _timestamp_pb2.Timestamp
    def __init__(self, id: _Optional[str] = ..., subscription: _Optional[str] = ..., started: _Optional[_Union[datetime.datetime, _timestamp_pb2.Timestamp, _Mapping]] = ..., recurrence: _Optional[_Union[_recurrence_pb2.Recurrence, str]] = ..., source: _Optional[str] = ..., trialEnd: _Optional[_Union[datetime.datetime, _timestamp_pb2.Timestamp, _Mapping]] = ...) -> None: ...
