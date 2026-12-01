package org.rknown.backend.user.operations.react

import org.apache.pekko.actor.typed.ActorSystem
import org.rknown.backend.core.http.client.ExclusiveConnectionPool.ExclusiveRequestor
import org.rknown.backend.core.models._
import org.rknown.backend.core.util.FutureOps
import org.rknown.backend.user.ElasticSearchWriter
import org.rknown.backend.user.fulltext.Fulltext
import org.rknown.backend.user.operations.UserOps
import org.rknown.backend.user.operations.transitive.TransitiveUserOps

import scala.concurrent.{ExecutionContext, Future}

/**
  * Created by Vaclav Zeman on 17. 2. 2020.
  */
class ReactUserOps(user: User, protected val userOps: UserOps)(implicit ec: ExecutionContext, system: ActorSystem[_], requestor: ExclusiveRequestor[ElasticSearchWriter]) extends TransitiveUserOps(userOps) {

  override def createGraph(workspace: Option[Id], name: String, isPrivate: Boolean, linkSharing: Boolean, comment: String, tags: Set[String]): Future[Graph] = {
    val r = userOps.createGraph(workspace, name, isPrivate, linkSharing, comment, tags)
    for (graph <- r) {
      Fulltext.insert(user, graph, Nil).logFailed()
    }
    r
  }

  override def copyGraphsTo(ids: Set[Id], target: Option[Either[Workspace, Folder]]): Future[IndexedSeq[(Id, Graph)]] = {
    val r = userOps.copyGraphsTo(ids, target)
    val targetFolders = target.collect {
      case Right(folder) => folder.optId1
    }.flatten.toList
    for {
      graphs <- r
    } {
      FutureOps.foreachSequentially(graphs)(graph => Fulltext.insert(user, graph._2, targetFolders).logFailed())
    }
    r
  }

}