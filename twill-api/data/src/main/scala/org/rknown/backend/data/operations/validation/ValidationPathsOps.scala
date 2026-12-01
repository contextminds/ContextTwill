package org.rknown.backend.data.operations.validation

import org.apache.pekko.NotUsed
import org.apache.pekko.stream.scaladsl.Source
import org.rknown.backend.core.Constraints
import org.rknown.backend.core.models.Path.DirectPath
import org.rknown.backend.core.pekko.SourceOps.trySourceToSource
import org.rknown.backend.core.models.Scope.LocalScope
import org.rknown.backend.core.models.data.{BoostingResource, RelatedNodesSortBy, Tag}
import org.rknown.backend.core.models.{Path, Permissions, Scope, User}
import org.rknown.backend.core.rdf.Triple.StringTriple
import org.rknown.backend.core.util.FutureOps.AutoFuture._
import org.rknown.backend.core.util.{Boosted, FutureOps}
import org.rknown.backend.core.validators.CommonValidators
import org.rknown.backend.core.validators.Validator.{PimpedAnyColl, validate}
import org.rknown.backend.data.models.Options
import org.rknown.backend.data.operations.PathsOps

import scala.concurrent.Future

/**
  * Created by Vaclav Zeman on 29. 8. 2018.
  */
class ValidationPathsOps private[operations](pathsOps: PathsOps) extends PathsOps {

  private def validateInputsForRelationSearching(resources: Seq[Boosted[String]], boostingResources: Seq[BoostingResource[String]], types: Set[Tag], notTypes: Set[Tag], limit: Int, scopes: Set[LocalScope]) = {
    for {
      resources <- validate(resources)(CommonValidators.DefaultMaxSize()).flatMap(_.validateItems(CommonValidators.NonEmpty().map(_.value)))
      boostingResources <- validate(boostingResources)(CommonValidators.DefaultMaxSize()).flatMap(_.validateItems(CommonValidators.NonEmpty().map(_.resource.value)))
      types <- validate(types)(CommonValidators.DefaultMaxSize()).flatMap(_.validateItems(CommonValidators.NonEmpty().map(_.name)))
      notTypes <- validate(notTypes)(CommonValidators.DefaultMaxSize()).flatMap(_.validateItems(CommonValidators.NonEmpty().map(_.name)))
      limit <- validate(limit)(CommonValidators.GreaterThan(0))
      scopes <- validate(scopes)(CommonValidators.NonEmptyCollection())
    } yield {
      (resources, boostingResources, types, notTypes, limit, scopes)
    }
  }

  def relatedTypes(user: User, resources: Seq[Boosted[String]], boostingResources: Seq[BoostingResource[String]], types: Set[Tag], notTypes: Set[Tag], limit: Int, permissions: Permissions, scopes: Set[LocalScope], options: Options.RelatedConcepts): Future[Seq[Path.RelatedTag]] = {
    validateInputsForRelationSearching(resources, boostingResources, types, notTypes, limit, scopes).map { case (resources, boostingResources, types, notTypes, limit, scopes) =>
      pathsOps.relatedTypes(user, resources, boostingResources, types, notTypes, limit, permissions, scopes, options)
    }
  }

  def relatedNodes(user: User, resources: Seq[Boosted[String]], boostingResources: Seq[BoostingResource[String]], types: Set[Tag], notTypes: Set[Tag], limit: Int, permissions: Permissions, scopes: Set[LocalScope], options: Options.RelatedConcepts, sort: Iterable[RelatedNodesSortBy]): Future[Seq[Path.RelatedNodeTo]] = {
    validateInputsForRelationSearching(resources, boostingResources, types, notTypes, limit, scopes).map { case (resources, boostingResources, types, notTypes, limit, scopes) =>
      pathsOps.relatedNodes(user, resources, boostingResources, types, notTypes, limit, permissions, scopes, options, sort.iterator.distinctBy(_.`type`).toSeq)
    }
  }

  def resolveSameAsResources(user: User, permissions: Permissions, scope: Scope, sources: Iterable[String], target: String, newLabel: Option[String]): Future[FutureOps.NoData] = {
    for {
      sources <- validate(sources)(CommonValidators.DefaultMaxSize()).flatMap(_.validateItems(CommonValidators.NonEmpty()))
      target <- validate(target)(CommonValidators.NonEmpty())
      scope <- validate(scope)(CommonValidators.MustBeTrue().map(scope => scope.isInstanceOf[LocalScope] && scope != Scope.Public))
      newLabel <- validate(newLabel.toList)(CommonValidators.ForAll()(CommonValidators.MaxLength(Constraints.maxConceptLabelLength)))
    } yield {
      pathsOps.resolveSameAsResources(user, permissions, scope, sources, target, newLabel.headOption)
    }
  }

  def graphPathsBetween(user: User, graphResources: Set[String], exclude: Set[StringTriple], limit: Int, permissions: Permissions, scopes: Set[LocalScope]): Source[DirectPath, NotUsed] = {
    for {
      graphResources <- validate(graphResources)(CommonValidators.DefaultMaxSize()).flatMap(_.validateItems(CommonValidators.NonEmpty()))
      scopes <- validate(scopes)(CommonValidators.NonEmptyCollection())
      limit <- validate(limit)(CommonValidators.GreaterThan(0))
      exclude <- validate(exclude)(CommonValidators.DefaultMaxSize())
    } yield {
      pathsOps.graphPathsBetween(user, graphResources, exclude, limit, permissions, scopes)
    }
  }
  //  def graphRelatedNodes(user: User, graphResources: Set[String], otherResources: Set[String], types: Set[Tag], limit: Int, permissions: Permissions, scopes: Set[Scope], options: Options.RelatedConcepts): Future[Seq[Path.RelatedNode]] = {
//    for {
//      graphResources <- validate(graphResources)(CommonValidators.NonEmptyCollection() & CommonValidators.DefaultMaxSize()).flatMap(_.validateItems(CommonValidators.NonEmpty()))
//      otherResources <- validate(otherResources)(CommonValidators.DefaultMaxSize()).flatMap(_.validateItems(CommonValidators.NonEmpty()))
//      types <- validate(types)(CommonValidators.DefaultMaxSize()).flatMap(_.validateItems(CommonValidators.NonEmpty().map(_.name)))
//      limit <- validate(limit)(CommonValidators.GreaterThan(0))
//      scopes <- validate(scopes)(CommonValidators.NonEmptyCollection())
//    } yield {
//      pathsOps.graphRelatedNodes(user, graphResources, otherResources, types, limit, permissions, scopes, options)
//    }
//  }
//
//  def pathsBetween(user: User, resource: String, graphResources: Set[String], exclude: Set[StringTriple], limit: Int, directOnly: Boolean, permissions: Permissions, scopes: Set[Scope]): Future[Path.SimplePaths] = {
//    for {
//      resource <- validate(resource)(CommonValidators.NonEmpty())
//      graphResources <- validate(graphResources)(CommonValidators.NonEmptyCollection() & CommonValidators.DefaultMaxSize()).flatMap(_.validateItems(CommonValidators.NonEmpty()))
//      limit <- validate(limit)(CommonValidators.GreaterThan(0))
//      scopes <- validate(scopes)(CommonValidators.NonEmptyCollection())
//    } yield {
//      pathsOps.pathsBetween(user, resource, graphResources, exclude, limit, directOnly, permissions, scopes)
//    }
//  }
//
//  def graphPathsBetween(user: User, graphResources: Set[String], exclude: Set[StringTriple], limit: Int, directOnly: Boolean, permissions: Permissions, scopes: Set[Scope]): Future[Path.SimplePaths] = {
//    for {
//      graphResources <- validate(graphResources)(CommonValidators.NonEmptyCollection() & CommonValidators.DefaultMaxSize()).flatMap(_.validateItems(CommonValidators.NonEmpty()))
//      limit <- validate(limit)(CommonValidators.GreaterThan(0))
//      scopes <- validate(scopes)(CommonValidators.NonEmptyCollection())
//    } yield {
//      pathsOps.graphPathsBetween(user, graphResources, exclude, limit, directOnly, permissions, scopes)
//    }
//  }
//
//  def relatedTypes(user: User, graphResources: Set[String], permissions: Permissions, scopes: Set[Scope], options: Options.RelatedTypes): Future[Seq[Tag]] = {
//    for {
//      graphResources <- validate(graphResources)(CommonValidators.DefaultMaxSize()).flatMap(_.validateItems(CommonValidators.NonEmpty()))
//      scopes <- validate(scopes)(CommonValidators.NonEmptyCollection())
//    } yield {
//      pathsOps.relatedTypes(user, graphResources, permissions, scopes, options)
//    }
//  }

}