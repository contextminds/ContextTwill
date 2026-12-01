from models.sla import entity_pb2 as _entity_pb2
from models.sla import entityCounters_pb2 as _entityCounters_pb2
from models.sla import accumulatedUnits_pb2 as _accumulatedUnits_pb2
from models.sla import event_pb2 as _event_pb2
from models.sla import sale_pb2 as _sale_pb2
from google.protobuf import empty_pb2 as _empty_pb2
from google.protobuf.internal import containers as _containers
from google.protobuf import descriptor as _descriptor
from google.protobuf import message as _message
from collections.abc import Iterable as _Iterable, Mapping as _Mapping
from typing import ClassVar as _ClassVar, Optional as _Optional, Union as _Union

DESCRIPTOR: _descriptor.FileDescriptor

class CancelAllSubscriptionsRequest(_message.Message):
    __slots__ = ("email",)
    EMAIL_FIELD_NUMBER: _ClassVar[int]
    email: str
    def __init__(self, email: _Optional[str] = ...) -> None: ...

class RevalidateRequest(_message.Message):
    __slots__ = ("entities",)
    ENTITIES_FIELD_NUMBER: _ClassVar[int]
    entities: _containers.RepeatedScalarFieldContainer[str]
    def __init__(self, entities: _Optional[_Iterable[str]] = ...) -> None: ...

class PurchaseRequest(_message.Message):
    __slots__ = ("email", "subscription", "ended")
    EMAIL_FIELD_NUMBER: _ClassVar[int]
    SUBSCRIPTION_FIELD_NUMBER: _ClassVar[int]
    ENDED_FIELD_NUMBER: _ClassVar[int]
    email: str
    subscription: str
    ended: bool
    def __init__(self, email: _Optional[str] = ..., subscription: _Optional[str] = ..., ended: bool = ...) -> None: ...

class RegisterRequest(_message.Message):
    __slots__ = ("email", "subscription", "trialDays")
    EMAIL_FIELD_NUMBER: _ClassVar[int]
    SUBSCRIPTION_FIELD_NUMBER: _ClassVar[int]
    TRIALDAYS_FIELD_NUMBER: _ClassVar[int]
    email: str
    subscription: str
    trialDays: int
    def __init__(self, email: _Optional[str] = ..., subscription: _Optional[str] = ..., trialDays: _Optional[int] = ...) -> None: ...

class AccumulateRequest(_message.Message):
    __slots__ = ("entity", "accumulatedUnits")
    ENTITY_FIELD_NUMBER: _ClassVar[int]
    ACCUMULATEDUNITS_FIELD_NUMBER: _ClassVar[int]
    entity: _entity_pb2.Entity
    accumulatedUnits: _containers.RepeatedCompositeFieldContainer[_accumulatedUnits_pb2.AccumulatedUnits]
    def __init__(self, entity: _Optional[_Union[_entity_pb2.Entity, _Mapping]] = ..., accumulatedUnits: _Optional[_Iterable[_Union[_accumulatedUnits_pb2.AccumulatedUnits, _Mapping]]] = ...) -> None: ...

class AskForEventReply(_message.Message):
    __slots__ = ("isValid", "eventRestrictions")
    ISVALID_FIELD_NUMBER: _ClassVar[int]
    EVENTRESTRICTIONS_FIELD_NUMBER: _ClassVar[int]
    isValid: bool
    eventRestrictions: _containers.RepeatedCompositeFieldContainer[_event_pb2.EventRestriction]
    def __init__(self, isValid: bool = ..., eventRestrictions: _Optional[_Iterable[_Union[_event_pb2.EventRestriction, _Mapping]]] = ...) -> None: ...

class SubscriptionRequest(_message.Message):
    __slots__ = ("email",)
    EMAIL_FIELD_NUMBER: _ClassVar[int]
    email: str
    def __init__(self, email: _Optional[str] = ...) -> None: ...

class SubscriptionReply(_message.Message):
    __slots__ = ("sale", "entityCounters", "superEntity")
    SALE_FIELD_NUMBER: _ClassVar[int]
    ENTITYCOUNTERS_FIELD_NUMBER: _ClassVar[int]
    SUPERENTITY_FIELD_NUMBER: _ClassVar[int]
    sale: _sale_pb2.Sale
    entityCounters: _entityCounters_pb2.EntityCounters
    superEntity: _entity_pb2.Entity
    def __init__(self, sale: _Optional[_Union[_sale_pb2.Sale, _Mapping]] = ..., entityCounters: _Optional[_Union[_entityCounters_pb2.EntityCounters, _Mapping]] = ..., superEntity: _Optional[_Union[_entity_pb2.Entity, _Mapping]] = ...) -> None: ...
