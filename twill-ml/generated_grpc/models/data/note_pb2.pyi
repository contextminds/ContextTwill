import datetime

from models import scope_pb2 as _scope_pb2
from models.rdf import tripleItem_pb2 as _tripleItem_pb2
from google.protobuf import timestamp_pb2 as _timestamp_pb2
from google.protobuf.internal import containers as _containers
from google.protobuf import descriptor as _descriptor
from google.protobuf import message as _message
from collections.abc import Iterable as _Iterable, Mapping as _Mapping
from typing import ClassVar as _ClassVar, Optional as _Optional, Union as _Union

DESCRIPTOR: _descriptor.FileDescriptor

class Note(_message.Message):
    __slots__ = ("text", "image")
    TEXT_FIELD_NUMBER: _ClassVar[int]
    IMAGE_FIELD_NUMBER: _ClassVar[int]
    text: NoteText
    image: NoteImage
    def __init__(self, text: _Optional[_Union[NoteText, _Mapping]] = ..., image: _Optional[_Union[NoteImage, _Mapping]] = ...) -> None: ...

class NoteText(_message.Message):
    __slots__ = ("subject", "body", "lang", "timestamp", "metadata")
    SUBJECT_FIELD_NUMBER: _ClassVar[int]
    BODY_FIELD_NUMBER: _ClassVar[int]
    LANG_FIELD_NUMBER: _ClassVar[int]
    TIMESTAMP_FIELD_NUMBER: _ClassVar[int]
    METADATA_FIELD_NUMBER: _ClassVar[int]
    subject: SubjectWithUri
    body: str
    lang: str
    timestamp: _timestamp_pb2.Timestamp
    metadata: _containers.RepeatedScalarFieldContainer[str]
    def __init__(self, subject: _Optional[_Union[SubjectWithUri, _Mapping]] = ..., body: _Optional[str] = ..., lang: _Optional[str] = ..., timestamp: _Optional[_Union[datetime.datetime, _timestamp_pb2.Timestamp, _Mapping]] = ..., metadata: _Optional[_Iterable[str]] = ...) -> None: ...

class NoteImage(_message.Message):
    __slots__ = ("url",)
    URL_FIELD_NUMBER: _ClassVar[int]
    url: str
    def __init__(self, url: _Optional[str] = ...) -> None: ...

class SubjectWithUri(_message.Message):
    __slots__ = ("uri", "label")
    URI_FIELD_NUMBER: _ClassVar[int]
    LABEL_FIELD_NUMBER: _ClassVar[int]
    uri: _tripleItem_pb2.TripleItemUri
    label: str
    def __init__(self, uri: _Optional[_Union[_tripleItem_pb2.TripleItemUri, _Mapping]] = ..., label: _Optional[str] = ...) -> None: ...

class ScoNote(_message.Message):
    __slots__ = ("note", "score", "scopes")
    NOTE_FIELD_NUMBER: _ClassVar[int]
    SCORE_FIELD_NUMBER: _ClassVar[int]
    SCOPES_FIELD_NUMBER: _ClassVar[int]
    note: Note
    score: int
    scopes: _containers.RepeatedCompositeFieldContainer[_scope_pb2.Scope]
    def __init__(self, note: _Optional[_Union[Note, _Mapping]] = ..., score: _Optional[int] = ..., scopes: _Optional[_Iterable[_Union[_scope_pb2.Scope, _Mapping]]] = ...) -> None: ...
