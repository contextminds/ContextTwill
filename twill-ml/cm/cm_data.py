from itertools import batched
from typing import Iterable, List, cast

import grpc

from cm.core import is_empty, timestamp_to_iso_datetime
from cm.models import User, Scope, Permissions, KgEntity, KgIdUri, Tag, \
    KgEntityNeighbour, KgEntityMetadata, KgNote, KgEntityMetadataValue, Timestamp
from cm.proto_formats import UserPF, ScopePF, PermissionsPF, TagPF, NotePF, AdditionalDataPF, \
    protobuf_timestamp_to_epoch_millis
from models.boosted_pb2 import BoostedString
from models.data.concept_pb2 import DescribedConcept
from models.data.path_pb2 import BoostingResource
from services.data_pb2 import DataDescribeResourceRequest, DataDescribeResourceReply, DataRelatedNodesRequest, \
    DataRelatedNodesReply
from services.data_pb2_grpc import DataServiceStub

RESOURCE_STATUS_METADATA_GROUPS = {
    "status",
    "summary",
    "strategicCategory",
    "validFrom",
    "validTo",
    "needsBoard",
    "itemDate",
    "refersToTime",
    "dueDate",
    "priority",
    "customerStage",
    "relationToUs",
    "targetVersion"
}


class CmDataService:
    _channel: grpc.Channel
    _stub: DataServiceStub

    def __init__(self, hostname: str, port: int):
        self._channel = grpc.insecure_channel(f"{hostname}:{port}")
        self._stub = DataServiceStub(self._channel)

    def close(self):
        self._channel.close()

    def related_resources(self, resource: KgEntity, boosting_resources: Iterable[str], user: User, limit: int,
                          scopes: Iterable[Scope], permissions: Permissions) -> Iterable[KgEntityNeighbour]:
        scope_pf = ScopePF()
        tag_pf = TagPF()
        additional_data_pf = AdditionalDataPF()
        response: DataRelatedNodesReply = self._stub.DataRelatedNodes(DataRelatedNodesRequest(
            user=UserPF().to_proto(user),
            resources=[BoostedString(value=resource.id.id, boost=1.0)],
            boostingResources=[BoostingResource(resource=BoostedString(value=x, boost=1.0), exclude=True)
                               for x in boosting_resources],
            types=[],
            notTypes=[tag_pf.to_proto(Tag("map", True)), tag_pf.to_proto(Tag("contentStyle", True))],
            limit=limit,
            scopes=[scope_pf.to_proto(scope) for scope in scopes],
            permissions=PermissionsPF().to_proto(permissions),
            options=["-w"]
        ))
        neighbours: list[KgEntityNeighbour] = []
        for related_node in response.relatedNodes:
            additional_data = additional_data_pf.from_proto(related_node.additionalData)
            related_entity = KgEntity(
                id=KgIdUri(uri=f"{related_node.resource.prefix.nameSpace}{related_node.resource.localName}"),
                name=[label.value for label in related_node.labels],
                stags=additional_data.stags,
                tags=[],
                desc=[],
                metadata={}
            )
            neighbour = KgEntityNeighbour(
                entity=related_entity,
                relation_type=additional_data.relation_type
            )
            neighbours.append(neighbour)
        return neighbours

    def describe_resources(self, resources: Iterable[str], user: User, scopes: Iterable[Scope],
                           permissions: Permissions) -> List[KgEntity]:
        (_is_empty, resources) = is_empty(resources)
        if _is_empty:
            return []
        scope_pf = ScopePF()
        tag_pf = TagPF()
        note_pf = NotePF()

        permissions_proto = PermissionsPF().to_proto(permissions)
        scopes_proto = [scope_pf.to_proto(scope) for scope in scopes]
        user_proto = UserPF().to_proto(user)

        result: List[KgEntity] = []

        for batch in batched(resources, 100):
            response: DataDescribeResourceReply = self._stub.DataDescribeResource(DataDescribeResourceRequest(
                user=user_proto,
                resources=batch,
                scopes=scopes_proto,
                permissions=permissions_proto
            ))
            for x in cast(Iterable[DescribedConcept], response.describedResources):
                # Described resource metadata is normalized to Unix epoch milliseconds before formatting.
                last_modified_ms = protobuf_timestamp_to_epoch_millis(x.lastModified)
                created_at_ms = protobuf_timestamp_to_epoch_millis(x.createdAt)
                metadata: KgEntityMetadata = {
                    "lastModified": KgEntityMetadataValue.from_value(
                        timestamp_to_iso_datetime(last_modified_ms, milliseconds=True)
                    ),
                    "createdAt": KgEntityMetadataValue.from_value(
                        timestamp_to_iso_datetime(created_at_ms, milliseconds=True)
                    )
                }
                for status in x.statuses:
                    if status.group:
                        metadata[status.group] = KgEntityMetadataValue.from_value(
                            status.value,
                            # Status metadata stores Unix epoch milliseconds internally.
                            Timestamp(protobuf_timestamp_to_epoch_millis(status.timestamp))
                        )
                result.append(KgEntity(
                    id=KgIdUri(uri=f"{x.id.prefix.nameSpace}{x.id.localName}"),
                    name=[label.value for label in x.labels],
                    stags=[tag_model.value for tag in x.tags if (tag_model := tag_pf.from_proto(tag.tag)).is_stag],
                    tags=[tag_model.value for tag in x.tags if not (tag_model := tag_pf.from_proto(tag.tag)).is_stag],
                    desc=[cast(KgNote, note_model) for note in x.notes if (note_model := note_pf.from_proto(note.note))],
                    metadata=metadata
                ))
        return result
