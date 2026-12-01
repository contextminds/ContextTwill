from google.protobuf.internal import containers as _containers
from google.protobuf import descriptor as _descriptor
from google.protobuf import message as _message
from collections.abc import Iterable as _Iterable, Mapping as _Mapping
from typing import ClassVar as _ClassVar, Optional as _Optional, Union as _Union

DESCRIPTOR: _descriptor.FileDescriptor

class KgId(_message.Message):
    __slots__ = ("number", "uri")
    NUMBER_FIELD_NUMBER: _ClassVar[int]
    URI_FIELD_NUMBER: _ClassVar[int]
    number: int
    uri: str
    def __init__(self, number: _Optional[int] = ..., uri: _Optional[str] = ...) -> None: ...

class KgEntity(_message.Message):
    __slots__ = ("id", "name", "stags", "tags", "desc", "metadata")
    ID_FIELD_NUMBER: _ClassVar[int]
    NAME_FIELD_NUMBER: _ClassVar[int]
    STAGS_FIELD_NUMBER: _ClassVar[int]
    TAGS_FIELD_NUMBER: _ClassVar[int]
    DESC_FIELD_NUMBER: _ClassVar[int]
    METADATA_FIELD_NUMBER: _ClassVar[int]
    id: KgId
    name: _containers.RepeatedScalarFieldContainer[str]
    stags: _containers.RepeatedScalarFieldContainer[str]
    tags: _containers.RepeatedScalarFieldContainer[str]
    desc: _containers.RepeatedScalarFieldContainer[str]
    metadata: _containers.RepeatedCompositeFieldContainer[KgMetadata]
    def __init__(self, id: _Optional[_Union[KgId, _Mapping]] = ..., name: _Optional[_Iterable[str]] = ..., stags: _Optional[_Iterable[str]] = ..., tags: _Optional[_Iterable[str]] = ..., desc: _Optional[_Iterable[str]] = ..., metadata: _Optional[_Iterable[_Union[KgMetadata, _Mapping]]] = ...) -> None: ...

class KgMetadata(_message.Message):
    __slots__ = ("key", "text", "id")
    KEY_FIELD_NUMBER: _ClassVar[int]
    TEXT_FIELD_NUMBER: _ClassVar[int]
    ID_FIELD_NUMBER: _ClassVar[int]
    key: str
    text: str
    id: KgId
    def __init__(self, key: _Optional[str] = ..., text: _Optional[str] = ..., id: _Optional[_Union[KgId, _Mapping]] = ...) -> None: ...

class KgRelation(_message.Message):
    __slots__ = ("sourceId", "targetId", "name")
    SOURCEID_FIELD_NUMBER: _ClassVar[int]
    TARGETID_FIELD_NUMBER: _ClassVar[int]
    NAME_FIELD_NUMBER: _ClassVar[int]
    sourceId: str
    targetId: str
    name: str
    def __init__(self, sourceId: _Optional[str] = ..., targetId: _Optional[str] = ..., name: _Optional[str] = ...) -> None: ...

class Kg(_message.Message):
    __slots__ = ("entities", "relations")
    ENTITIES_FIELD_NUMBER: _ClassVar[int]
    RELATIONS_FIELD_NUMBER: _ClassVar[int]
    entities: _containers.RepeatedCompositeFieldContainer[KgEntity]
    relations: _containers.RepeatedCompositeFieldContainer[KgRelation]
    def __init__(self, entities: _Optional[_Iterable[_Union[KgEntity, _Mapping]]] = ..., relations: _Optional[_Iterable[_Union[KgRelation, _Mapping]]] = ...) -> None: ...
