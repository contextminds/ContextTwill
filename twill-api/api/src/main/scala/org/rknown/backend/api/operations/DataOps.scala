package org.rknown.backend.api.operations

import org.apache.jena.rdf.model.Model
import org.rknown.backend.core.http.util.ImmutableModel
import org.rknown.backend.core.models.Path.DirectPath
import org.rknown.backend.core.models._
import org.rknown.backend.core.models.data.{BoostingResource, DescribedConcept, FulltextSortBy, RelatedNodesSortBy, StatusFilter, Tag, TimestampFilter}
import org.rknown.backend.core.models.dataversions.Revisioned
import org.rknown.backend.core.protobuf.services.SimilarResource
import org.rknown.backend.core.rdf.Triple.StringTriple
import org.rknown.backend.core.util.Boosted
import org.rknown.backend.core.util.FutureOps.NoData

import scala.concurrent.Future

/**
  * Created by Vaclav Zeman on 14. 11. 2017.
  */
trait DataOps {

  def insertData(graph: Graph, data: ImmutableModel, revision: Long, forced: Boolean, waitForIndexing: Boolean): Future[Revisioned[NoData]]

  def getData(graph: Graph): Future[Revisioned[Model]]

  def describeResource(resources: Seq[String], scopes: Set[Scope]): Future[Seq[DescribedConcept]]

  def fulltext(text: String, limit: Int, scopes: Set[Scope], tags: Set[Tag], notTags: Set[Tag], timestampFilter: Set[TimestampFilter], statusFilter: StatusFilter, sort: Iterable[FulltextSortBy]): Future[Seq[FulltextResultItem]]

  def fulltextRelatedTags(text: String, limit: Int, scopes: Set[Scope], tags: Set[Tag]): Future[Seq[Path.RelatedTag]]

  def relatedResourcesFromText(text: String, limit: Int, scopes: Set[Scope], tags: Set[Tag], timestampFilter: Set[TimestampFilter], statusFilter: StatusFilter): Future[Seq[SimilarResource]]

  def relatedResources(resources: Seq[Boosted[String]], boostingResources: Seq[BoostingResource[String]], tags: Set[Tag], notTags: Set[Tag], limit: Int, scopes: Set[Scope], options: Seq[String], sort: Iterable[RelatedNodesSortBy]): Future[Seq[Path.RelatedNodeTo]]

  def relatedTags(resources: Seq[Boosted[String]], graphResources: Seq[BoostingResource[String]], tags: Set[Tag], limit: Int, scopes: Set[Scope], options: Seq[String]): Future[Seq[Path.RelatedTag]]

  def directPaths(resources: Seq[String], exclude: Seq[StringTriple], limit: Int, scopes: Seq[Scope]): Future[Seq[DirectPath]]

  def mergeResources(workspace: Option[Workspace], sources: Seq[String], target: String, newLabel: Option[String]): Future[NoData]

}
