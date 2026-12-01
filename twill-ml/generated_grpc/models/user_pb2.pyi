from models.id import id_pb2 as _id_pb2
from google.protobuf import descriptor as _descriptor
from google.protobuf import message as _message
from collections.abc import Mapping as _Mapping
from typing import ClassVar as _ClassVar, Optional as _Optional, Union as _Union

DESCRIPTOR: _descriptor.FileDescriptor

class User(_message.Message):
    __slots__ = ("id", "email", "nick", "locale")
    ID_FIELD_NUMBER: _ClassVar[int]
    EMAIL_FIELD_NUMBER: _ClassVar[int]
    NICK_FIELD_NUMBER: _ClassVar[int]
    LOCALE_FIELD_NUMBER: _ClassVar[int]
    id: _id_pb2.Id
    email: str
    nick: str
    locale: str
    def __init__(self, id: _Optional[_Union[_id_pb2.Id, _Mapping]] = ..., email: _Optional[str] = ..., nick: _Optional[str] = ..., locale: _Optional[str] = ...) -> None: ...
