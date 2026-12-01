package org.rknown.backend.user.operations.validation

import org.rknown.backend.core.Constraints
import org.rknown.backend.core.util.FutureOps.AutoFuture._
import org.rknown.backend.core.validators.CommonValidators
import org.rknown.backend.core.models.{Graph, Permissions, Scope, User}
import org.rknown.backend.core.validators.Validator.validate
import org.rknown.backend.user.operations.FulltextOps

import scala.concurrent.Future

/**
  * Created by Vaclav Zeman on 18. 2. 2020.
  */
class ValidationFulltextOps(fulltextOps: FulltextOps) extends FulltextOps {

  def searchPublic(text: String, limit: Int): Future[Seq[Graph.Fulltext]] = {
    for {
      text <- validate(text)(CommonValidators.DefaultMaxLength() & CommonValidators.NonEmpty())
      limit <- validate(limit)(CommonValidators.GreaterThan(0) & CommonValidators.LowerThanOrEqualsTo(Constraints.maxGraphsFromFulltext))
    } yield {
      fulltextOps.searchPublic(text, limit)
    }
  }

  def searchAll(text: String, limit: Int, user: User, permissions: Permissions, scopes: Set[Scope]): Future[Seq[Graph.Fulltext]] = {
    for {
      text <- validate(text)(CommonValidators.DefaultMaxLength() & CommonValidators.NonEmpty())
      limit <- validate(limit)(CommonValidators.GreaterThan(0) & CommonValidators.LowerThanOrEqualsTo(Constraints.maxGraphsFromFulltext))
    } yield {
      fulltextOps.searchAll(text, limit, user, permissions, scopes)
    }
  }

}