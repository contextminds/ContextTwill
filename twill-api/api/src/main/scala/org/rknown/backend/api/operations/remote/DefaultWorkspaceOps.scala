package org.rknown.backend.api.operations.remote

import org.apache.pekko.actor.typed.ActorSystem
import org.apache.pekko.stream.scaladsl.Source
import org.apache.pekko.util.ByteString
import org.rknown.backend.api.models.Services
import org.rknown.backend.api.operations.remote.DefaultUserOps.testInvitationCode
import org.rknown.backend.api.operations.{GraphOps, WorkspaceOps}
import org.rknown.backend.api.utils.EmailTemplates.{NewWorkspaceAdmin, NewWorkspaceNoExistingAdmin}
import org.rknown.backend.api.utils.Files
import org.rknown.backend.core.email.Email._
import org.rknown.backend.core.http.util.GlobalTimeout.timeout
import org.rknown.backend.core.models._
import org.rknown.backend.core.node.msg
import org.rknown.backend.core.pekko.isTest
import org.rknown.backend.core.proto.ModelFormats._
import org.rknown.backend.core.proto.ProtoConversions.PimpedModelForProto
import org.rknown.backend.core.util.BasicFunctions
import org.rknown.backend.core.util.FutureOps._
import org.rknown.backend.files.models.FileInfo
import spray.json.{JsObject, JsValue}

import scala.concurrent.{ExecutionContext, Future}

/**
 * Created by Vaclav Zeman on 28. 3. 2019.
 */
class DefaultWorkspaceOps(workspace: Workspace)(implicit system: ActorSystem[_],
                                                ec: ExecutionContext,
                                                graphToGraphOps: Graph => GraphOps,
                                                services: Services) extends WorkspaceOps {

  def changeName(name: String): Future[NoData] = {
    (services.userNode ? msg.Workspace.ChangeName(workspace, name)).mapMsg[NoData]
  }

  def transferOwnership(owner: User): Future[NoData] =
    (services.userNode ? msg.Workspace.TransferOwnership(workspace, owner)).mapMsg[NoData]

  def delete(): Future[_] = {
    Source.futureSource(getGraphs(None).map(Source(_)))
      .map(_.graph.graph)
      .mapAsync(1)(_.delete())
      .run().flatMap { _ =>
        getGraphs(None).flatMap { graphs =>
          if (graphs.isEmpty) {
            services.data.workspaceDelete(workspace.toProto)
              .flatMap(_ => Files.Paths.folderPath(workspace).flatMap(services.files.deleteFolder))
              .flatMap(_ => services.sla.deleteEntity(workspace))
              .flatMap(_ => services.userNode ? msg.Workspace.Delete(workspace))
          } else {
            delete()
          }
        }
      }
  }

  def addSecondaryOwner(user: User, email: Email): Future[NoData] = {
    val code = if (isTest) testInvitationCode(email) else BasicFunctions.randomString(32)
    (services.userNode ? msg.Workspace.AddSecondaryOwner(workspace, email, Some(code))).mapMsg[Workspace.SecondaryOwner.Resolved].map { secondaryOwner =>
      if (secondaryOwner.exists) {
        NewWorkspaceAdmin(
          workspace,
          user.email.email,
          secondaryOwner.user.email.email
        ).sendEmail(Address.default, secondaryOwner.user.email.email)
      } else {
        NewWorkspaceNoExistingAdmin(
          workspace,
          user.email.email,
          code,
          secondaryOwner.user.email.email
        ).sendEmail(Address.default, secondaryOwner.user.email.email)
      }
      NoData
    }
  }

  def removeSecondaryOwner(email: Email): Future[NoData] = {
    (services.userNode ? msg.Workspace.RemoveSecondaryOwner(workspace, email)).mapMsg[NoData]
  }

  def getSecondaryOwners: Future[IndexedSeq[User]] = {
    (services.userNode ? msg.User.GetWorkspaceSecondaryOwners(workspace)).mapMsg[IndexedSeq[User]]
  }

  def getGraphs(user: Option[User]): Future[IndexedSeq[Graph.GraphWithFolders]] = {
    (services.userNode ? msg.Graph.GetAllForWorkspace(user, workspace)).mapMsg[IndexedSeq[Graph.GraphWithFolders]]
  }

  def createTeam(name: String): Future[Team] = {
    (services.userNode ? msg.Team.Create(workspace, name)).mapMsg[Team]
  }

  def getTeams(user: User): Future[IndexedSeq[Team.TeamWithFolders]] = {
    (services.userNode ? msg.Team.GetWorkspaceTeams(user, workspace)).mapMsg[IndexedSeq[Team.TeamWithFolders]]
  }

  def createFolder(name: String, parent: Option[Folder]): Future[Folder] = {
    (services.userNode ? msg.Folder.Create(workspace, name, parent)).mapMsg[Folder]
  }

  def getSharedFolders: Future[IndexedSeq[Folder]] = {
    (services.userNode ? msg.Folder.GetWorkspaceSharedFolders(workspace)).mapMsg[IndexedSeq[Folder]]
  }

  def getFolders(user: User): Future[IndexedSeq[(Folder, Set[PermissionLevel])]] = {
    (services.userNode ? msg.Folder.GetWorkspaceFolders(user, workspace)).mapMsg[IndexedSeq[(Folder, Set[PermissionLevel])]]
  }

  def getTeam(id: Id, user: User): Future[Option[Team]] = {
    (services.userNode ? msg.Team.GetOne(user, workspace, id)).mapMsg[Option[Team]]
  }

  def getFolder(id: Id, user: User): Future[Option[(Folder, Set[PermissionLevel])]] = {
    (services.userNode ? msg.Folder.GetOne(user, workspace, id)).mapMsg[Option[(Folder, Set[PermissionLevel])]]
  }

  def getTeamsFolders: Future[IndexedSeq[(Team, IndexedSeq[(Folder, Set[PermissionLevel])])]] = {
    (services.userNode ? msg.Workspace.GetTeamsFolders(workspace)).mapMsg[IndexedSeq[(Team, IndexedSeq[(Folder, Set[PermissionLevel])])]]
  }

  def getSettings: Future[(FileInfo, Source[ByteString, _])] = {
    Files.Paths.folderPath(workspace).flatMap { x =>
      val filePath = s"$x/settings.json"
      services.files.downloadOpt(filePath, None).flatMap {
        case Some(value) => Future.successful(value)
        case None =>
          val emptyData = ByteString.fromString("{}", "UTF-8")
          putSettings(JsObject.empty, None).map(fileInfo => fileInfo.copy(size = emptyData.length) -> Source.single(emptyData))
      }
    }
  }

  def putSettings(data: JsValue, etag: Option[String]): Future[FileInfo] = Files.Paths.folderPath(workspace).flatMap(x => services.files.putJson(s"$x/settings.json", data, etag))
}

object DefaultWorkspaceOps {

  class Factory(implicit system: ActorSystem[_], ec: ExecutionContext, services: Services) extends WorkspaceOps.Factory {

    def getWorkspace(id: Id): Future[Option[Workspace]] = {
      (services.userNode ? msg.Workspace.GetOne(None, id)).mapMsg[Option[Workspace]]
    }

  }

}
