from models.rdf import prefix_pb2 as _prefix_pb2
from google.protobuf import descriptor as _descriptor
from google.protobuf import message as _message
from collections.abc import Mapping as _Mapping
from typing import ClassVar as _ClassVar, Optional as _Optional, Union as _Union

DESCRIPTOR: _descriptor.FileDescriptor

class TripleItem(_message.Message):
    __slots__ = ("longUri", "prefixedUri", "blankNode", "text", "number", "boolean")
    LONGURI_FIELD_NUMBER: _ClassVar[int]
    PREFIXEDURI_FIELD_NUMBER: _ClassVar[int]
    BLANKNODE_FIELD_NUMBER: _ClassVar[int]
    TEXT_FIELD_NUMBER: _ClassVar[int]
    NUMBER_FIELD_NUMBER: _ClassVar[int]
    BOOLEAN_FIELD_NUMBER: _ClassVar[int]
    longUri: TripleItemLongUri
    prefixedUri: TripleItemPrefixedUri
    blankNode: TripleItemBlankNode
    text: TripleItemText
    number: TripleItemNumber
    boolean: TripleItemBoolean
    def __init__(self, longUri: _Optional[_Union[TripleItemLongUri, _Mapping]] = ..., prefixedUri: _Optional[_Union[TripleItemPrefixedUri, _Mapping]] = ..., blankNode: _Optional[_Union[TripleItemBlankNode, _Mapping]] = ..., text: _Optional[_Union[TripleItemText, _Mapping]] = ..., number: _Optional[_Union[TripleItemNumber, _Mapping]] = ..., boolean: _Optional[_Union[TripleItemBoolean, _Mapping]] = ...) -> None: ...

class TripleItemIdentifier(_message.Message):
    __slots__ = ("longUri", "prefixedUri", "blankNode")
    LONGURI_FIELD_NUMBER: _ClassVar[int]
    PREFIXEDURI_FIELD_NUMBER: _ClassVar[int]
    BLANKNODE_FIELD_NUMBER: _ClassVar[int]
    longUri: TripleItemLongUri
    prefixedUri: TripleItemPrefixedUri
    blankNode: TripleItemBlankNode
    def __init__(self, longUri: _Optional[_Union[TripleItemLongUri, _Mapping]] = ..., prefixedUri: _Optional[_Union[TripleItemPrefixedUri, _Mapping]] = ..., blankNode: _Optional[_Union[TripleItemBlankNode, _Mapping]] = ...) -> None: ...

class TripleItemUri(_message.Message):
    __slots__ = ("longUri", "prefixedUri")
    LONGURI_FIELD_NUMBER: _ClassVar[int]
    PREFIXEDURI_FIELD_NUMBER: _ClassVar[int]
    longUri: TripleItemLongUri
    prefixedUri: TripleItemPrefixedUri
    def __init__(self, longUri: _Optional[_Union[TripleItemLongUri, _Mapping]] = ..., prefixedUri: _Optional[_Union[TripleItemPrefixedUri, _Mapping]] = ...) -> None: ...

class TripleItemLongUri(_message.Message):
    __slots__ = ("uri",)
    URI_FIELD_NUMBER: _ClassVar[int]
    uri: str
    def __init__(self, uri: _Optional[str] = ...) -> None: ...

class TripleItemPrefixedUri(_message.Message):
    __slots__ = ("prefix", "localName")
    PREFIX_FIELD_NUMBER: _ClassVar[int]
    LOCALNAME_FIELD_NUMBER: _ClassVar[int]
    prefix: _prefix_pb2.Prefix
    localName: str
    def __init__(self, prefix: _Optional[_Union[_prefix_pb2.Prefix, _Mapping]] = ..., localName: _Optional[str] = ...) -> None: ...

class TripleItemBlankNode(_message.Message):
    __slots__ = ("id",)
    ID_FIELD_NUMBER: _ClassVar[int]
    id: str
    def __init__(self, id: _Optional[str] = ...) -> None: ...

class TripleItemText(_message.Message):
    __slots__ = ("value", "lang")
    VALUE_FIELD_NUMBER: _ClassVar[int]
    LANG_FIELD_NUMBER: _ClassVar[int]
    value: str
    lang: str
    def __init__(self, value: _Optional[str] = ..., lang: _Optional[str] = ...) -> None: ...

class TripleItemNumber(_message.Message):
    __slots__ = ("integerValue", "longValue", "doubleValue", "floatValue", "bytesValue")
    INTEGERVALUE_FIELD_NUMBER: _ClassVar[int]
    LONGVALUE_FIELD_NUMBER: _ClassVar[int]
    DOUBLEVALUE_FIELD_NUMBER: _ClassVar[int]
    FLOATVALUE_FIELD_NUMBER: _ClassVar[int]
    BYTESVALUE_FIELD_NUMBER: _ClassVar[int]
    integerValue: int
    longValue: int
    doubleValue: float
    floatValue: float
    bytesValue: bytes
    def __init__(self, integerValue: _Optional[int] = ..., longValue: _Optional[int] = ..., doubleValue: _Optional[float] = ..., floatValue: _Optional[float] = ..., bytesValue: _Optional[bytes] = ...) -> None: ...

class TripleItemBoolean(_message.Message):
    __slots__ = ("value",)
    VALUE_FIELD_NUMBER: _ClassVar[int]
    value: bool
    def __init__(self, value: bool = ...) -> None: ...
