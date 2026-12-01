package org.rknown.backend.api.operations.sla

import org.apache.jena.rdf.model.Model
import org.rknown.backend.api.models.Services
import org.rknown.backend.api.operations.DataOps
import org.rknown.backend.core.http.util.ImmutableModel
import org.rknown.backend.core.models
import org.rknown.backend.core.models.Path.DirectPath
import org.rknown.backend.core.models._
import org.rknown.backend.core.models.data.{BoostingResource, DescribedConcept, FulltextSortBy, RelatedNodesSortBy, StatusFilter, Tag, TimestampFilter}
import org.rknown.backend.core.models.dataversions.Revisioned
import org.rknown.backend.core.models.sla.Entity.localhost
import org.rknown.backend.core.models.sla.{Entity, Event}
import org.rknown.backend.core.protobuf.services.SimilarResource
import org.rknown.backend.core.rdf.Triple.StringTriple
import org.rknown.backend.core.util.{Boosted, FutureOps}

import scala.concurrent.{ExecutionContext, Future}

class SlaDataOps(user: User, dataOps: DataOps)(implicit services: Services, ec: ExecutionContext) extends DataOps {
  def entity(user: models.User): Entity = user.id.extract[Id.Ip].filter(_ => models.User.isGuest(user)).map(x => Entity.Ip(x.ip)).orElse(user.id.extract[Id.Name].map(Entity.User)).getOrElse(localhost)

  def insertData(graph: Graph, data: ImmutableModel, revision: Long, forced: Boolean, waitForIndexing: Boolean): Future[Revisioned[FutureOps.NoData]] = {
    graph.futureId1.flatMap { idName =>
      services.graphsRevisions.transaction(idName, revision, forced) {
        dataOps.insertData(graph, data, revision, forced, waitForIndexing).map(_.data)
      }
    }
  }

  def getData(graph: Graph): Future[Revisioned[Model]] = {
    graph.futureId1.flatMap { idName =>
      services.graphsRevisions.revisioned(idName)(dataOps.getData(graph)).map(_.map(_.data))
    }
  }

  def describeResource(resources: Seq[String], scopes: Set[Scope]): Future[Seq[DescribedConcept]] = dataOps.describeResource(resources, scopes)

  def fulltext(text: String, limit: Int, scopes: Set[Scope], tags: Set[Tag], notTags: Set[Tag], timestampFilter: Set[TimestampFilter], statusFilter: StatusFilter, sort: Iterable[FulltextSortBy]): Future[Seq[FulltextResultItem]] = {
    services.sla.fixedLimit(Event("fulltext", entity(user))).flatMap {
      case Some(maxLimit) => dataOps.fulltext(text, math.min(limit, maxLimit.limit.toInt), scopes, tags, notTags, timestampFilter, statusFilter, sort)
      case None => dataOps.fulltext(text, limit, scopes, tags, notTags, timestampFilter, statusFilter, sort)
    }
  }

  def fulltextRelatedTags(text: String, limit: Int, scopes: Set[Scope], tags: Set[Tag]): Future[Seq[Path.RelatedTag]] = {
    dataOps.fulltextRelatedTags(text, math.min(limit, 100), scopes, tags)
  }

  def relatedResourcesFromText(text: String, limit: Int, scopes: Set[Scope], tags: Set[Tag], timestampFilter: Set[TimestampFilter], statusFilter: StatusFilter): Future[Seq[SimilarResource]] = {
    dataOps.relatedResourcesFromText(text, limit, scopes, tags, timestampFilter, statusFilter)
  }

  def relatedResources(resources: Seq[Boosted[String]], boostingResources: Seq[BoostingResource[String]], tags: Set[Tag], notTags: Set[Tag], limit: Int, scopes: Set[Scope], options: Seq[String], sort: Iterable[RelatedNodesSortBy]): Future[Seq[Path.RelatedNodeTo]] = {
    services.sla(Event("relatedConcepts", entity(user)))(_.fixedLimit match {
      case Some(maxLimit) => dataOps.relatedResources(resources, boostingResources, tags, notTags, math.min(limit, maxLimit.limit.toInt), scopes, options, sort)
      case None => dataOps.relatedResources(resources, boostingResources, tags, notTags, limit, scopes, options, sort)
    })
  }

  def relatedTags(resources: Seq[Boosted[String]], graphResources: Seq[BoostingResource[String]], tags: Set[Tag], limit: Int, scopes: Set[Scope], options: Seq[String]): Future[Seq[Path.RelatedTag]] = {
    dataOps.relatedTags(resources, graphResources, tags, math.min(limit, 100), scopes, options)
  }

  def directPaths(resources: Seq[String], exclude: Seq[StringTriple], limit: Int, scopes: Seq[Scope]): Future[Seq[DirectPath]] = {
    dataOps.directPaths(resources, exclude, limit, scopes)
  }

  def mergeResources(workspace: Option[Workspace], sources: Seq[String], target: String, newLabel: Option[String]): Future[FutureOps.NoData] = dataOps.mergeResources(workspace, sources, target, newLabel)
}
