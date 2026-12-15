package org.rknown.backend.api.operations.sla

import org.rknown.backend.api.models.Services
import org.rknown.backend.api.operations.TeamOps
import org.rknown.backend.core.models.sla.{Entity, Event}
import org.rknown.backend.core.models.{Id, Team, User, Workspace}
import org.rknown.backend.core.util.FutureOps

import scala.concurrent.Future

class SlaTeamOps(teamOps: TeamOps)(implicit services: Services) extends TeamOps {

  def changeName(name: String): Future[FutureOps.NoData] = teamOps.changeName(name)

  def delete(): Future[FutureOps.NoData] = teamOps.delete()

  def getMembers: Future[IndexedSeq[Team.Member.Detailed]] = teamOps.getMembers

  def addMembers(user: User, workspace: Workspace, users: Seq[Team.Member]): Future[FutureOps.NoData] = {
    services.sla(Event("addWorkspaceMember", Entity.Workspace(workspace.id.forcedExtract[Id.Name]), users.length))(_ => teamOps.addMembers(user, workspace, users))
  }

  def removeMembers(users: Seq[User]): Future[FutureOps.NoData] = teamOps.removeMembers(users)
}
