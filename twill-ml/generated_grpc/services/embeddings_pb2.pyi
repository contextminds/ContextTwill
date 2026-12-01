from google.protobuf.internal import containers as _containers
from google.protobuf import descriptor as _descriptor
from google.protobuf import message as _message
from collections.abc import Iterable as _Iterable, Mapping as _Mapping
from typing import ClassVar as _ClassVar, Optional as _Optional, Union as _Union

DESCRIPTOR: _descriptor.FileDescriptor

class EncodeTextRequest(_message.Message):
    __slots__ = ("texts",)
    TEXTS_FIELD_NUMBER: _ClassVar[int]
    texts: _containers.RepeatedScalarFieldContainer[str]
    def __init__(self, texts: _Optional[_Iterable[str]] = ...) -> None: ...

class EncodeTextReply(_message.Message):
    __slots__ = ("embeddings",)
    EMBEDDINGS_FIELD_NUMBER: _ClassVar[int]
    embeddings: _containers.RepeatedCompositeFieldContainer[OptionalEmbedding]
    def __init__(self, embeddings: _Optional[_Iterable[_Union[OptionalEmbedding, _Mapping]]] = ...) -> None: ...

class DocToEmbeddingsRequest(_message.Message):
    __slots__ = ("text", "limit", "maxWindowSize", "windowOverlap")
    TEXT_FIELD_NUMBER: _ClassVar[int]
    LIMIT_FIELD_NUMBER: _ClassVar[int]
    MAXWINDOWSIZE_FIELD_NUMBER: _ClassVar[int]
    WINDOWOVERLAP_FIELD_NUMBER: _ClassVar[int]
    text: str
    limit: int
    maxWindowSize: int
    windowOverlap: float
    def __init__(self, text: _Optional[str] = ..., limit: _Optional[int] = ..., maxWindowSize: _Optional[int] = ..., windowOverlap: _Optional[float] = ...) -> None: ...

class DocToEmbeddingsReply(_message.Message):
    __slots__ = ("embeddings",)
    EMBEDDINGS_FIELD_NUMBER: _ClassVar[int]
    embeddings: _containers.RepeatedCompositeFieldContainer[Embedding]
    def __init__(self, embeddings: _Optional[_Iterable[_Union[Embedding, _Mapping]]] = ...) -> None: ...

class Embedding(_message.Message):
    __slots__ = ("values",)
    VALUES_FIELD_NUMBER: _ClassVar[int]
    values: _containers.RepeatedScalarFieldContainer[float]
    def __init__(self, values: _Optional[_Iterable[float]] = ...) -> None: ...

class OptionalEmbedding(_message.Message):
    __slots__ = ("isPresent", "embedding")
    ISPRESENT_FIELD_NUMBER: _ClassVar[int]
    EMBEDDING_FIELD_NUMBER: _ClassVar[int]
    isPresent: bool
    embedding: Embedding
    def __init__(self, isPresent: bool = ..., embedding: _Optional[_Union[Embedding, _Mapping]] = ...) -> None: ...
