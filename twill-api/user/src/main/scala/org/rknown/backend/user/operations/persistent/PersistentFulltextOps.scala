package org.rknown.backend.user.operations.persistent

import org.apache.pekko.actor.typed.ActorSystem
import org.rknown.backend.core.http.client.ExclusiveConnectionPool.ExclusiveRequestor
import org.rknown.backend.core.models.{Graph, Permissions, Role, Scope, User}
import org.rknown.backend.user.ElasticSearchReader
import org.rknown.backend.user.fulltext.Fulltext
import org.rknown.backend.user.operations.FulltextOps

import scala.concurrent.{ExecutionContext, Future}

/**
  * Created by Vaclav Zeman on 18. 2. 2020.
  */
class PersistentFulltextOps(implicit ec: ExecutionContext, system: ActorSystem[_], requestor: ExclusiveRequestor[ElasticSearchReader]) extends FulltextOps {

  def searchPublic(text: String, limit: Int): Future[Seq[Graph.Fulltext]] = {
    Fulltext.query(text, limit)
  }

  def searchAll(text: String, limit: Int, user: User, permissions: Permissions, scopes: Set[Scope]): Future[Seq[Graph.Fulltext]] = {
    val (workspaces, folders) = scopes.collectFirst {
      case Scope.Workspace(id) => permissions.workspaces.get(id).map { permission =>
        val workspace = if (permission.role >= Role.Admin) List(id) else Nil
        val folders = permission.folders.keysIterator.toList
        workspace -> folders
      }
    }.flatten.getOrElse(Nil -> Nil)
    Fulltext.query(
      text,
      limit,
      scopes(Scope.Public),
      if (scopes(Scope.User)) Some(user.email.email) else None,
      workspaces,
      folders
    )
  }

}