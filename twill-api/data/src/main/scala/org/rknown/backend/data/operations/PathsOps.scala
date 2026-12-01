package org.rknown.backend.data.operations

import org.apache.pekko.NotUsed
import org.apache.pekko.stream.scaladsl.Source
import org.rknown.backend.core.models.Path.DirectPath
import org.rknown.backend.core.models.Scope.LocalScope
import org.rknown.backend.core.models.data.{BoostingResource, RelatedNodesSortBy, Tag}
import org.rknown.backend.core.models.{Path, Permissions, Scope, User}
import org.rknown.backend.core.rdf.Triple.StringTriple
import org.rknown.backend.core.util.Boosted
import org.rknown.backend.core.util.FutureOps.NoData
import org.rknown.backend.data.models.Options

import scala.concurrent.Future

/**
  * Created by Vaclav Zeman on 27. 11. 2017.
  */
trait PathsOps {

  def relatedNodes(user: User, resources: Seq[Boosted[String]], boostingResources: Seq[BoostingResource[String]], types: Set[Tag], notTypes: Set[Tag], limit: Int, permissions: Permissions, scopes: Set[LocalScope], options: Options.RelatedConcepts, sort: Iterable[RelatedNodesSortBy]): Future[Seq[Path.RelatedNodeTo]]

  def relatedTypes(user: User, resources: Seq[Boosted[String]], boostingResources: Seq[BoostingResource[String]], types: Set[Tag], notTypes: Set[Tag], limit: Int, permissions: Permissions, scopes: Set[LocalScope], options: Options.RelatedConcepts): Future[Seq[Path.RelatedTag]]

  def graphPathsBetween(user: User, graphResources: Set[String], exclude: Set[StringTriple], limit: Int, permissions: Permissions, scopes: Set[LocalScope]): Source[DirectPath, NotUsed]

  //def graphRelatedNodes(user: User, graphResources: Set[String], otherResources: Set[String], types: Set[Tag], limit: Int, permissions: Permissions, scopes: Set[Scope], options: Options.RelatedConcepts): Future[Seq[Path.RelatedNode]]

  //def graphPathsBetween(user: User, graphResources: Set[String], exclude: Set[StringTriple], limit: Int, directOnly: Boolean, permissions: Permissions, scopes: Set[Scope]): Future[Path.SimplePaths]

  //def relatedTypes(user: User, graphResources: Set[String], permissions: Permissions, scopes: Set[Scope], options: Options.RelatedTypes): Future[Seq[Tag]]

  //def resourcesBetween(user: User, graphResources: Set[String], permissions: Permissions, scopes: Set[Scope]): Future[Seq[Path.RelatedNode]]

  def resolveSameAsResources(user: User, permissions: Permissions, scope: Scope, sources: Iterable[String], target: String, newLabel: Option[String]): Future[NoData]

}