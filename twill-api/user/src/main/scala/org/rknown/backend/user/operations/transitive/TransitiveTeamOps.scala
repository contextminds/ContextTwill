package org.rknown.backend.user.operations.transitive

import org.rknown.backend.core.models.{Email, Team, User}
import org.rknown.backend.core.util.FutureOps
import org.rknown.backend.user.operations.TeamOps

import scala.concurrent.Future

/**
  * Created by Vaclav Zeman on 18. 2. 2020.
  */
class TransitiveTeamOps(teamOps: TeamOps) extends TeamOps {
  def changeName(name: String): Future[FutureOps.NoData] = teamOps.changeName(name)

  def delete(): Future[FutureOps.NoData] = teamOps.delete()

  def getMembers: Future[IndexedSeq[Team.Member.Detailed]] = teamOps.getMembers

  def addMembers(users: Seq[Team.Member], invitationCodes: Map[Email, String] = Map.empty): Future[Seq[Team.Member.Resolved]] = teamOps.addMembers(users, invitationCodes)

  def removeMembers(users: Seq[User]): Future[FutureOps.NoData] = teamOps.removeMembers(users)

  def getMembersCount(users: Set[Email]): Future[Int] = teamOps.getMembersCount(users)
}
