package org.rknown.backend.data.operations

import org.rknown.backend.core.models.Scope.LocalScope
import org.rknown.backend.core.models.data.{FulltextSortBy, StatusFilter, Tag, TimestampFilter}
import org.rknown.backend.core.models._

import scala.concurrent.Future

/**
  * Created by Vaclav Zeman on 27. 11. 2017.
  */
trait FulltextOps {

  def localFulltext(user: User, text: String, limit: Int, scopes: Set[LocalScope], tags: Set[Tag], notTags: Set[Tag], timestampFilter: Set[TimestampFilter], statusFilter: StatusFilter, permissions: Permissions, sort: Iterable[FulltextSortBy]): Future[Seq[FulltextResultItem]]

  def relatedTypes(user: User, text: String, limit: Int, scopes: Set[LocalScope], tags: Set[Tag], permissions: Permissions): Future[Seq[Path.RelatedTag]]

}
