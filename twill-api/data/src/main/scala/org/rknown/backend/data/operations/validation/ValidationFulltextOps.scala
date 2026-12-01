package org.rknown.backend.data.operations.validation

import org.rknown.backend.core.models.Scope.LocalScope
import org.rknown.backend.core.models.data.{FulltextSortBy, StatusFilter, Tag, TimestampFilter}
import org.rknown.backend.core.models.{FulltextResultItem, Path, Permissions, User}
import org.rknown.backend.core.util.FutureOps.AutoFuture._
import org.rknown.backend.core.validators.CommonValidators
import org.rknown.backend.core.validators.Validator.{PimpedAnyColl, validate}
import org.rknown.backend.data.operations.FulltextOps

import scala.concurrent.Future

/**
  * Created by Vaclav Zeman on 29. 8. 2018.
  */
class ValidationFulltextOps private[operations](fulltextOps: FulltextOps) extends FulltextOps {

  private def validCommonInputData(text: String, limit: Int, scopes: Set[LocalScope], tags: Set[Tag], notTags: Set[Tag]) = {
    for {
      text <- validate(text)(CommonValidators.DefaultMaxLength())
      limit <- validate(limit)(CommonValidators.GreaterThan(0) & CommonValidators.LowerThanOrEqualsTo(10000))
      scopes <- validate(scopes)(CommonValidators.NonEmptyCollection[Set[LocalScope]]())
      tags <- validate(tags)(CommonValidators.DefaultMaxSize()).flatMap(_.validateItems(CommonValidators.NonEmpty().map(_.name)))
      notTags <- validate(notTags)(CommonValidators.DefaultMaxSize()).flatMap(_.validateItems(CommonValidators.NonEmpty().map(_.name)))
    } yield {
      (text, limit, scopes, tags, notTags)
    }
  }

  def localFulltext(user: User, text: String, limit: Int, scopes: Set[LocalScope], tags: Set[Tag], notTags: Set[Tag], timestampFilter: Set[TimestampFilter], statusFilter: StatusFilter, permissions: Permissions, sort: Iterable[FulltextSortBy]): Future[Seq[FulltextResultItem]] = {
    validCommonInputData(text, limit, scopes, tags, notTags).map { case (text, limit, scopes, tags, notTags) =>
      fulltextOps.localFulltext(user, text, limit, scopes, tags, notTags, timestampFilter, statusFilter, permissions, sort.iterator.distinctBy(_.`type`).toSeq)
    }
  }

  def relatedTypes(user: User, text: String, limit: Int, scopes: Set[LocalScope], tags: Set[Tag], permissions: Permissions): Future[Seq[Path.RelatedTag]] = {
    validCommonInputData(text, limit, scopes, tags, Set.empty).map { case (text, limit, scopes, tags, _) =>
      fulltextOps.relatedTypes(user, text, limit, scopes, tags, permissions)
    }
  }

}