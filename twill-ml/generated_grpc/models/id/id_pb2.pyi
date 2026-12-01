from google.protobuf.internal import containers as _containers
from google.protobuf import descriptor as _descriptor
from google.protobuf import message as _message
from collections.abc import Iterable as _Iterable, Mapping as _Mapping
from typing import ClassVar as _ClassVar, Optional as _Optional, Union as _Union

DESCRIPTOR: _descriptor.FileDescriptor

class Id(_message.Message):
    __slots__ = ("uuid", "uri", "name", "hashed", "email", "number", "comp", "ip", "sharedName", "twoNumbers")
    UUID_FIELD_NUMBER: _ClassVar[int]
    URI_FIELD_NUMBER: _ClassVar[int]
    NAME_FIELD_NUMBER: _ClassVar[int]
    HASHED_FIELD_NUMBER: _ClassVar[int]
    EMAIL_FIELD_NUMBER: _ClassVar[int]
    NUMBER_FIELD_NUMBER: _ClassVar[int]
    COMP_FIELD_NUMBER: _ClassVar[int]
    IP_FIELD_NUMBER: _ClassVar[int]
    SHAREDNAME_FIELD_NUMBER: _ClassVar[int]
    TWONUMBERS_FIELD_NUMBER: _ClassVar[int]
    uuid: UUID
    uri: Uri
    name: Name
    hashed: Hashed
    email: Email
    number: Number
    comp: Composed
    ip: Ip
    sharedName: SharedName
    twoNumbers: TwoNumbers
    def __init__(self, uuid: _Optional[_Union[UUID, _Mapping]] = ..., uri: _Optional[_Union[Uri, _Mapping]] = ..., name: _Optional[_Union[Name, _Mapping]] = ..., hashed: _Optional[_Union[Hashed, _Mapping]] = ..., email: _Optional[_Union[Email, _Mapping]] = ..., number: _Optional[_Union[Number, _Mapping]] = ..., comp: _Optional[_Union[Composed, _Mapping]] = ..., ip: _Optional[_Union[Ip, _Mapping]] = ..., sharedName: _Optional[_Union[SharedName, _Mapping]] = ..., twoNumbers: _Optional[_Union[TwoNumbers, _Mapping]] = ...) -> None: ...

class UUID(_message.Message):
    __slots__ = ("value",)
    VALUE_FIELD_NUMBER: _ClassVar[int]
    value: str
    def __init__(self, value: _Optional[str] = ...) -> None: ...

class Uri(_message.Message):
    __slots__ = ("value",)
    VALUE_FIELD_NUMBER: _ClassVar[int]
    value: str
    def __init__(self, value: _Optional[str] = ...) -> None: ...

class Name(_message.Message):
    __slots__ = ("value",)
    VALUE_FIELD_NUMBER: _ClassVar[int]
    value: str
    def __init__(self, value: _Optional[str] = ...) -> None: ...

class SharedName(_message.Message):
    __slots__ = ("value",)
    VALUE_FIELD_NUMBER: _ClassVar[int]
    value: str
    def __init__(self, value: _Optional[str] = ...) -> None: ...

class Hashed(_message.Message):
    __slots__ = ("value",)
    VALUE_FIELD_NUMBER: _ClassVar[int]
    value: str
    def __init__(self, value: _Optional[str] = ...) -> None: ...

class Email(_message.Message):
    __slots__ = ("value",)
    VALUE_FIELD_NUMBER: _ClassVar[int]
    value: str
    def __init__(self, value: _Optional[str] = ...) -> None: ...

class Number(_message.Message):
    __slots__ = ("value",)
    VALUE_FIELD_NUMBER: _ClassVar[int]
    value: int
    def __init__(self, value: _Optional[int] = ...) -> None: ...

class TwoNumbers(_message.Message):
    __slots__ = ("value1", "value2")
    VALUE1_FIELD_NUMBER: _ClassVar[int]
    VALUE2_FIELD_NUMBER: _ClassVar[int]
    value1: int
    value2: int
    def __init__(self, value1: _Optional[int] = ..., value2: _Optional[int] = ...) -> None: ...

class Ip(_message.Message):
    __slots__ = ("value",)
    VALUE_FIELD_NUMBER: _ClassVar[int]
    value: str
    def __init__(self, value: _Optional[str] = ...) -> None: ...

class Composed(_message.Message):
    __slots__ = ("ids",)
    IDS_FIELD_NUMBER: _ClassVar[int]
    ids: _containers.RepeatedCompositeFieldContainer[Id]
    def __init__(self, ids: _Optional[_Iterable[_Union[Id, _Mapping]]] = ...) -> None: ...
