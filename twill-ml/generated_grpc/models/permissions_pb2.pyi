from models import permissionLevel_pb2 as _permissionLevel_pb2
from google.protobuf.internal import containers as _containers
from google.protobuf import descriptor as _descriptor
from google.protobuf import message as _message
from collections.abc import Iterable as _Iterable, Mapping as _Mapping
from typing import ClassVar as _ClassVar, Optional as _Optional, Union as _Union

DESCRIPTOR: _descriptor.FileDescriptor

class Permissions(_message.Message):
    __slots__ = ("workspaces",)
    WORKSPACES_FIELD_NUMBER: _ClassVar[int]
    workspaces: _containers.RepeatedCompositeFieldContainer[WorkspacePermissions]
    def __init__(self, workspaces: _Optional[_Iterable[_Union[WorkspacePermissions, _Mapping]]] = ...) -> None: ...

class WorkspacePermissions(_message.Message):
    __slots__ = ("name", "role", "folders")
    NAME_FIELD_NUMBER: _ClassVar[int]
    ROLE_FIELD_NUMBER: _ClassVar[int]
    FOLDERS_FIELD_NUMBER: _ClassVar[int]
    name: str
    role: str
    folders: _containers.RepeatedCompositeFieldContainer[FolderPermissions]
    def __init__(self, name: _Optional[str] = ..., role: _Optional[str] = ..., folders: _Optional[_Iterable[_Union[FolderPermissions, _Mapping]]] = ...) -> None: ...

class FolderPermissions(_message.Message):
    __slots__ = ("name", "perm")
    NAME_FIELD_NUMBER: _ClassVar[int]
    PERM_FIELD_NUMBER: _ClassVar[int]
    name: str
    perm: _containers.RepeatedScalarFieldContainer[_permissionLevel_pb2.PermissionLevel]
    def __init__(self, name: _Optional[str] = ..., perm: _Optional[_Iterable[_Union[_permissionLevel_pb2.PermissionLevel, str]]] = ...) -> None: ...
