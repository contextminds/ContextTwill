from models.id import id_pb2 as _id_pb2
from google.protobuf import descriptor as _descriptor
from google.protobuf import message as _message
from collections.abc import Mapping as _Mapping
from typing import ClassVar as _ClassVar, Optional as _Optional, Union as _Union

DESCRIPTOR: _descriptor.FileDescriptor

class Workspace(_message.Message):
    __slots__ = ("id", "name", "owner")
    ID_FIELD_NUMBER: _ClassVar[int]
    NAME_FIELD_NUMBER: _ClassVar[int]
    OWNER_FIELD_NUMBER: _ClassVar[int]
    id: _id_pb2.Id
    name: str
    owner: _id_pb2.Id
    def __init__(self, id: _Optional[_Union[_id_pb2.Id, _Mapping]] = ..., name: _Optional[str] = ..., owner: _Optional[_Union[_id_pb2.Id, _Mapping]] = ...) -> None: ...
