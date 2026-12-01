from google.protobuf.internal import enum_type_wrapper as _enum_type_wrapper
from google.protobuf import descriptor as _descriptor
from google.protobuf import message as _message
from typing import ClassVar as _ClassVar, Optional as _Optional, Union as _Union

DESCRIPTOR: _descriptor.FileDescriptor

class GraphViewerRole(int, metaclass=_enum_type_wrapper.EnumTypeWrapper):
    __slots__ = ()
    Viewer: _ClassVar[GraphViewerRole]
    Editor: _ClassVar[GraphViewerRole]
Viewer: GraphViewerRole
Editor: GraphViewerRole

class GraphViewer(_message.Message):
    __slots__ = ("email", "role")
    EMAIL_FIELD_NUMBER: _ClassVar[int]
    ROLE_FIELD_NUMBER: _ClassVar[int]
    email: str
    role: GraphViewerRole
    def __init__(self, email: _Optional[str] = ..., role: _Optional[_Union[GraphViewerRole, str]] = ...) -> None: ...
