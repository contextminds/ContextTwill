package org.rknown.backend.api.operations.remote

import org.apache.jena.rdf.model.Model
import org.apache.pekko.actor.typed.ActorSystem
import org.apache.pekko.stream.scaladsl.Sink
import org.rknown.backend.api.models.Services
import org.rknown.backend.api.operations.{DataOps, UserOps}
import org.rknown.backend.core.http.util.ImmutableModel
import org.rknown.backend.core.models.Path.DirectPath
import org.rknown.backend.core.models._
import org.rknown.backend.core.models.data.{BoostingResource, DescribedConcept, FulltextSortBy, RelatedNodesSortBy, StatusFilter, Tag, TimestampFilter}
import org.rknown.backend.core.models.dataversions.Revisioned
import org.rknown.backend.core.node.msg
import org.rknown.backend.core.proto.CommonFormats._
import org.rknown.backend.core.proto.DataFormats._
import org.rknown.backend.core.proto.ModelFormats._
import org.rknown.backend.core.proto.ProtoConversions.PimpedModelForProto
import org.rknown.backend.core.proto.RdfFormats._
import org.rknown.backend.core.protobuf.services.{FulltextResultItem => _, _}
import org.rknown.backend.core.rdf.Triple.StringTriple
import org.rknown.backend.core.util.Boosted
import org.rknown.backend.core.util.FutureOps.NoData

import scala.concurrent.{ExecutionContext, Future}

/**
  * Created by Vaclav Zeman on 21. 11. 2017.
  */
class DefaultDataOps(user: User)(implicit ec: ExecutionContext, actorSystem: ActorSystem[_], services: Services, userToUserOps: User => UserOps) extends DataOps {

  def insertData(graph: Graph, data: ImmutableModel, revision: Long, forced: Boolean, waitForIndexing: Boolean): Future[Revisioned[NoData]] = {
    services.userNode ! msg.Graph.Update(graph, None, None, None, newLinkSharingId = false, None, None, None)
    services.data.dataInsertGraphData(DataInsertGraphDataRequest(Option(graph).toProto, Option(data).toProto, waitForIndexing)).map(_ => Revisioned(NoData))
  }

  def getData(graph: Graph): Future[Revisioned[Model]] = {
    services.data.dataGet(graph.toProto).map(x => Revisioned(x.fromProto[Model]))
  }

  def describeResource(resources: Seq[String], scopes: Set[Scope]): Future[Seq[DescribedConcept]] = {
    user.getPermissions.flatMap { permissions =>
      services.data.dataDescribeResource(DataDescribeResourceRequest(Option(user).toProto, resources, scopes.toProto, Option(permissions).toProto)).map(_.describedResources.fromProto[Seq[DescribedConcept]])
    }
  }

  def fulltext(text: String, limit: Int, scopes: Set[Scope], tags: Set[Tag], notTags: Set[Tag], timestampFilter: Set[TimestampFilter], statusFilter: StatusFilter, sort: Iterable[FulltextSortBy]): Future[Seq[FulltextResultItem]] = {
    user.getPermissions.flatMap { permissions =>
      services.data
        .dataFulltext(DataFulltextRequest(Option(user).toProto, text, limit, scopes.toProto, tags.toProto, notTags.toProto, statusFilter.toProto, timestampFilter.toProto, Option(permissions).toProto, sort.toProto))
        .map(_.concepts.fromProto[Seq[FulltextResultItem]])
    }
  }

  def fulltextRelatedTags(text: String, limit: Int, scopes: Set[Scope], tags: Set[Tag]): Future[Seq[Path.RelatedTag]] = {
    user.getPermissions.flatMap { permissions =>
      services.data
        .dataRelatedTypes(DataRelatedTypesRequest(DataRelatedTypesRequest.Value.FulltextRequest(DataFulltextRequest(Option(user).toProto, text, limit, scopes.toProto, tags.toProto, Nil, Nil, Nil, Option(permissions).toProto, Nil))))
        .map(_.relatedTypes.fromProto[Seq[Path.RelatedTag]])
    }
  }

  def relatedResourcesFromText(text: String, limit: Int, scopes: Set[Scope], tags: Set[Tag], timestampFilter: Set[TimestampFilter], statusFilter: StatusFilter): Future[Seq[SimilarResource]] = {
    user.getPermissions.flatMap { permissions =>
      services.ml.api.getSimilarResources(GetSimilarResourcesRequest(
        Option(user).toProto,
        Option(permissions).toProto,
        scopes.toProto,
        text,
        limit,
        tags.toProto,
        statusFilter.toProto,
        timestampFilter.toProto
      )).map(_.resources)
    }
  }

  def relatedResources(resources: Seq[Boosted[String]], boostingResources: Seq[BoostingResource[String]], tags: Set[Tag], notTags: Set[Tag], limit: Int, scopes: Set[Scope], options: Seq[String], sort: Iterable[RelatedNodesSortBy]): Future[Seq[Path.RelatedNodeTo]] = {
    user.getPermissions.flatMap { permissions =>
      services.data
        .dataRelatedNodes(DataRelatedNodesRequest(Option(user).toProto, resources.toProto, boostingResources.toProto, tags.toProto, notTags.toProto, limit, scopes.toProto, Option(permissions).toProto, options, sort.toProto))
        .map(_.relatedNodes.fromProto[Seq[Path.RelatedNodeTo]])
    }
  }

  def relatedTags(resources: Seq[Boosted[String]], graphResources: Seq[BoostingResource[String]], tags: Set[Tag], limit: Int, scopes: Set[Scope], options: Seq[String]): Future[Seq[Path.RelatedTag]] = {
    user.getPermissions.flatMap { permissions =>
      services.data
        .dataRelatedTypes(DataRelatedTypesRequest(DataRelatedTypesRequest.Value.RelatedNodesRequest(DataRelatedNodesRequest(Option(user).toProto, resources.toProto, graphResources.toProto, tags.toProto, Nil, limit, scopes.toProto, Option(permissions).toProto, options))))
        .map(_.relatedTypes.fromProto[Seq[Path.RelatedTag]])
    }
  }

  def mergeResources(workspace: Option[Workspace], sources: Seq[String], target: String, newLabel: Option[String]): Future[NoData] = {
    user.getPermissions.flatMap { permissions =>
      services.data.resolveSameAsResources(ResolveSameAsResourcesRequest(
        Option(user).toProto,
        Option(permissions).toProto,
        Option(workspace.flatMap(_.optId1) match {
          case Some(id) => Scope.Workspace(id).asInstanceOf[Scope]
          case None => Scope.User.asInstanceOf[Scope]
        }).toProto,
        sources,
        target,
        newLabel.getOrElse("")
      ))
    }.fromProto
  }

  def directPaths(resources: Seq[String], exclude: Seq[StringTriple], limit: Int, scopes: Seq[Scope]): Future[Seq[DirectPath]] = {
    user.getPermissions.flatMap { permissions =>
      services.data.dataPaths(DataPathsRequest(
        Option(user).toProto,
        resources,
        exclude.toProto,
        limit,
        scopes.toProto,
        Option(permissions).toProto
      )).map(_.fromProto).runWith(Sink.seq)
    }
  }
}
