package org.rknown.backend.user.operations

import org.rknown.backend.core.models.{Graph, Permissions, Scope, User}

import scala.concurrent.Future

/**
  * Created by Vaclav Zeman on 18. 2. 2020.
  */
trait FulltextOps {
  def searchPublic(text: String, limit: Int): Future[Seq[Graph.Fulltext]]

  def searchAll(text: String, limit: Int, user: User, permissions: Permissions, scopes: Set[Scope]): Future[Seq[Graph.Fulltext]]
}
