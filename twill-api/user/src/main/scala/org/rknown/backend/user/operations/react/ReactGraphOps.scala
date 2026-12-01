package org.rknown.backend.user.operations.react

import org.apache.pekko.actor.typed.ActorSystem
import org.rknown.backend.core.http.client.ExclusiveConnectionPool.ExclusiveRequestor
import org.rknown.backend.core.models.{Email, Graph, GraphViewer, User}
import org.rknown.backend.core.util.FutureOps
import org.rknown.backend.user.ElasticSearchWriter
import org.rknown.backend.user.fulltext.Fulltext
import org.rknown.backend.user.operations.GraphOps
import org.rknown.backend.user.operations.transitive.TransitiveGraphOps

import scala.concurrent.{ExecutionContext, Future}

/**
  * Created by Vaclav Zeman on 17. 2. 2020.
  */
class ReactGraphOps(graph: Graph, graphOps: GraphOps)
                   (implicit ec: ExecutionContext,
                    system: ActorSystem[_],
                    requestor: ExclusiveRequestor[ElasticSearchWriter]) extends TransitiveGraphOps(graphOps) {

  override def update(name: Option[String], isPrivate: Option[Boolean], linkSharing: Option[Boolean], newLinkSharingId: Boolean, viewers: Option[IndexedSeq[GraphViewer]], comment: Option[String], tags: Option[Set[String]], invitationCodes: Map[Email, String] = Map.empty): Future[IndexedSeq[GraphViewer.Resolved]] = {
    val r = graphOps.update(name, isPrivate, linkSharing, newLinkSharingId, viewers, comment, tags, invitationCodes)
    for {
      _ <- r
      idName <- graph.optId1
    } {
      Fulltext.updateGraph(idName, name, comment, isPrivate, viewers.map(_.iterator.map(_.email).toSet), tags).logFailed()
    }
    r
  }

  override def delete(): Future[FutureOps.NoData] = {
    graph.optId1 match {
      case Some(idName) => Fulltext.delete(idName).flatMap(_ => graphOps.delete())
      case None => graphOps.delete()
    }
  }

  override def transferOwnership(user: User): Future[FutureOps.NoData] = {
    val r = graphOps.transferOwnership(user)
    for {
      _ <- r
      idName <- graph.optId1
    } {
      Fulltext.transferOwnership(idName, user).logFailed()
    }
    r
  }

}
