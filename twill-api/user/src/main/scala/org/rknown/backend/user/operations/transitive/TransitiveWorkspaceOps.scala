package org.rknown.backend.user.operations.transitive

import org.rknown.backend.core.models.{Email, Folder, Graph, Id, KnowledgeBase, PermissionLevel, Team, User, Workspace}
import org.rknown.backend.core.util.FutureOps
import org.rknown.backend.user.operations.WorkspaceOps

import scala.concurrent.Future

/**
  * Created by Vaclav Zeman on 17. 2. 2020.
  */
class TransitiveWorkspaceOps(workspaceOps: WorkspaceOps) extends WorkspaceOps {

  def changeName(name: String): Future[FutureOps.NoData] = workspaceOps.changeName(name)

  def transferOwnership(owner: User): Future[FutureOps.NoData] = workspaceOps.transferOwnership(owner)

  def delete(): Future[FutureOps.NoData] = workspaceOps.delete()

  def addSecondaryOwner(email: Email, firstLoginCode: Option[String]): Future[Workspace.SecondaryOwner.Resolved] = workspaceOps.addSecondaryOwner(email, firstLoginCode)

  def removeSecondaryOwner(user: User): Future[FutureOps.NoData] = workspaceOps.removeSecondaryOwner(user)

  def getSecondaryOwners: Future[IndexedSeq[User]] = workspaceOps.getSecondaryOwners

  def getSecondaryOwnersCount: Future[Int] = workspaceOps.getSecondaryOwnersCount

  def getGraphs(user: Option[User]): Future[IndexedSeq[Graph.GraphWithFolders]] = workspaceOps.getGraphs(user)

  def createTeam(name: String, isPrimary: Boolean): Future[Team] = workspaceOps.createTeam(name, isPrimary)

  def getTeams(user: Option[User]): Future[IndexedSeq[Team.TeamWithFolders]] = workspaceOps.getTeams(user)

  def getTeamsCount: Future[Int] = workspaceOps.getTeamsCount

  def createFolder(name: String, parent: Option[Folder]): Future[Folder] = workspaceOps.createFolder(name, parent)

  def getSharedFolders: Future[IndexedSeq[Folder]] = workspaceOps.getSharedFolders

  def getFolders(user: Option[User]): Future[IndexedSeq[(Folder, Set[PermissionLevel])]] = workspaceOps.getFolders(user)

  def getFoldersCount: Future[Int] = workspaceOps.getFoldersCount

  def getTeam(id: Id, user: Option[User]): Future[Option[Team]] = workspaceOps.getTeam(id, user)

  def getFolder(id: Id, user: User): Future[Option[(Folder, Set[PermissionLevel])]] = workspaceOps.getFolder(id, user)

  def getTeamsFolders: Future[IndexedSeq[(Team, IndexedSeq[(Folder, Set[PermissionLevel])])]] = workspaceOps.getTeamsFolders

  def getKnowledgeBases: Future[IndexedSeq[KnowledgeBase]] = workspaceOps.getKnowledgeBases
}
