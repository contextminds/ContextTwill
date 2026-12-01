from google.protobuf import descriptor as _descriptor
from google.protobuf import message as _message
from typing import ClassVar as _ClassVar, Optional as _Optional

DESCRIPTOR: _descriptor.FileDescriptor

class TripleString(_message.Message):
    __slots__ = ("s", "p", "o")
    S_FIELD_NUMBER: _ClassVar[int]
    P_FIELD_NUMBER: _ClassVar[int]
    O_FIELD_NUMBER: _ClassVar[int]
    s: str
    p: str
    o: str
    def __init__(self, s: _Optional[str] = ..., p: _Optional[str] = ..., o: _Optional[str] = ...) -> None: ...
