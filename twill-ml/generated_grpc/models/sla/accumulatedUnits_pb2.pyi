from google.protobuf import descriptor as _descriptor
from google.protobuf import message as _message
from collections.abc import Mapping as _Mapping
from typing import ClassVar as _ClassVar, Optional as _Optional, Union as _Union

DESCRIPTOR: _descriptor.FileDescriptor

class AccumulatedUnits(_message.Message):
    __slots__ = ("delta", "signal")
    DELTA_FIELD_NUMBER: _ClassVar[int]
    SIGNAL_FIELD_NUMBER: _ClassVar[int]
    delta: AccumulatedUnitsDelta
    signal: AccumulatedUnitsSignal
    def __init__(self, delta: _Optional[_Union[AccumulatedUnitsDelta, _Mapping]] = ..., signal: _Optional[_Union[AccumulatedUnitsSignal, _Mapping]] = ...) -> None: ...

class AccumulatedUnitsDelta(_message.Message):
    __slots__ = ("id", "delta")
    ID_FIELD_NUMBER: _ClassVar[int]
    DELTA_FIELD_NUMBER: _ClassVar[int]
    id: str
    delta: float
    def __init__(self, id: _Optional[str] = ..., delta: _Optional[float] = ...) -> None: ...

class AccumulatedUnitsSignal(_message.Message):
    __slots__ = ("id",)
    ID_FIELD_NUMBER: _ClassVar[int]
    id: str
    def __init__(self, id: _Optional[str] = ...) -> None: ...
