package org.rknown.backend.data

import com.google.protobuf.empty.Empty
import io.grpc.Status
import org.apache.jena.rdf.model.Model
import org.apache.pekko.NotUsed
import org.apache.pekko.actor.typed.ActorSystem
import org.apache.pekko.grpc.scaladsl.Metadata
import org.apache.pekko.stream.scaladsl.Source
import org.rknown.backend.core.http.client.ExclusiveConnectionPool
import org.rknown.backend.core.models._
import org.rknown.backend.core.models.data.{BoostingResource, StatusFilter, Tag, TimestampFilter}
import org.rknown.backend.core.pekko.ExecutionContexts
import org.rknown.backend.core.proto.CommonFormats._
import org.rknown.backend.core.proto.DataFormats._
import org.rknown.backend.core.proto.GrpcStatus.PimpedStatus
import org.rknown.backend.core.proto.ModelFormats._
import org.rknown.backend.core.proto.ProtoConversions._
import org.rknown.backend.core.proto.RdfFormats._
import org.rknown.backend.core.{models, protobuf}
import org.rknown.backend.core.protobuf.models.data
import org.rknown.backend.core.protobuf.models.data.{DescribedConcept, PathRelatedNode, PathRelatedType}
import org.rknown.backend.core.protobuf.services.DataRelatedTypesRequest.Value
import org.rknown.backend.core.protobuf.services._
import org.rknown.backend.core.rdf.Triple.StringTriple
import org.rknown.backend.core.util.{Boosted, HowLong}
import org.rknown.backend.data.fulltext.Fulltext
import org.rknown.backend.data.models.Options
import org.rknown.backend.data.operations.OpsBuilder._
import org.rknown.backend.data.repository.index.{DirectRelationIndex, GraphResourcesIndex, ResourceIndex}

import scala.concurrent.{ExecutionContext, Future}
import scala.language.postfixOps

/**
  * Created by Vaclav Zeman on 23. 11. 2017.
  */
class Service(elasticSearchReader: ExclusiveConnectionPool[ElasticSearchReader])(implicit actorSystem: ActorSystem[_], ecs: ExecutionContexts, fulltext: Fulltext, resourceIndex: ResourceIndex, graphResourcesIndex: GraphResourcesIndex, directRelationIndex: DirectRelationIndex) extends DataServicePowerApi {

  private implicit val ec: ExecutionContext = ecs[ExecutionContexts.Background]

  def resolveSameAsResources(in: ResolveSameAsResourcesRequest, metadata: Metadata): Future[Empty] = pathsOps.resolveSameAsResources(in.user.fromProto[User], in.permissions.fromProto[Permissions], in.scope.fromProto[Scope], in.sources, in.target, Option(in.newLabel).map(_.trim).filter(_.nonEmpty)).toProto

  def graphUpdate(in: GraphUpdateRequest, metadata: Metadata): Future[Empty] = in.graph.fromProto[Graph].update(if (in.hasIsPrivate) Some(in.isPrivate) else None, if (in.hasViewers) Some(in.viewers.iterator.map(x => Email(x.email)).toSet) else None, if (in.hasName) Some(in.name) else None).toProto

  def graphDelete(in: protobuf.models.Graph, metadata: Metadata): Future[Empty] = in.fromProto[Graph].delete(true).toProto

  def graphTransferOwnership(in: GraphTransferOwnershipRequest, metadata: Metadata): Future[Empty] = in.graph.fromProto[Graph].transferOwnership(in.user.fromProto[User]).toProto

  def dataCopyTo(in: DataCopyToRequest, metadata: Metadata): Future[Empty] = Graph.copy(in.user.fromProto[User], in.ids.view.map(x => Id.Name(x.source) -> Id.Name(x.target)), in.target.fromProto).toProto

  def dataInsertGraphData(in: DataInsertGraphDataRequest, metadata: Metadata): Future[Empty] = in.graph.fromProto[Graph].saveData(HowLong.howLong("graph parsing")(in.data.fromProto[Model]), in.waitForIndexing).toProto

  def dataGet(in: protobuf.models.Graph, metadata: Metadata): Future[protobuf.models.rdf.Model] = in.fromProto.getData.toProto

  def dataDescribeResource(in: DataDescribeResourceRequest, metadata: Metadata): Future[DataDescribeResourceReply] = describeOps.describeLocalResource(in.resources, in.user.fromProto[User], in.permissions.fromProto[Permissions], in.scopes.fromProto[Set[Scope]].toLocalScopes).toProtoIn(x => DataDescribeResourceReply(x.toProto[Seq[DescribedConcept]]))

  def dataRelatedNodes(in: DataRelatedNodesRequest, metadata: Metadata): Future[DataRelatedNodesReply] = pathsOps.relatedNodes(in.user.fromProto[User], in.resources.fromProto[Seq[Boosted[String]]], in.boostingResources.fromProto[Seq[BoostingResource[String]]], in.types.fromProto[Set[Tag]], in.notTypes.fromProto[Set[Tag]], in.limit, in.permissions.fromProto[Permissions], in.scopes.fromProto[Set[Scope]].toLocalScopes, Status.INVALID_ARGUMENT.handle(Options.RelatedConcepts(in.options)), in.sort.fromProto[Seq[models.data.RelatedNodesSortBy]]).toProtoIn(x => DataRelatedNodesReply(x.toProto[Seq[PathRelatedNode]]))

  def dataRelatedTypes(in: DataRelatedTypesRequest, metadata: Metadata): Future[DataRelatedTypesReply] = in.value match {
    case Value.Empty => Future.failed(Status.INVALID_ARGUMENT.asGrpcException)
    case Value.RelatedNodesRequest(in) => pathsOps.relatedTypes(in.user.fromProto[User], in.resources.fromProto[Seq[Boosted[String]]], in.boostingResources.fromProto[Seq[BoostingResource[String]]], in.types.fromProto[Set[Tag]], in.notTypes.fromProto[Set[Tag]], in.limit, in.permissions.fromProto[Permissions], in.scopes.fromProto[Set[Scope]].toLocalScopes, Status.INVALID_ARGUMENT.handle(Options.RelatedConcepts(in.options))).toProtoIn(x => DataRelatedTypesReply(x.toProto[Seq[PathRelatedType]]))
    case Value.FulltextRequest(in) => elasticSearchReader.useExclusiveRequestor(implicit er => fulltextOps.relatedTypes(in.user.fromProto[User], in.text, in.limit, in.scopes.fromProto[Set[Scope]].toLocalScopes, in.tags.fromProto[Set[Tag]], in.permissions.fromProto[Permissions])).toProtoIn(x => DataRelatedTypesReply(x.toProto))
  }

  def dataPaths(in: DataPathsRequest, metadata: Metadata): Source[data.DirectPath, NotUsed] = pathsOps.graphPathsBetween(in.user.fromProto[User], in.graphResources.toSet, in.exclude.fromProto[Set[StringTriple]], in.limit, in.permissions.fromProto[Permissions], in.scopes.fromProto[Set[Scope]].toLocalScopes).map(_.toProto).mapError(Status.INTERNAL.mapError(_))

  def dataFulltext(in: DataFulltextRequest, metadata: Metadata): Future[DataFulltextReply] = elasticSearchReader.useExclusiveRequestor(implicit er => fulltextOps.localFulltext(in.user.fromProto[User], in.text, in.limit, in.scopes.fromProto[Set[Scope]].toLocalScopes, in.tags.fromProto[Set[Tag]], in.notTags.fromProto[Set[Tag]], in.timestampFilter.fromProto[Set[TimestampFilter]], in.statusFilter.fromProto[StatusFilter], in.permissions.fromProto[Permissions], in.sort.fromProto[Seq[models.data.FulltextSortBy]])).toProtoIn(x => DataFulltextReply(x.toProto))

  def workspaceDelete(in: protobuf.models.Workspace, metadata: Metadata): Future[Empty] = in.fromProto.delete().toProto

  def folderAddGraph(in: FolderAddGraphRequest, metadata: Metadata): Future[Empty] = in.folder.fromProto[Folder].addGraph(in.graph.fromProto[Graph]).toProto

  def folderRemoveGraph(in: FolderRemoveGraphRequest, metadata: Metadata): Future[Empty] = in.folder.fromProto[Folder].removeGraph(in.graph.fromProto[Graph]).toProto

  def folderDelete(in: protobuf.models.Folder, metadata: Metadata): Future[Empty] = in.fromProto.delete().toProto

  def update(in: Empty, metadata: Metadata): Future[UpdateReply] = updateOps.update.toProtoIn(UpdateReply(_))
}

/*class Service(val selfNode: TypedMember[MemberType.Data.type],
              elasticSearchReader: ExclusiveConnectionPool[ElasticSearchReader])
             (implicit actorSystem: ActorSystem[_],
                  ecs: ExecutionContexts,
                  fulltext: Fulltext) extends ProxyService[MemberType.Data.type] {

  private implicit val ec: ExecutionContext = ecs[NodeExecutionContexts.NodeProxy]

  val receiveNodeRequest: PartialFunction[Msg, Future[Any]] = {
    //graph ops
    case msg.Graph.Update(graph, _, isPrivate, _, viewers, _, _) => graph.update(isPrivate, viewers)
    case msg.Graph.Delete(graph) => graph.delete()
    case msg.Graph.TransferOwnership(graph, user) => graph.transferOwnership(user)
    case msg.Data.CopyTo(user, ids, target) => Graph.copy(user, ids, target)
    case msg.Data.InsertGraphData(graph, data) => data match {
      case ImmutableModel.NoCheckingModel(model) => graph.saveData(model)
      case _ => Future.failed[NoData](InvalidInputData)
    }
    case msg.Data.Get(graph) => graph.getData
    //workspace ops
    case msg.Workspace.Delete(workspace) => workspace.delete()
    case msg.Folder.AddGraphToFolder(graph, folder) => folder.addGraph(graph)
    case msg.Folder.RemoveGraphFromFolder(graph, folder) => folder.removeGraph(graph)
    case msg.Folder.Delete(folder) => folder.delete()
    //describe ops
    case msg.Data.DescribeResource(user, resource, scopes, permissions) => describeOps.describeResource(resource, user, permissions, scopes)
    //path ops
    case msg.Data.RelatedNodes(user, resource, graphResources, types, limit, scopes, permissions) => pathsOps.relatedNodes(user, resource, graphResources, types, limit, permissions, scopes)
    case msg.Data.GraphRelatedNodes(user, graphResources, types, limit, scopes, permissions) => pathsOps.graphRelatedNodes(user, graphResources, types, limit, permissions, scopes)
    case msg.Data.PathsBetween(user, resource, graphResources, exclude, limit, directOnly, scopes, permissions) => pathsOps.pathsBetween(user, resource, graphResources, exclude, limit, directOnly, permissions, scopes)
    case msg.Data.GraphPathsBetween(user, graphResources, exclude, limit, directOnly, scopes, permissions) => pathsOps.graphPathsBetween(user, graphResources, exclude, limit, directOnly, permissions, scopes)
    case msg.Data.RelatedTypes(user, graphResources, scopes, permissions) => pathsOps.relatedTypes(user, graphResources, permissions, scopes)
    //fulltext ops
    case msg.Data.Fulltext(user, text, limit, scopes, tags, permissions) => elasticSearchReader.useExclusiveRequestor(implicit er => fulltextOps.fulltext(user, text, limit, scopes, tags, permissions))
    case msg.Graph.Fulltext(text, locale, limit, _, _) => elasticSearchReader.useExclusiveRequestor(implicit er => fulltextOps.dbpediaGraphFulltext(text, locale, limit))
    //update ops
    case Msg.Update => updateOps.update
    //cron ops
    case Msg.Cron("persist") =>
      implicit val ec: ExecutionContext = ecs[ExecutionContexts.Background]
      Future {
        ResourceIndex.checkLifetime(1 day)
        DirectRelationIndex.checkLifetime(1 day)
        GraphIndex.checkLifetime(1 day)
        NoData
      }.logFailed()
  }

}*/