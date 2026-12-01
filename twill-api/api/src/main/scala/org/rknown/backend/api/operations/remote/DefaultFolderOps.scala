package org.rknown.backend.api.operations.remote

import org.apache.pekko.actor.typed.ActorSystem
import org.rknown.backend.api.models.Services
import org.rknown.backend.api.operations.FolderOps
import org.rknown.backend.core.http.util.GlobalTimeout.timeout
import org.rknown.backend.core.models.Graph.GraphWithRole
import org.rknown.backend.core.models._
import org.rknown.backend.core.node.msg
import org.rknown.backend.core.proto.CommonFormats._
import org.rknown.backend.core.proto.ModelFormats._
import org.rknown.backend.core.proto.ProtoConversions.PimpedModelForProto
import org.rknown.backend.core.protobuf.services.{FolderAddGraphRequest, FolderRemoveGraphRequest}
import org.rknown.backend.core.util.FutureOps._

import scala.concurrent.{ExecutionContext, Future}

/**
  * Created by Vaclav Zeman on 28. 3. 2019.
  */
class DefaultFolderOps(folder: Folder)(implicit system: ActorSystem[_], ec: ExecutionContext, services: Services) extends FolderOps {

  def update(name: Option[String], parent: Option[Option[Folder]]): Future[NoData] = {
    if (name.isEmpty && parent.isEmpty) {
      Future.successful(NoData)
    } else {
      (services.userNode ? msg.Folder.Update(folder, name, parent)).mapMsg[NoData]
    }
  }

  def addViewer(workspace: Workspace): Future[NoData] = {
    (services.userNode ? msg.Folder.AddViewer(folder, workspace)).mapMsg[NoData]
  }

  def removeViewer(workspace: Workspace): Future[NoData] = {
    (services.userNode ? msg.Folder.RemoveViewer(folder, workspace)).mapMsg[NoData]
  }

  def getViewers: Future[IndexedSeq[Workspace]] = {
    (services.userNode ? msg.Workspace.GetFolderViewers(folder)).mapMsg[IndexedSeq[Workspace]]
  }

  def addTeam(team: Team, rights: Set[PermissionLevel]): Future[NoData] = {
    (services.userNode ? msg.Folder.AddTeamToFolder(folder, team, rights)).mapMsg[NoData]
  }

  def removeTeam(team: Team): Future[NoData] = {
    (services.userNode ? msg.Folder.RemoveTeamFromFolder(folder, team)).mapMsg[NoData]
  }

  def delete(): Future[NoData] = {
    services.data.folderDelete(folder.toProto).flatMap(_ => services.userNode ? msg.Folder.Delete(folder)).map(_ => NoData)
  }

  def addGraph(graph: Graph): Future[NoData] = {
    val dataRes = services.data.folderAddGraph(FolderAddGraphRequest(Option(graph).toProto, Option(folder).toProto))
    val userRes = (services.userNode ? msg.Folder.AddGraphToFolder(graph, folder)).map(_ => NoData)
    dataRes.flatMap(_ => userRes)
  }

  def removeGraph(graph: Graph): Future[NoData] = {
    val dataRes = services.data.folderRemoveGraph(FolderRemoveGraphRequest(Option(graph).toProto, Option(folder).toProto))
    val userRes = (services.userNode ? msg.Folder.RemoveGraphFromFolder(graph, folder)).map(_ => NoData)
    dataRes.flatMap(_ => userRes)
  }

  def getGraphs(user: User): Future[IndexedSeq[GraphWithRole]] = {
    (services.userNode ? msg.Graph.GetAllInFolder(user, folder)).mapMsg[IndexedSeq[GraphWithRole]]
  }

  def getTeams(user: User): Future[IndexedSeq[(Team, Set[PermissionLevel])]] = {
    (services.userNode ? msg.Team.GetTeamsOfFolder(user, folder)).mapMsg[IndexedSeq[(Team, Set[PermissionLevel])]]
  }

}