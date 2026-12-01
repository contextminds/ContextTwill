import datetime

from google.protobuf import duration_pb2 as _duration_pb2
from google.protobuf import descriptor as _descriptor
from google.protobuf import message as _message
from collections.abc import Mapping as _Mapping
from typing import ClassVar as _ClassVar, Optional as _Optional, Union as _Union

DESCRIPTOR: _descriptor.FileDescriptor

class Restriction(_message.Message):
    __slots__ = ("time", "credit", "fixed", "timeCredit")
    TIME_FIELD_NUMBER: _ClassVar[int]
    CREDIT_FIELD_NUMBER: _ClassVar[int]
    FIXED_FIELD_NUMBER: _ClassVar[int]
    TIMECREDIT_FIELD_NUMBER: _ClassVar[int]
    time: RestrictionTime
    credit: RestrictionCredit
    fixed: RestrictionFixedLimit
    timeCredit: RestrictionTimeCredit
    def __init__(self, time: _Optional[_Union[RestrictionTime, _Mapping]] = ..., credit: _Optional[_Union[RestrictionCredit, _Mapping]] = ..., fixed: _Optional[_Union[RestrictionFixedLimit, _Mapping]] = ..., timeCredit: _Optional[_Union[RestrictionTimeCredit, _Mapping]] = ...) -> None: ...

class RestrictionTime(_message.Message):
    __slots__ = ("id", "duration", "per", "shared")
    ID_FIELD_NUMBER: _ClassVar[int]
    DURATION_FIELD_NUMBER: _ClassVar[int]
    PER_FIELD_NUMBER: _ClassVar[int]
    SHARED_FIELD_NUMBER: _ClassVar[int]
    id: str
    duration: _duration_pb2.Duration
    per: _duration_pb2.Duration
    shared: bool
    def __init__(self, id: _Optional[str] = ..., duration: _Optional[_Union[datetime.timedelta, _duration_pb2.Duration, _Mapping]] = ..., per: _Optional[_Union[datetime.timedelta, _duration_pb2.Duration, _Mapping]] = ..., shared: bool = ...) -> None: ...

class RestrictionCredit(_message.Message):
    __slots__ = ("id", "limit", "shared")
    ID_FIELD_NUMBER: _ClassVar[int]
    LIMIT_FIELD_NUMBER: _ClassVar[int]
    SHARED_FIELD_NUMBER: _ClassVar[int]
    id: str
    limit: float
    shared: bool
    def __init__(self, id: _Optional[str] = ..., limit: _Optional[float] = ..., shared: bool = ...) -> None: ...

class RestrictionFixedLimit(_message.Message):
    __slots__ = ("id", "limit", "shared")
    ID_FIELD_NUMBER: _ClassVar[int]
    LIMIT_FIELD_NUMBER: _ClassVar[int]
    SHARED_FIELD_NUMBER: _ClassVar[int]
    id: str
    limit: float
    shared: bool
    def __init__(self, id: _Optional[str] = ..., limit: _Optional[float] = ..., shared: bool = ...) -> None: ...

class RestrictionTimeCredit(_message.Message):
    __slots__ = ("id", "limit", "per", "shared")
    ID_FIELD_NUMBER: _ClassVar[int]
    LIMIT_FIELD_NUMBER: _ClassVar[int]
    PER_FIELD_NUMBER: _ClassVar[int]
    SHARED_FIELD_NUMBER: _ClassVar[int]
    id: str
    limit: float
    per: _duration_pb2.Duration
    shared: bool
    def __init__(self, id: _Optional[str] = ..., limit: _Optional[float] = ..., per: _Optional[_Union[datetime.timedelta, _duration_pb2.Duration, _Mapping]] = ..., shared: bool = ...) -> None: ...
