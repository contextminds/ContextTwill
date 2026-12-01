import datetime

from google.protobuf import timestamp_pb2 as _timestamp_pb2
from google.protobuf import descriptor as _descriptor
from google.protobuf import message as _message
from collections.abc import Mapping as _Mapping
from typing import ClassVar as _ClassVar, Optional as _Optional, Union as _Union

DESCRIPTOR: _descriptor.FileDescriptor

class UsedUnits(_message.Message):
    __slots__ = ("time", "credit", "timeCredit")
    TIME_FIELD_NUMBER: _ClassVar[int]
    CREDIT_FIELD_NUMBER: _ClassVar[int]
    TIMECREDIT_FIELD_NUMBER: _ClassVar[int]
    time: UsedUnitsTime
    credit: UsedUnitsCredit
    timeCredit: UsedUnitsTimeCredit
    def __init__(self, time: _Optional[_Union[UsedUnitsTime, _Mapping]] = ..., credit: _Optional[_Union[UsedUnitsCredit, _Mapping]] = ..., timeCredit: _Optional[_Union[UsedUnitsTimeCredit, _Mapping]] = ...) -> None: ...

class UsedUnitsTime(_message.Message):
    __slots__ = ("id", "start")
    ID_FIELD_NUMBER: _ClassVar[int]
    START_FIELD_NUMBER: _ClassVar[int]
    id: str
    start: _timestamp_pb2.Timestamp
    def __init__(self, id: _Optional[str] = ..., start: _Optional[_Union[datetime.datetime, _timestamp_pb2.Timestamp, _Mapping]] = ...) -> None: ...

class UsedUnitsCredit(_message.Message):
    __slots__ = ("id", "value")
    ID_FIELD_NUMBER: _ClassVar[int]
    VALUE_FIELD_NUMBER: _ClassVar[int]
    id: str
    value: float
    def __init__(self, id: _Optional[str] = ..., value: _Optional[float] = ...) -> None: ...

class UsedUnitsTimeCredit(_message.Message):
    __slots__ = ("id", "value", "start")
    ID_FIELD_NUMBER: _ClassVar[int]
    VALUE_FIELD_NUMBER: _ClassVar[int]
    START_FIELD_NUMBER: _ClassVar[int]
    id: str
    value: float
    start: _timestamp_pb2.Timestamp
    def __init__(self, id: _Optional[str] = ..., value: _Optional[float] = ..., start: _Optional[_Union[datetime.datetime, _timestamp_pb2.Timestamp, _Mapping]] = ...) -> None: ...
