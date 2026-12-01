package org.rknown.backend.user.operations

import org.rknown.backend.core.util.FutureOps.NoData
import org.rknown.backend.core.models.{Email, Folder, GraphViewer, User}

import scala.concurrent.Future

/**
  * Created by Vaclav Zeman on 13. 2. 2020.
  */
trait GraphOps {
  def getViewers: Future[IndexedSeq[GraphViewer]]

  def update(name: Option[String], isPrivate: Option[Boolean], linkSharing: Option[Boolean], newLinkSharingId: Boolean, viewers: Option[IndexedSeq[GraphViewer]], comment: Option[String], tags: Option[Set[String]], invitationCodes: Map[Email, String] = Map.empty): Future[IndexedSeq[GraphViewer.Resolved]]

  def delete(): Future[NoData]

  def transferOwnership(user: User): Future[NoData]

  def getFolders(user: Option[User]): Future[IndexedSeq[Folder]]

  def getFoldersCount: Future[Int]
}

object GraphOps {

  trait Factory {
    def getMaxId: Future[Long]
  }

}
