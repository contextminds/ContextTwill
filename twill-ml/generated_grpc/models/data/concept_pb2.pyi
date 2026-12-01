import datetime

from models.rdf import tripleItem_pb2 as _tripleItem_pb2
from models.data import note_pb2 as _note_pb2
from models.data import tag_pb2 as _tag_pb2
from models.data import status_pb2 as _status_pb2
from google.protobuf import timestamp_pb2 as _timestamp_pb2
from google.protobuf.internal import containers as _containers
from google.protobuf.internal import enum_type_wrapper as _enum_type_wrapper
from google.protobuf import descriptor as _descriptor
from google.protobuf import message as _message
from collections.abc import Iterable as _Iterable, Mapping as _Mapping
from typing import ClassVar as _ClassVar, Optional as _Optional, Union as _Union

DESCRIPTOR: _descriptor.FileDescriptor

class TimestampFilterComparisonType(int, metaclass=_enum_type_wrapper.EnumTypeWrapper):
    __slots__ = ()
    LT: _ClassVar[TimestampFilterComparisonType]
    GT: _ClassVar[TimestampFilterComparisonType]
LT: TimestampFilterComparisonType
GT: TimestampFilterComparisonType

class DescribedConcept(_message.Message):
    __slots__ = ("id", "labels", "notes", "tags", "statuses", "createdAt", "lastModified")
    ID_FIELD_NUMBER: _ClassVar[int]
    LABELS_FIELD_NUMBER: _ClassVar[int]
    NOTES_FIELD_NUMBER: _ClassVar[int]
    TAGS_FIELD_NUMBER: _ClassVar[int]
    STATUSES_FIELD_NUMBER: _ClassVar[int]
    CREATEDAT_FIELD_NUMBER: _ClassVar[int]
    LASTMODIFIED_FIELD_NUMBER: _ClassVar[int]
    id: _tripleItem_pb2.TripleItemPrefixedUri
    labels: _containers.RepeatedCompositeFieldContainer[_tripleItem_pb2.TripleItemText]
    notes: _containers.RepeatedCompositeFieldContainer[_note_pb2.ScoNote]
    tags: _containers.RepeatedCompositeFieldContainer[_tag_pb2.ScoTag]
    statuses: _containers.RepeatedCompositeFieldContainer[_status_pb2.Status]
    createdAt: _timestamp_pb2.Timestamp
    lastModified: _timestamp_pb2.Timestamp
    def __init__(self, id: _Optional[_Union[_tripleItem_pb2.TripleItemPrefixedUri, _Mapping]] = ..., labels: _Optional[_Iterable[_Union[_tripleItem_pb2.TripleItemText, _Mapping]]] = ..., notes: _Optional[_Iterable[_Union[_note_pb2.ScoNote, _Mapping]]] = ..., tags: _Optional[_Iterable[_Union[_tag_pb2.ScoTag, _Mapping]]] = ..., statuses: _Optional[_Iterable[_Union[_status_pb2.Status, _Mapping]]] = ..., createdAt: _Optional[_Union[datetime.datetime, _timestamp_pb2.Timestamp, _Mapping]] = ..., lastModified: _Optional[_Union[datetime.datetime, _timestamp_pb2.Timestamp, _Mapping]] = ...) -> None: ...

class TimestampFilter(_message.Message):
    __slots__ = ("timestamp", "comparisonType")
    TIMESTAMP_FIELD_NUMBER: _ClassVar[int]
    COMPARISONTYPE_FIELD_NUMBER: _ClassVar[int]
    timestamp: _timestamp_pb2.Timestamp
    comparisonType: TimestampFilterComparisonType
    def __init__(self, timestamp: _Optional[_Union[datetime.datetime, _timestamp_pb2.Timestamp, _Mapping]] = ..., comparisonType: _Optional[_Union[TimestampFilterComparisonType, str]] = ...) -> None: ...
