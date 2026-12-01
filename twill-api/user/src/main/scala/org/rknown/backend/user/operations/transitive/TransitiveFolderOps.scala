package org.rknown.backend.user.operations.transitive

import org.rknown.backend.core.models.Graph.GraphWithRole
import org.rknown.backend.core.models.{Folder, Graph, PermissionLevel, Team, User, Workspace}
import org.rknown.backend.core.util.FutureOps
import org.rknown.backend.user.operations.FolderOps

import scala.concurrent.Future

/**
  * Created by Vaclav Zeman on 18. 2. 2020.
  */
class TransitiveFolderOps(folderOps: FolderOps) extends FolderOps {
  def changeName(name: String): Future[FutureOps.NoData] = folderOps.changeName(name)

  def changeParent(parent: Option[Folder]): Future[FutureOps.NoData] = folderOps.changeParent(parent)

  def addViewer(workspace: Workspace): Future[FutureOps.NoData] = folderOps.addViewer(workspace)

  def removeViewer(workspace: Workspace): Future[FutureOps.NoData] = folderOps.removeViewer(workspace)

  def getViewers: Future[IndexedSeq[Workspace]] = folderOps.getViewers

  def addTeam(team: Team, rights: Set[PermissionLevel]): Future[FutureOps.NoData] = folderOps.addTeam(team, rights)

  def removeTeam(team: Team): Future[FutureOps.NoData] = folderOps.removeTeam(team)

  def delete(): Future[FutureOps.NoData] = folderOps.delete()

  def addGraph(graph: Graph): Future[FutureOps.NoData] = folderOps.addGraph(graph)

  def removeGraph(graph: Graph): Future[FutureOps.NoData] = folderOps.removeGraph(graph)

  def getGraphs(user: Option[User]): Future[IndexedSeq[GraphWithRole]] = folderOps.getGraphs(user)

  def getTeams(user: Option[User]): Future[IndexedSeq[(Team, Set[PermissionLevel])]] = folderOps.getTeams(user)
}
