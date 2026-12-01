import hashlib
from abc import ABC, abstractmethod
from dataclasses import dataclass
from enum import Enum
from functools import cached_property
from typing import Dict, Set, List, Tuple, TypeVar, Type, Callable, Iterable
from cm.core import MixinBase, get_optional, timestamp_to_iso_datetime


@dataclass(frozen=True)
class Tag:
    value: str
    is_stag: bool


class Scope(ABC):
    @property
    @abstractmethod
    def type(self) -> str:
        pass


@dataclass(frozen=True)
class PublicScope(Scope):
    @property
    def type(self) -> str:
        return "public"


@dataclass(frozen=True)
class UserScope(Scope):
    @property
    def type(self) -> str:
        return "user"


@dataclass(frozen=True)
class WorkspaceScope(Scope):
    workspace_id: str

    @property
    def type(self) -> str:
        return "workspace"


@dataclass(frozen=True)
class FolderScope(Scope):
    workspace_id: str
    folder_id: str

    @property
    def type(self) -> str:
        return "folder"


@dataclass
class User:
    id: str
    email: str


class PermissionLevel(Enum):
    CAN_READ = 1
    CAN_ADD = 2
    CAN_REMOVE = 3


class Role(Enum):
    OWNER = 5
    ADMIN = 4
    EDITOR = 3
    MEMBER = 2
    VIEWER = 1

    @classmethod
    def from_str(cls, name: str) -> "Role | None":
        match name:
            case "owner":
                return cls.OWNER
            case "admin":
                return cls.ADMIN
            case "editor":
                return cls.EDITOR
            case "member":
                return cls.MEMBER
            case "viewer":
                return cls.VIEWER
            case _:
                return None


@dataclass
class WorkspacePermissions:
    role: Role
    folders: Dict[str, Set[PermissionLevel]]


@dataclass
class Permissions:
    workspaces: Dict[str, WorkspacePermissions]


class KgRelationType(Enum):
    DIRECT = 1
    TWO_HOPS = 2
    WEAK = 3


class KgId(ABC):
    @property
    @abstractmethod
    def id(self) -> str:
        pass


@dataclass(frozen=True)
class KgIdNumber(KgId):
    number: int

    @property
    def id(self) -> str:
        return str(self.number)


@dataclass(frozen=True)
class KgIdUri(KgId):
    uri: str

    @property
    def id(self) -> str:
        return self.uri


@dataclass(frozen=True)
class Timestamp:
    timestamp: int  # Unix epoch milliseconds; zero represents a missing timestamp.

    def to_datetime(self) -> str:
        return timestamp_to_iso_datetime(self.timestamp, milliseconds=True)

    def __str__(self):
        return self.to_datetime()


KgEntityMetadataRawValue = KgId | str | int | float | bool | Timestamp


@dataclass(frozen=True)
class KgEntityMetadataValue:
    value: KgEntityMetadataRawValue
    timestamp: Timestamp | None = None

    @classmethod
    def from_value(cls, value: KgEntityMetadataRawValue, timestamp: Timestamp | None = None) -> "KgEntityMetadataValue":
        return cls(value=value, timestamp=timestamp if timestamp and timestamp.timestamp != 0 else None)

    def __str__(self):
        return str(self.value)


KgEntityMetadata = dict[str, KgEntityMetadataValue]


@dataclass(frozen=True)
class KgNote:
    text: str
    timestamp: Timestamp
    metadata: dict[str, str]

    @classmethod
    def from_text(cls, text: str) -> "KgNote":
        return cls(text=text, timestamp=Timestamp(0), metadata={})


def unique_kg_notes(notes: Iterable[KgNote]) -> list[KgNote]:
    notes_by_text: dict[str, KgNote] = {}
    for note in notes:
        if note.text:
            existing_note = notes_by_text.get(note.text)
            if existing_note is None or note.timestamp.timestamp > existing_note.timestamp.timestamp:
                notes_by_text[note.text] = note
    return list(notes_by_text.values())


@dataclass
class KgEntity:
    id: KgId
    name: List[str]
    stags: List[str]
    tags: List[str]
    desc: List[KgNote]
    metadata: KgEntityMetadata

    def desc_texts(self) -> list[str]:
        return [note.text for note in self.desc if note.text]

    def mapped_stags(self) -> list[str]:
        from cm.doc2kg import reversed_stags_mappings
        return [reversed_stags_mappings.get(stag, stag) for stag in self.stags]


@dataclass
class KgRelation:
    source: KgEntity
    target: KgEntity
    name: str


@dataclass(frozen=True)
class KgEntityNeighbour:
    entity: KgEntity
    relation_type: KgRelationType


@dataclass
class Kg:
    entities: List[KgEntity]
    relations: List[KgRelation]


@dataclass(frozen=True)
class KgMappedResourceScore:
    pass


ScoreType = TypeVar('ScoreType', bound=KgMappedResourceScore)


@dataclass(frozen=True)
class KgMappedResource:
    uri: str
    label: str
    scores: Tuple[KgMappedResourceScore, ...]

    def filter(self, score_type: Type[ScoreType], f: Callable[[ScoreType], bool]) -> bool:
        for score in self.scores:
            if isinstance(score, score_type) and f(score):
                return True
        return False

    def score(self, score_type: Type[ScoreType], f: Callable[[ScoreType], float]) -> float:
        for score in self.scores:
            if isinstance(score, score_type):
                return f(score)
        return 0.0


@dataclass
class AdditionalData:
    owner: str
    workspace: str
    stags: List[str]
    relation_type: KgRelationType


@dataclass(frozen=True)
class Snippet:
    text: str

    @cached_property
    def hash(self) -> str:
        return hashlib.sha256(self.text.encode()).hexdigest()


class KgIdMapper(MixinBase):
    _id_counter: int
    _id_to_int_mapper: dict[KgId, int]
    _int_to_id_mapper: dict[int, KgId]

    def __init__(self, **kwargs):
        super().__init__(**kwargs)
        self._id_counter = 0
        self._id_to_int_mapper = {}
        self._int_to_id_mapper = {}

    def _get_int_id(self, entity_id: KgId) -> int:
        int_id = self._id_to_int_mapper.get(entity_id)
        if int_id is None:
            self._id_counter += 1
            self._id_to_int_mapper[entity_id] = self._id_counter
            self._int_to_id_mapper[self._id_counter] = entity_id
            return self._id_counter
        return int_id

    def _get_entity_id(self, int_id: int) -> KgId:
        return get_optional(self._int_to_id_mapper.get(int_id))
