from models.rdf import tripleItem_pb2 as _tripleItem_pb2
from models.id import id_pb2 as _id_pb2
from models import scope_pb2 as _scope_pb2
from models.data import tag_pb2 as _tag_pb2
from models import boosted_pb2 as _boosted_pb2
from google.protobuf.internal import containers as _containers
from google.protobuf.internal import enum_type_wrapper as _enum_type_wrapper
from google.protobuf import descriptor as _descriptor
from google.protobuf import message as _message
from collections.abc import Iterable as _Iterable, Mapping as _Mapping
from typing import ClassVar as _ClassVar, Optional as _Optional, Union as _Union

DESCRIPTOR: _descriptor.FileDescriptor

class RelationType(int, metaclass=_enum_type_wrapper.EnumTypeWrapper):
    __slots__ = ()
    DIRECT: _ClassVar[RelationType]
    TWO_HOPS: _ClassVar[RelationType]
    WEAK: _ClassVar[RelationType]
DIRECT: RelationType
TWO_HOPS: RelationType
WEAK: RelationType

class AdditionalData(_message.Message):
    __slots__ = ("graphData", "stagsData", "relationTypeData", "combData")
    GRAPHDATA_FIELD_NUMBER: _ClassVar[int]
    STAGSDATA_FIELD_NUMBER: _ClassVar[int]
    RELATIONTYPEDATA_FIELD_NUMBER: _ClassVar[int]
    COMBDATA_FIELD_NUMBER: _ClassVar[int]
    graphData: GraphAdditionalData
    stagsData: SemanticTypesAdditionalData
    relationTypeData: RelationTypeAdditionalData
    combData: CombAdditionalData
    def __init__(self, graphData: _Optional[_Union[GraphAdditionalData, _Mapping]] = ..., stagsData: _Optional[_Union[SemanticTypesAdditionalData, _Mapping]] = ..., relationTypeData: _Optional[_Union[RelationTypeAdditionalData, _Mapping]] = ..., combData: _Optional[_Union[CombAdditionalData, _Mapping]] = ...) -> None: ...

class GraphAdditionalData(_message.Message):
    __slots__ = ("owner", "workspace")
    OWNER_FIELD_NUMBER: _ClassVar[int]
    WORKSPACE_FIELD_NUMBER: _ClassVar[int]
    owner: _id_pb2.Id
    workspace: _id_pb2.Id
    def __init__(self, owner: _Optional[_Union[_id_pb2.Id, _Mapping]] = ..., workspace: _Optional[_Union[_id_pb2.Id, _Mapping]] = ...) -> None: ...

class SemanticTypesAdditionalData(_message.Message):
    __slots__ = ("stags",)
    STAGS_FIELD_NUMBER: _ClassVar[int]
    stags: _containers.RepeatedCompositeFieldContainer[_tag_pb2.SemanticTag]
    def __init__(self, stags: _Optional[_Iterable[_Union[_tag_pb2.SemanticTag, _Mapping]]] = ...) -> None: ...

class RelationTypeAdditionalData(_message.Message):
    __slots__ = ("relationType",)
    RELATIONTYPE_FIELD_NUMBER: _ClassVar[int]
    relationType: RelationType
    def __init__(self, relationType: _Optional[_Union[RelationType, str]] = ...) -> None: ...

class CombAdditionalData(_message.Message):
    __slots__ = ("graphData", "stagsData", "relationTypeData")
    GRAPHDATA_FIELD_NUMBER: _ClassVar[int]
    STAGSDATA_FIELD_NUMBER: _ClassVar[int]
    RELATIONTYPEDATA_FIELD_NUMBER: _ClassVar[int]
    graphData: GraphAdditionalData
    stagsData: SemanticTypesAdditionalData
    relationTypeData: RelationTypeAdditionalData
    def __init__(self, graphData: _Optional[_Union[GraphAdditionalData, _Mapping]] = ..., stagsData: _Optional[_Union[SemanticTypesAdditionalData, _Mapping]] = ..., relationTypeData: _Optional[_Union[RelationTypeAdditionalData, _Mapping]] = ...) -> None: ...

class PathRelatedNode(_message.Message):
    __slots__ = ("resource", "labels", "scopes", "additionalData", "relatedResources")
    RESOURCE_FIELD_NUMBER: _ClassVar[int]
    LABELS_FIELD_NUMBER: _ClassVar[int]
    SCOPES_FIELD_NUMBER: _ClassVar[int]
    ADDITIONALDATA_FIELD_NUMBER: _ClassVar[int]
    RELATEDRESOURCES_FIELD_NUMBER: _ClassVar[int]
    resource: _tripleItem_pb2.TripleItemPrefixedUri
    labels: _containers.RepeatedCompositeFieldContainer[_tripleItem_pb2.TripleItemText]
    scopes: _containers.RepeatedCompositeFieldContainer[_scope_pb2.Scope]
    additionalData: AdditionalData
    relatedResources: _containers.RepeatedCompositeFieldContainer[_tripleItem_pb2.TripleItemPrefixedUri]
    def __init__(self, resource: _Optional[_Union[_tripleItem_pb2.TripleItemPrefixedUri, _Mapping]] = ..., labels: _Optional[_Iterable[_Union[_tripleItem_pb2.TripleItemText, _Mapping]]] = ..., scopes: _Optional[_Iterable[_Union[_scope_pb2.Scope, _Mapping]]] = ..., additionalData: _Optional[_Union[AdditionalData, _Mapping]] = ..., relatedResources: _Optional[_Iterable[_Union[_tripleItem_pb2.TripleItemPrefixedUri, _Mapping]]] = ...) -> None: ...

class DirectPath(_message.Message):
    __slots__ = ("source", "target", "edgeUri", "edgeLabel")
    SOURCE_FIELD_NUMBER: _ClassVar[int]
    TARGET_FIELD_NUMBER: _ClassVar[int]
    EDGEURI_FIELD_NUMBER: _ClassVar[int]
    EDGELABEL_FIELD_NUMBER: _ClassVar[int]
    source: _tripleItem_pb2.TripleItemUri
    target: _tripleItem_pb2.TripleItemUri
    edgeUri: _tripleItem_pb2.TripleItemUri
    edgeLabel: str
    def __init__(self, source: _Optional[_Union[_tripleItem_pb2.TripleItemUri, _Mapping]] = ..., target: _Optional[_Union[_tripleItem_pb2.TripleItemUri, _Mapping]] = ..., edgeUri: _Optional[_Union[_tripleItem_pb2.TripleItemUri, _Mapping]] = ..., edgeLabel: _Optional[str] = ...) -> None: ...

class PathRelatedType(_message.Message):
    __slots__ = ("tag", "freq")
    TAG_FIELD_NUMBER: _ClassVar[int]
    FREQ_FIELD_NUMBER: _ClassVar[int]
    tag: _tag_pb2.Tag
    freq: int
    def __init__(self, tag: _Optional[_Union[_tag_pb2.Tag, _Mapping]] = ..., freq: _Optional[int] = ...) -> None: ...

class BoostingResource(_message.Message):
    __slots__ = ("resource", "exclude")
    RESOURCE_FIELD_NUMBER: _ClassVar[int]
    EXCLUDE_FIELD_NUMBER: _ClassVar[int]
    resource: _boosted_pb2.BoostedString
    exclude: bool
    def __init__(self, resource: _Optional[_Union[_boosted_pb2.BoostedString, _Mapping]] = ..., exclude: bool = ...) -> None: ...
