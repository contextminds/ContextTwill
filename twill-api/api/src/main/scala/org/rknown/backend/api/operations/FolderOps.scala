package org.rknown.backend.api.operations

import org.rknown.backend.core.models.Graph.GraphWithRole
import org.rknown.backend.core.models._
import org.rknown.backend.core.util.FutureOps.NoData

import scala.concurrent.Future

/**
  * Created by Vaclav Zeman on 14. 8. 2017.
  */
trait FolderOps {
  def update(name: Option[String], parent: Option[Option[Folder]]): Future[NoData]

  def addViewer(workspace: Workspace): Future[NoData]

  def removeViewer(workspace: Workspace): Future[NoData]

  def getViewers: Future[IndexedSeq[Workspace]]

  def addTeam(team: Team, rights: Set[PermissionLevel]): Future[NoData]

  def removeTeam(team: Team): Future[NoData]

  def delete(): Future[NoData]

  def addGraph(graph: Graph): Future[NoData]

  def removeGraph(graph: Graph): Future[NoData]

  def getGraphs(user: User): Future[IndexedSeq[GraphWithRole]]

  def getTeams(user: User): Future[IndexedSeq[(Team, Set[PermissionLevel])]]
}