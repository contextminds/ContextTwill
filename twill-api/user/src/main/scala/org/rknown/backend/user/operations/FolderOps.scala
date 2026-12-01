package org.rknown.backend.user.operations

import org.rknown.backend.core.models.Graph.GraphWithRole
import org.rknown.backend.core.util.FutureOps.NoData
import org.rknown.backend.core.models.{Folder, Graph, PermissionLevel, Team, User, Workspace}

import scala.concurrent.Future

/**
  * Created by Vaclav Zeman on 13. 2. 2020.
  */
trait FolderOps {
  def changeName(name: String): Future[NoData]

  def changeParent(parent: Option[Folder]): Future[NoData]

  def addViewer(workspace: Workspace): Future[NoData]

  def removeViewer(workspace: Workspace): Future[NoData]

  def getViewers: Future[IndexedSeq[Workspace]]

  def addTeam(team: Team, rights: Set[PermissionLevel]): Future[NoData]

  def removeTeam(team: Team): Future[NoData]

  def delete(): Future[NoData]

  def addGraph(graph: Graph): Future[NoData]

  def removeGraph(graph: Graph): Future[NoData]

  def getGraphs(user: Option[User]): Future[IndexedSeq[GraphWithRole]]

  def getTeams(user: Option[User]): Future[IndexedSeq[(Team, Set[PermissionLevel])]]
}

object FolderOps {

  trait Factory {
    def getMaxId: Future[Long]
  }

}