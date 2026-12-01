from google.protobuf.internal import enum_type_wrapper as _enum_type_wrapper
from google.protobuf import descriptor as _descriptor
from typing import ClassVar as _ClassVar

DESCRIPTOR: _descriptor.FileDescriptor

class Recurrence(int, metaclass=_enum_type_wrapper.EnumTypeWrapper):
    __slots__ = ()
    Monthly: _ClassVar[Recurrence]
    Quarterly: _ClassVar[Recurrence]
    Biannually: _ClassVar[Recurrence]
    Yearly: _ClassVar[Recurrence]
Monthly: Recurrence
Quarterly: Recurrence
Biannually: Recurrence
Yearly: Recurrence
