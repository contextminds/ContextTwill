package org.rknown.backend.api.operations.sla

import org.apache.pekko.stream.scaladsl.Source
import org.apache.pekko.util.ByteString
import org.rknown.backend.api.models.Services
import org.rknown.backend.api.operations.WorkspaceOps
import org.rknown.backend.core.models._
import org.rknown.backend.core.models.sla.{Entity, Event}
import org.rknown.backend.core.util.{BasicExceptions, FutureOps}
import org.rknown.backend.files.models.FileInfo
import spray.json.JsValue

import scala.concurrent.{ExecutionContext, Future}

class SlaWorkspaceOps(workspace: Workspace, workspaceOps: WorkspaceOps)(implicit services: Services, ec: ExecutionContext) extends WorkspaceOps {
  def changeName(name: String): Future[FutureOps.NoData] = workspaceOps.changeName(name)

  def transferOwnership(owner: User): Future[FutureOps.NoData] = {
    val ownerEntity = Entity.User(workspace.owner.forcedExtract[Id.Name])
    val newOwnerEntity = Entity.User(owner.id.forcedExtract[Id.Name])
    services.sla.subscription(newOwnerEntity).flatMap { subscription =>
      if (subscription.superEntity.isEmpty) {
        services.sla(Event("workspaceChange", newOwnerEntity)) { _ =>
          services.sla(Event("workspaceChange", ownerEntity, -1), forced = true)(_ => workspaceOps.transferOwnership(owner))
        }
      } else {
        Future.failed(new BasicExceptions.QuotaExceeded(s"Quota exceeded."))
      }
    }
  }

  def delete(): Future[_] = {
    services.sla(Event("workspaceChange", Entity.User(workspace.owner.forcedExtract[Id.Name]), -1), forced = true)(_ => Future.successful(FutureOps.NoData))
      .flatMap(_ => workspaceOps.delete())
  }

  def addSecondaryOwner(user: User, email: Email): Future[FutureOps.NoData] = {
    services.sla(Event("addWorkspaceMember", Entity.Workspace(workspace.id.forcedExtract[Id.Name])))(_ => workspaceOps.addSecondaryOwner(user, email))
  }

  def removeSecondaryOwner(email: Email): Future[FutureOps.NoData] =  workspaceOps.removeSecondaryOwner(email)

  def getSecondaryOwners: Future[IndexedSeq[User]] = workspaceOps.getSecondaryOwners

  def getGraphs(user: Option[User]): Future[IndexedSeq[Graph.GraphWithFolders]] = workspaceOps.getGraphs(user)

  def createTeam(name: String): Future[Team] = workspaceOps.createTeam(name)

  def getTeams(user: User): Future[IndexedSeq[Team.TeamWithFolders]] = workspaceOps.getTeams(user)

  def createFolder(name: String, parent: Option[Folder]): Future[Folder] = workspaceOps.createFolder(name, parent)

  def getSharedFolders: Future[IndexedSeq[Folder]] = workspaceOps.getSharedFolders

  def getFolders(user: User): Future[IndexedSeq[(Folder, Set[PermissionLevel])]] = workspaceOps.getFolders(user)

  def getTeam(id: Id, user: User): Future[Option[Team]] = workspaceOps.getTeam(id, user)

  def getFolder(id: Id, user: User): Future[Option[(Folder, Set[PermissionLevel])]] = workspaceOps.getFolder(id, user)

  def getTeamsFolders: Future[IndexedSeq[(Team, IndexedSeq[(Folder, Set[PermissionLevel])])]] = workspaceOps.getTeamsFolders

  def getSettings: Future[(FileInfo, Source[ByteString, _])] = workspaceOps.getSettings

  def putSettings(data: JsValue, etag: Option[String]): Future[FileInfo] = workspaceOps.putSettings(data, etag)
}
