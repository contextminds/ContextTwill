from models.sla import restriction_pb2 as _restriction_pb2
from google.protobuf.internal import containers as _containers
from google.protobuf import descriptor as _descriptor
from google.protobuf import message as _message
from collections.abc import Iterable as _Iterable, Mapping as _Mapping
from typing import ClassVar as _ClassVar, Optional as _Optional, Union as _Union

DESCRIPTOR: _descriptor.FileDescriptor

class Subscription(_message.Message):
    __slots__ = ("id", "restrictions", "maxSubUsers", "lifetime")
    ID_FIELD_NUMBER: _ClassVar[int]
    RESTRICTIONS_FIELD_NUMBER: _ClassVar[int]
    MAXSUBUSERS_FIELD_NUMBER: _ClassVar[int]
    LIFETIME_FIELD_NUMBER: _ClassVar[int]
    id: str
    restrictions: _containers.RepeatedCompositeFieldContainer[_restriction_pb2.Restriction]
    maxSubUsers: int
    lifetime: bool
    def __init__(self, id: _Optional[str] = ..., restrictions: _Optional[_Iterable[_Union[_restriction_pb2.Restriction, _Mapping]]] = ..., maxSubUsers: _Optional[int] = ..., lifetime: bool = ...) -> None: ...
