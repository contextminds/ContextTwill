from models import scope_pb2 as _scope_pb2
from models.rdf import tripleItem_pb2 as _tripleItem_pb2
from google.protobuf.internal import containers as _containers
from google.protobuf import descriptor as _descriptor
from google.protobuf import message as _message
from collections.abc import Iterable as _Iterable, Mapping as _Mapping
from typing import ClassVar as _ClassVar, Optional as _Optional, Union as _Union

DESCRIPTOR: _descriptor.FileDescriptor

class Tag(_message.Message):
    __slots__ = ("simpleTag", "uriTag", "semanticTag")
    SIMPLETAG_FIELD_NUMBER: _ClassVar[int]
    URITAG_FIELD_NUMBER: _ClassVar[int]
    SEMANTICTAG_FIELD_NUMBER: _ClassVar[int]
    simpleTag: SimpleTag
    uriTag: UriTag
    semanticTag: SemanticTag
    def __init__(self, simpleTag: _Optional[_Union[SimpleTag, _Mapping]] = ..., uriTag: _Optional[_Union[UriTag, _Mapping]] = ..., semanticTag: _Optional[_Union[SemanticTag, _Mapping]] = ...) -> None: ...

class SemanticTag(_message.Message):
    __slots__ = ("name",)
    NAME_FIELD_NUMBER: _ClassVar[int]
    name: str
    def __init__(self, name: _Optional[str] = ...) -> None: ...

class SimpleTag(_message.Message):
    __slots__ = ("name",)
    NAME_FIELD_NUMBER: _ClassVar[int]
    name: str
    def __init__(self, name: _Optional[str] = ...) -> None: ...

class UriTag(_message.Message):
    __slots__ = ("name", "uri")
    NAME_FIELD_NUMBER: _ClassVar[int]
    URI_FIELD_NUMBER: _ClassVar[int]
    name: str
    uri: _tripleItem_pb2.TripleItemUri
    def __init__(self, name: _Optional[str] = ..., uri: _Optional[_Union[_tripleItem_pb2.TripleItemUri, _Mapping]] = ...) -> None: ...

class ScoTag(_message.Message):
    __slots__ = ("tag", "score", "scopes")
    TAG_FIELD_NUMBER: _ClassVar[int]
    SCORE_FIELD_NUMBER: _ClassVar[int]
    SCOPES_FIELD_NUMBER: _ClassVar[int]
    tag: Tag
    score: int
    scopes: _containers.RepeatedCompositeFieldContainer[_scope_pb2.Scope]
    def __init__(self, tag: _Optional[_Union[Tag, _Mapping]] = ..., score: _Optional[int] = ..., scopes: _Optional[_Iterable[_Union[_scope_pb2.Scope, _Mapping]]] = ...) -> None: ...
