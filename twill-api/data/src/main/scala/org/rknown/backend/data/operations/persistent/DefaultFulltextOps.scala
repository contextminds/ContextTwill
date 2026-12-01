package org.rknown.backend.data.operations.persistent

import org.rknown.backend.core.http.client.ExclusiveConnectionPool.ExclusiveRequestor
import org.rknown.backend.core.models.Scope.LocalScope
import org.rknown.backend.core.models._
import org.rknown.backend.core.models.data.{FulltextSortBy, StatusFilter, Tag, TimestampFilter}
import org.rknown.backend.data.ElasticSearchReader
import org.rknown.backend.data.fulltext.Fulltext
import org.rknown.backend.data.operations.FulltextOps

import scala.concurrent.{ExecutionContext, Future}

/**
  * Created by Vaclav Zeman on 27. 11. 2017.
  */
class DefaultFulltextOps private[operations](implicit ec: ExecutionContext, fulltext: Fulltext, er: ExclusiveRequestor[ElasticSearchReader]) extends FulltextOps {

  /*private implicit val fulltextScoreOrdering: Ordering[Score.FulltextItemScore] = (x: Score.FulltextItemScore, y: Score.FulltextItemScore) => {
    val r = implicitly[Ordering[(Double, Boolean)]].reverse.compare(x.score -> x.isDbpedia, y.score -> y.isDbpedia)
    if (r == 0) {
      implicitly[Ordering[Int]].reverse.compare(x.frequency, y.frequency)
    } else {
      r
    }
  }*/

  def localFulltext(user: User, text: String, limit: Int, scopes: Set[LocalScope], tags: Set[Tag], notTags: Set[Tag], timestampFilter: Set[TimestampFilter], statusFilter: StatusFilter, permissions: Permissions, sort: Iterable[FulltextSortBy]): Future[Seq[FulltextResultItem]] = {
    def fulfillResult(result: Vector[FulltextResultItem], isAnd: Boolean): Future[IndexedSeq[FulltextResultItem]] = {
      fulltext.query(text, user, isAnd, 0, limit, scopes, tags, notTags, timestampFilter, statusFilter, permissions, sort).flatMap { case (_, localResult) =>
        if (isAnd && localResult.isEmpty) {
          fulfillResult(result, isAnd = false)
        } else {
          Future.successful(localResult)
        }
      }
    }

    fulfillResult(Vector.empty, isAnd = true)
  }

  def relatedTypes(user: User, text: String, limit: Int, scopes: Set[LocalScope], tags: Set[Tag], permissions: Permissions): Future[Seq[Path.RelatedTag]] = {
    val stags = tags.toSemanticTags
    def fulfillResult(result: Vector[Path.RelatedTag], isAnd: Boolean): Future[IndexedSeq[Path.RelatedTag]] = {
      fulltext.relatedTagsQuery(text, user, isAnd, limit, scopes, stags, Set.empty, StatusFilter(), permissions).flatMap { localResult =>
        if (isAnd && localResult.isEmpty) {
          fulfillResult(result, isAnd = false)
        } else {
          Future.successful(localResult)
        }
      }
    }

    fulfillResult(Vector.empty, isAnd = true)
  }
}