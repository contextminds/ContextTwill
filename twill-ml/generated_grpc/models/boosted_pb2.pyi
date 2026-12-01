from google.protobuf import descriptor as _descriptor
from google.protobuf import message as _message
from typing import ClassVar as _ClassVar, Optional as _Optional

DESCRIPTOR: _descriptor.FileDescriptor

class BoostedString(_message.Message):
    __slots__ = ("value", "boost")
    VALUE_FIELD_NUMBER: _ClassVar[int]
    BOOST_FIELD_NUMBER: _ClassVar[int]
    value: str
    boost: float
    def __init__(self, value: _Optional[str] = ..., boost: _Optional[float] = ...) -> None: ...
