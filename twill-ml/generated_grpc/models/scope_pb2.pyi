from google.protobuf.internal import enum_type_wrapper as _enum_type_wrapper
from google.protobuf import descriptor as _descriptor
from google.protobuf import message as _message
from typing import ClassVar as _ClassVar, Optional as _Optional, Union as _Union

DESCRIPTOR: _descriptor.FileDescriptor

class ScopeType(int, metaclass=_enum_type_wrapper.EnumTypeWrapper):
    __slots__ = ()
    PUBLIC: _ClassVar[ScopeType]
    FOLDER: _ClassVar[ScopeType]
    USER: _ClassVar[ScopeType]
    WORKSPACE: _ClassVar[ScopeType]
PUBLIC: ScopeType
FOLDER: ScopeType
USER: ScopeType
WORKSPACE: ScopeType

class Scope(_message.Message):
    __slots__ = ("scope", "value")
    SCOPE_FIELD_NUMBER: _ClassVar[int]
    VALUE_FIELD_NUMBER: _ClassVar[int]
    scope: ScopeType
    value: str
    def __init__(self, scope: _Optional[_Union[ScopeType, str]] = ..., value: _Optional[str] = ...) -> None: ...
