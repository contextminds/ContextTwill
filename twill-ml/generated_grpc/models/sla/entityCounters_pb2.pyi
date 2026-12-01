from models.sla import subscription_pb2 as _subscription_pb2
from models.sla import usedUnits_pb2 as _usedUnits_pb2
from google.protobuf.internal import containers as _containers
from google.protobuf import descriptor as _descriptor
from google.protobuf import message as _message
from collections.abc import Iterable as _Iterable, Mapping as _Mapping
from typing import ClassVar as _ClassVar, Optional as _Optional, Union as _Union

DESCRIPTOR: _descriptor.FileDescriptor

class EntityCounters(_message.Message):
    __slots__ = ("subscription", "usedUnits")
    SUBSCRIPTION_FIELD_NUMBER: _ClassVar[int]
    USEDUNITS_FIELD_NUMBER: _ClassVar[int]
    subscription: _subscription_pb2.Subscription
    usedUnits: _containers.RepeatedCompositeFieldContainer[_usedUnits_pb2.UsedUnits]
    def __init__(self, subscription: _Optional[_Union[_subscription_pb2.Subscription, _Mapping]] = ..., usedUnits: _Optional[_Iterable[_Union[_usedUnits_pb2.UsedUnits, _Mapping]]] = ...) -> None: ...
