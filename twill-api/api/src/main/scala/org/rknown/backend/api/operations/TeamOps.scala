package org.rknown.backend.api.operations

import org.rknown.backend.core.models._
import org.rknown.backend.core.util.FutureOps.NoData

import scala.concurrent.Future

/**
  * Created by Vaclav Zeman on 26. 2. 2019.
  */
trait TeamOps {
  def changeName(name: String): Future[NoData]

  def delete(): Future[NoData]

  def getMembers: Future[IndexedSeq[Team.Member.Detailed]]

  def addMembers(user: User, workspace: Workspace, users: Seq[Team.Member]): Future[NoData]

  def removeMembers(users: Seq[User]): Future[NoData]
}
