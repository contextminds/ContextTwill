package org.rknown.backend.user.operations.transitive

import org.rknown.backend.core.models.Graph.GraphWithRole
import org.rknown.backend.core.models._
import org.rknown.backend.core.util.FutureOps.NoData
import org.rknown.backend.user.operations.UserOps

import scala.concurrent.Future

/**
  * Created by Vaclav Zeman on 17. 2. 2020.
  */
class TransitiveUserOps(userOps: UserOps) extends UserOps {
  def changePassword(newPassword: String): Future[NoData] = userOps.changePassword(newPassword)

  def deleteFirstLoginCode(): Future[NoData] = userOps.deleteFirstLoginCode()

  def update(nick: String, locale: Locale): Future[NoData] = userOps.update(nick, locale)

  def delete(): Future[NoData] = userOps.delete()

  def createWorkspace(name: String): Future[Workspace] = userOps.createWorkspace(name)

  def getWorkspaces: Future[IndexedSeq[Workspace]] = userOps.getWorkspaces

  def getWorkspace(id: Id): Future[Option[Workspace.WorkspaceWithRole]] = userOps.getWorkspace(id)

  def getWorkspacesCount: Future[Int] = userOps.getWorkspacesCount

  def getGraphs: Future[IndexedSeq[GraphWithRole]] = userOps.getGraphs

  def copyGraphsTo(ids: Set[Id], target: Option[Either[Workspace, Folder]]): Future[IndexedSeq[(Id, Graph)]] = userOps.copyGraphsTo(ids, target)

  def getPersonalGraphsCount: Future[Int] = userOps.getPersonalGraphsCount

  def getGraph(id: Id): Future[Option[GraphWithRole]] = userOps.getGraph(id)

  def getFolders: Future[IndexedSeq[Folder]] = userOps.getFolders

  def getPermissions: Future[Permissions] = userOps.getPermissions

  def createGraph(workspace: Option[Id], name: String, isPrivate: Boolean, linkSharing: Boolean, comment: String, tags: Set[String]): Future[Graph] = userOps.createGraph(workspace, name, isPrivate, linkSharing, comment, tags)

  def putSubUsers(emails: IndexedSeq[Email]): Future[NoData] = userOps.putSubUsers(emails)

  def getSubUsers: Future[IndexedSeq[Email]] = userOps.getSubUsers

  def getKnowledgeBases: Future[IndexedSeq[KnowledgeBase]] = userOps.getKnowledgeBases
}
