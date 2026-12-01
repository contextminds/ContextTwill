from models.sla import entity_pb2 as _entity_pb2
from models.sla import restriction_pb2 as _restriction_pb2
from models.sla import usedUnits_pb2 as _usedUnits_pb2
from google.protobuf.internal import containers as _containers
from google.protobuf import descriptor as _descriptor
from google.protobuf import message as _message
from collections.abc import Iterable as _Iterable, Mapping as _Mapping
from typing import ClassVar as _ClassVar, Optional as _Optional, Union as _Union

DESCRIPTOR: _descriptor.FileDescriptor

class Event(_message.Message):
    __slots__ = ("id", "entity", "deltas")
    ID_FIELD_NUMBER: _ClassVar[int]
    ENTITY_FIELD_NUMBER: _ClassVar[int]
    DELTAS_FIELD_NUMBER: _ClassVar[int]
    id: str
    entity: _entity_pb2.Entity
    deltas: _containers.RepeatedScalarFieldContainer[float]
    def __init__(self, id: _Optional[str] = ..., entity: _Optional[_Union[_entity_pb2.Entity, _Mapping]] = ..., deltas: _Optional[_Iterable[float]] = ...) -> None: ...

class EventRestriction(_message.Message):
    __slots__ = ("restriction", "usedUnits")
    RESTRICTION_FIELD_NUMBER: _ClassVar[int]
    USEDUNITS_FIELD_NUMBER: _ClassVar[int]
    restriction: _restriction_pb2.Restriction
    usedUnits: _usedUnits_pb2.UsedUnits
    def __init__(self, restriction: _Optional[_Union[_restriction_pb2.Restriction, _Mapping]] = ..., usedUnits: _Optional[_Union[_usedUnits_pb2.UsedUnits, _Mapping]] = ...) -> None: ...
