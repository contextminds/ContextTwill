from google.protobuf.internal import enum_type_wrapper as _enum_type_wrapper
from google.protobuf import descriptor as _descriptor
from typing import ClassVar as _ClassVar

DESCRIPTOR: _descriptor.FileDescriptor

class PermissionLevel(int, metaclass=_enum_type_wrapper.EnumTypeWrapper):
    __slots__ = ()
    CanRead: _ClassVar[PermissionLevel]
    CanAdd: _ClassVar[PermissionLevel]
    CanRemove: _ClassVar[PermissionLevel]
CanRead: PermissionLevel
CanAdd: PermissionLevel
CanRemove: PermissionLevel
