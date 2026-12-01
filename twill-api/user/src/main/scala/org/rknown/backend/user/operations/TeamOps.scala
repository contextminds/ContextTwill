package org.rknown.backend.user.operations

import org.rknown.backend.core.util.FutureOps.NoData
import org.rknown.backend.core.models.{Email, Team, User}

import scala.concurrent.Future

/**
  * Created by Vaclav Zeman on 13. 2. 2020.
  */
trait TeamOps {
  def changeName(name: String): Future[NoData]

  def delete(): Future[NoData]

  def getMembers: Future[IndexedSeq[Team.Member]]

  /**
    *
    * @param users team members
    * @return resolved members before adding to the team
    */
  def addMembers(users: Seq[Team.Member], invitationCodes: Map[Email, String] = Map.empty): Future[Seq[Team.Member.Resolved]]

  def removeMembers(users: Seq[User]): Future[NoData]

  def getMembersCount(users: Set[Email]): Future[Int]
}

object TeamOps {

  trait Factory {
    def getMaxId: Future[Long]
  }

}
