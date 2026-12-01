import json
import re
from abc import ABC
from typing import Generic, TypeVar, List, Iterable, Optional

from google.protobuf.message import Message
from google.protobuf.timestamp_pb2 import Timestamp as ProtoTimestamp

from cm import models
from cm.embeddings import EmbeddingFetcher
from cm.models import KgEntityMetadata, KgNote
from cm.opensearch import EmbEntity
from cm.task_manager import TaskSnapshot
from models.data.concept_pb2 import TimestampFilter, TimestampFilterComparisonType
from cm.opensearch import TimestampFilter as TimestampFilterModel
from cm.opensearch import TimestampFilterComparisonType as TimestampFilterComparisonTypeModel
from models.data.note_pb2 import Note
from models.data.path_pb2 import RelationType, AdditionalData, CombAdditionalData
from models.data.tag_pb2 import Tag, SemanticTag, SimpleTag
from models.id.id_pb2 import Id, Name
from models.ml.kg_pb2 import Kg, KgEntity, KgId, KgRelation, KgMetadata
from models.ml.task_pb2 import TaskInfo, TaskLog
from models.permissionLevel_pb2 import PermissionLevel
from models.permissions_pb2 import Permissions, WorkspacePermissions, FolderPermissions
from models.scope_pb2 import Scope, ScopeType
from models.user_pb2 import User
from services.ml_pb2 import UpdateResourceRequest, DataUpdateResourceRequest

P = TypeVar('P', bound=Message | int | Iterable[Message])
M = TypeVar('M')


def protobuf_timestamp_to_epoch_millis(timestamp: ProtoTimestamp) -> int:
    """Convert a protobuf Timestamp to Unix epoch milliseconds."""
    return timestamp.seconds * 1000 + timestamp.nanos // 1_000_000


def epoch_seconds_to_protobuf_timestamp(epoch_seconds: int | float) -> ProtoTimestamp:
    """Convert Unix epoch seconds used internally by TaskManager to protobuf Timestamp."""
    timestamp = ProtoTimestamp()
    timestamp.FromMilliseconds(int(epoch_seconds * 1000))
    return timestamp


class SerializationError(Exception):
    def __init__(self, msg: str):
        super().__init__(msg)


class DeserializationError(Exception):
    def __init__(self, msg: str):
        super().__init__(msg)


class ProtoFormat(ABC, Generic[P, M]):
    def from_proto(self, proto_model: P) -> M:
        raise NotImplementedError

    def to_proto(self, model: M) -> P:
        raise NotImplementedError


class CombAdditionalDataPF(ProtoFormat[CombAdditionalData, models.AdditionalData]):
    def from_proto(self, proto_model: CombAdditionalData) -> models.AdditionalData:
        return models.AdditionalData(
            owner=proto_model.graphData.owner.name.value,
            workspace=proto_model.graphData.workspace.name.value,
            stags=[x.name for x in proto_model.stagsData.stags],
            relation_type=KgRelationTypePF().from_proto(proto_model.relationTypeData.relationType)
        )


class AdditionalDataPF(ProtoFormat[AdditionalData, models.AdditionalData]):
    def from_proto(self, proto_model: AdditionalData) -> models.AdditionalData:
        ad_type = proto_model.WhichOneof("sealed_value")
        match ad_type:
            case "graphData":
                return models.AdditionalData(
                    owner=proto_model.graphData.owner.name.value,
                    workspace=proto_model.graphData.workspace.name.value,
                    stags=[],
                    relation_type=models.KgRelationType.DIRECT
                )
            case "stagsData":
                return models.AdditionalData(
                    owner="",
                    workspace="",
                    stags=[x.name for x in proto_model.stagsData.stags],
                    relation_type=models.KgRelationType.DIRECT
                )
            case "relationTypeData":
                return models.AdditionalData(
                    owner="",
                    workspace="",
                    stags=[],
                    relation_type=KgRelationTypePF().from_proto(proto_model.relationTypeData.relationType)
                )
            case "combData":
                return CombAdditionalDataPF().from_proto(proto_model.combData)
            case _:
                raise DeserializationError(f"Invalid type of additional data: {ad_type}")


class NotePF(ProtoFormat[Note, models.KgNote | None]):
    def from_proto(self, proto_model: Note) -> models.KgNote | None:
        match proto_model.WhichOneof("sealed_value"):
            case "text":
                if proto_model.text.body:
                    metadata = {}
                    for metadata_str in proto_model.text.metadata:
                        try:
                            obj = json.loads(metadata_str)
                            if isinstance(obj, dict):
                                for k, v in obj.items():
                                    if isinstance(v, str) and v:
                                        metadata[k] = v
                                    elif isinstance(v, (int, float, bool)):
                                        metadata[k] = str(v)
                        except json.JSONDecodeError:
                            pass
                    return models.KgNote(
                        text=proto_model.text.body,
                        # KgNote stores Unix epoch milliseconds internally.
                        timestamp=models.Timestamp(protobuf_timestamp_to_epoch_millis(proto_model.text.timestamp)),
                        metadata=metadata
                    )
                return None
            case _:
                return None


class TimestampFilterPF(ProtoFormat[TimestampFilter, TimestampFilterModel]):
    def from_proto(self, proto_model: TimestampFilter) -> TimestampFilterModel:
        ct: TimestampFilterComparisonTypeModel = TimestampFilterComparisonTypeModel.GT
        if proto_model.comparisonType == TimestampFilterComparisonType.LT:
            ct = TimestampFilterComparisonTypeModel.LT
        # OpenSearch date filters use Unix epoch milliseconds (epoch_millis mapping).
        return TimestampFilterModel(
            timestamp=protobuf_timestamp_to_epoch_millis(proto_model.timestamp),
            comparison_type=ct
        )


class TagPF(ProtoFormat[Tag, models.Tag]):
    def from_proto(self, proto_model: Tag) -> models.Tag:
        tag_type = proto_model.WhichOneof("sealed_value")
        match tag_type:
            case "uriTag":
                return models.Tag(value=proto_model.uriTag.name, is_stag=False)
            case "simpleTag":
                return models.Tag(value=proto_model.simpleTag.name, is_stag=False)
            case "semanticTag":
                return models.Tag(value=proto_model.semanticTag.name, is_stag=True)
            case _:
                raise DeserializationError(f"Invalid tag name: {tag_type}")

    def to_proto(self, model: models.Tag) -> Tag:
        if model.is_stag:
            return Tag(semanticTag=SemanticTag(name=model.value))
        return Tag(simpleTag=SimpleTag(name=model.value))


class ListEmbEntityPF(ProtoFormat[Iterable[UpdateResourceRequest], List[str | EmbEntity]]):
    _embedding_fetcher: EmbeddingFetcher

    def __init__(self, embedding_fetcher: EmbeddingFetcher):
        self._embedding_fetcher = embedding_fetcher

    @staticmethod
    def _create_emb_entity(uri: str, snippet: str, embedding: List[float], resource: DataUpdateResourceRequest):
        tags: list[str] = []
        stags: list[str] = []
        tag_pf = TagPF()
        for tag in resource.tags:
            tag_model = tag_pf.from_proto(tag)
            if tag_model.is_stag:
                stags.append(tag_model.value)
            else:
                tags.append(tag_model.value)
        return EmbEntity(
            snippet=snippet,
            embedding=embedding,
            resource_uri=uri,
            graphs=list(resource.graphs),
            owners=list(resource.owners),
            viewers=list(resource.viewers),
            workspaces=list(resource.workspaces),
            folders=list(resource.folders),
            private=resource.private,
            statuses=[f"{status.group}:{status.value}" for status in resource.statuses],
            # OpenSearch date fields use Unix epoch milliseconds (epoch_millis mapping).
            created_at=protobuf_timestamp_to_epoch_millis(resource.createdAt),
            last_modified=protobuf_timestamp_to_epoch_millis(resource.lastModified),
            tags=tags,
            stags=stags
        )

    def from_proto(self, proto_model: Iterable[UpdateResourceRequest]) -> List[str | EmbEntity]:
        resources = list(proto_model)
        _models: list[str | EmbEntity] = []
        snippets = []
        for resource in resources:
            match resource.WhichOneof("state"):
                case "updated":
                    if resource.updated:
                        for label in resource.updated.labels:
                            snippets.append(label)
                        for note in resource.updated.notes:
                            snippets.append(note)
                case _:
                    pass

        embeddings = self._embedding_fetcher.get_or_create(iter(snippets))

        for resource in resources:
            match resource.WhichOneof("state"):
                case "updated":
                    if resource.updated:
                        for label in resource.updated.labels:
                            embedding = embeddings.get(label)
                            if embedding:
                                _models.append(
                                    self._create_emb_entity(resource.resource_uri, label, embedding.to_list(),
                                                            resource.updated))
                        for note in resource.updated.notes:
                            embedding = embeddings.get(note)
                            if embedding:
                                _models.append(
                                    self._create_emb_entity(resource.resource_uri, note, embedding.to_list(),
                                                            resource.updated))
                case _:
                    if resource.deleted:
                        _models.append(resource.resource_uri)

        return _models


class KgIdPF(ProtoFormat[KgId, models.KgId]):
    def to_proto(self, model: models.KgId) -> KgId:
        if isinstance(model, models.KgIdUri):
            return KgId(uri=model.uri)
        elif isinstance(model, models.KgIdNumber):
            return KgId(number=model.number)
        raise SerializationError("Invalid type of KgId.")

    def from_proto(self, proto_model: KgId) -> models.KgId:
        id_type = proto_model.WhichOneof("value")
        match id_type:
            case "uri":
                return models.KgIdUri(uri=proto_model.uri)
            case "number":
                return models.KgIdNumber(number=proto_model.number)
            case _:
                raise DeserializationError(f"Invalid type of KgId: {id_type}")


class KgEntityPF(ProtoFormat[KgEntity, models.KgEntity]):
    @staticmethod
    def _metadata_text(value: models.KgEntityMetadataValue) -> str:
        raw_value = value.value
        if isinstance(raw_value, bool):
            return "true" if raw_value else "false"
        return str(raw_value)

    def to_proto(self, model: models.KgEntity) -> KgEntity:
        kg_id_pf = KgIdPF()
        metadata_proto: List[KgMetadata] = []
        for k, v in model.metadata.items():
            raw_value = v.value
            if isinstance(raw_value, str) and raw_value:
                metadata_proto.append(KgMetadata(key=k, text=raw_value))
            elif isinstance(raw_value, models.KgId):
                metadata_proto.append(KgMetadata(key=k, id=kg_id_pf.to_proto(raw_value)))
            elif isinstance(raw_value, (int, float, bool)):
                metadata_proto.append(KgMetadata(key=k, text=self._metadata_text(v)))
            elif isinstance(raw_value, models.Timestamp):
                metadata_proto.append(KgMetadata(key=k, text=str(raw_value)))
        return KgEntity(id=kg_id_pf.to_proto(model.id), name=model.name, stags=model.stags, tags=model.tags,
                        desc=model.desc_texts(), metadata=metadata_proto)

    def from_proto(self, proto_model: KgEntity) -> models.KgEntity:
        metadata: KgEntityMetadata = {}
        kg_id_pf = KgIdPF()
        kg_note_pf = NotePF()
        for metadata_value in proto_model.metadata:
            value_type = metadata_value.WhichOneof("value")
            match value_type:
                case "text":
                    metadata[metadata_value.key] = models.KgEntityMetadataValue.from_value(metadata_value.text)
                case "id":
                    metadata[metadata_value.key] = models.KgEntityMetadataValue.from_value(
                        kg_id_pf.from_proto(metadata_value.id)
                    )
                case _:
                    pass
        return models.KgEntity(
            id=KgIdPF().from_proto(proto_model.id),
            name=list(proto_model.name),
            stags=list(proto_model.stags),
            tags=list(proto_model.tags),
            desc=[KgNote.from_text(desc) for desc in proto_model.desc if desc],
            metadata=metadata
        )


class KgRelationTypePF(ProtoFormat[RelationType, models.KgRelationType]):
    def to_proto(self, model: models.KgRelationType) -> RelationType:
        match model:
            case models.KgRelationType.DIRECT:
                return RelationType.DIRECT
            case models.KgRelationType.TWO_HOPS:
                return RelationType.TWO_HOPS
            case models.KgRelationType.WEAK:
                return RelationType.WEAK

    def from_proto(self, proto_model: RelationType) -> models.KgRelationType:
        match proto_model:
            case RelationType.DIRECT:
                return models.KgRelationType.DIRECT
            case RelationType.TWO_HOPS:
                return models.KgRelationType.TWO_HOPS
            case RelationType.WEAK:
                return models.KgRelationType.WEAK


class KgRelationPF(ProtoFormat[KgRelation, models.KgRelation]):
    _entities: Optional[dict[str, models.KgEntity]]

    def __init__(self, entities: Optional[Iterable[models.KgEntity]] = None):
        if entities is None:
            self._entities = None
        else:
            self._entities = {}
            for entity in entities:
                self._entities[entity.id.id] = entity

    def to_proto(self, model: models.KgRelation) -> KgRelation:
        return KgRelation(sourceId=model.source.id.id, targetId=model.target.id.id, name=model.name)

    def from_proto(self, proto_model: KgRelation) -> models.KgRelation:
        if self._entities:
            source_entity = self._entities.get(proto_model.sourceId)
            target_entity = self._entities.get(proto_model.targetId)
            if source_entity and target_entity:
                return models.KgRelation(
                    source=source_entity,
                    target=target_entity,
                    name=proto_model.name
                )
        raise DeserializationError(
            f"Invalid ids of entities in KgRelation: source {proto_model.sourceId}, target {proto_model.targetId}")


class KgPF(ProtoFormat[Kg, models.Kg]):
    def to_proto(self, model: models.Kg) -> Kg:
        kg_entity_pf = KgEntityPF()
        kg_relation_pf = KgRelationPF()
        return Kg(
            entities=[kg_entity_pf.to_proto(e) for e in model.entities],
            relations=[kg_relation_pf.to_proto(r) for r in model.relations]
        )

    def from_proto(self, proto_model: Kg) -> models.Kg:
        kg_entity_pf = KgEntityPF()
        entities = [kg_entity_pf.from_proto(e) for e in proto_model.entities]
        kg_relation_pf = KgRelationPF(entities)
        return models.Kg(
            entities=[kg_entity_pf.from_proto(e) for e in proto_model.entities],
            relations=[kg_relation_pf.from_proto(r) for r in proto_model.relations]
        )


class IdPF(ProtoFormat[Id, str]):
    def to_proto(self, model: str) -> Id:
        return Id(name=Name(value=model))

    def from_proto(self, proto_model: Id) -> str:
        id_type = proto_model.WhichOneof("sealed_value")
        match id_type:
            case "name":
                return proto_model.name.value
            case "comp":
                for _id in proto_model.comp.ids:
                    try:
                        return self.from_proto(_id)
                    except DeserializationError:
                        pass
            case _:
                pass
        raise DeserializationError(f"Invalid id type {id_type}.")


class UserPF(ProtoFormat[User, models.User]):
    def to_proto(self, model: models.User) -> User:
        return User(id=IdPF().to_proto(model.id), email=model.email)

    def from_proto(self, proto_model: User) -> models.User:
        return models.User(id=IdPF().from_proto(proto_model.id), email=proto_model.email)


class ScopePF(ProtoFormat[Scope, models.Scope]):
    def to_proto(self, model: models.Scope) -> Scope:
        match model:
            case models.PublicScope():
                return Scope(scope=ScopeType.PUBLIC)
            case models.WorkspaceScope(workspace_id=workspace_id):
                return Scope(scope=ScopeType.WORKSPACE, value=workspace_id)
            case models.FolderScope(folder_id=folder_id, workspace_id=workspace_id):
                return Scope(scope=ScopeType.FOLDER, value=f"{workspace_id}:{folder_id}")
            case _:
                return Scope(scope=ScopeType.USER)

    def from_proto(self, proto_model: Scope) -> models.Scope:
        match proto_model.scope:
            case ScopeType.PUBLIC:
                return models.PublicScope()
            case ScopeType.USER:
                return models.UserScope()
            case ScopeType.WORKSPACE:
                return models.WorkspaceScope(workspace_id=proto_model.value)
            case ScopeType.FOLDER:
                pattern = r"(.+?):(.+)"
                match = re.fullmatch(pattern, proto_model.value)
                if match:
                    workspace_id, folder_id = match.groups()
                    return models.FolderScope(folder_id=folder_id, workspace_id=workspace_id)
                raise DeserializationError(f"Invalid folder scope.")
            case _:
                raise DeserializationError(f"Invalid scope type: {proto_model.scope}")


class PermissionsPF(ProtoFormat[Permissions, models.Permissions]):
    @staticmethod
    def _permission_level_to_proto(p: models.PermissionLevel) -> PermissionLevel:
        match p:
            case models.PermissionLevel.CAN_ADD:
                return PermissionLevel.CanAdd
            case models.PermissionLevel.CAN_REMOVE:
                return PermissionLevel.CanRemove
            case _:
                return PermissionLevel.CanRead

    @staticmethod
    def _permission_level_from_proto(p: PermissionLevel) -> models.PermissionLevel:
        match p:
            case PermissionLevel.CanAdd:
                return models.PermissionLevel.CAN_ADD
            case PermissionLevel.CanRemove:
                return models.PermissionLevel.CAN_REMOVE
            case _:
                return models.PermissionLevel.CAN_READ

    def _folder_permissions_to_proto(self, fid: str, fp: Iterable[models.PermissionLevel]):
        return FolderPermissions(name=fid, perm=[self._permission_level_to_proto(x) for x in fp])

    def _workspace_permissions_to_proto(self, wid: str, wp: models.WorkspacePermissions):
        return WorkspacePermissions(name=wid, role=wp.role.name.lower(),
                                    folders=[self._folder_permissions_to_proto(k, v) for k, v in wp.folders.items()])

    def to_proto(self, model: models.Permissions) -> Permissions:
        return Permissions(workspaces=[self._workspace_permissions_to_proto(k, v) for k, v in model.workspaces.items()])

    def from_proto(self, proto_model: Permissions) -> models.Permissions:
        return models.Permissions(workspaces={workspace.name: models.WorkspacePermissions(
            role=models.Role.from_str(workspace.role),
            folders={folder.name: set(self._permission_level_from_proto(p) for p in folder.perm)
                     for folder in workspace.folders}
        ) for workspace in proto_model.workspaces})


class TaskInfoPF(ProtoFormat[TaskInfo, TaskSnapshot]):
    def to_proto(self, model: TaskSnapshot) -> TaskInfo:
        return TaskInfo(
            # TaskManager keeps Unix epoch seconds; protobuf Timestamp splits them into seconds and nanos.
            startedAt=epoch_seconds_to_protobuf_timestamp(model.started_at),
            progress=(model.current_step / model.total_steps if model.total_steps > 0.0 else model.current_step),
            logs=[TaskLog(timestamp=epoch_seconds_to_protobuf_timestamp(log.timestamp), name=log.name, msg=log.message)
                  for log in model.logs],
            partialResults=[pr.to_json().to_json_str() for pr in model.partial_results]
        )
