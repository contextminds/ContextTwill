package org.rknown.backend.user.operations.transitive

import org.rknown.backend.core.models.{Email, Folder, GraphViewer, User}
import org.rknown.backend.core.util.FutureOps
import org.rknown.backend.user.operations.GraphOps

import scala.concurrent.Future

/**
  * Created by Vaclav Zeman on 17. 2. 2020.
  */
class TransitiveGraphOps(graphOps: GraphOps) extends GraphOps {
  def getViewers: Future[IndexedSeq[GraphViewer]] = graphOps.getViewers

  def update(name: Option[String], isPrivate: Option[Boolean], linkSharing: Option[Boolean], newLinkSharingId: Boolean, viewers: Option[IndexedSeq[GraphViewer]], comment: Option[String], tags: Option[Set[String]], invitationCodes: Map[Email, String] = Map.empty): Future[IndexedSeq[GraphViewer.Resolved]] = graphOps.update(name, isPrivate, linkSharing, newLinkSharingId, viewers, comment, tags, invitationCodes)

  def delete(): Future[FutureOps.NoData] = graphOps.delete()

  def transferOwnership(user: User): Future[FutureOps.NoData] = graphOps.transferOwnership(user)

  def getFolders(user: Option[User]): Future[IndexedSeq[Folder]] = graphOps.getFolders(user)

  def getFoldersCount: Future[Int] = graphOps.getFoldersCount
}
