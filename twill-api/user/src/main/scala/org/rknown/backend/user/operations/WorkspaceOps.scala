package org.rknown.backend.user.operations

import org.rknown.backend.core.models.{Email, Folder, Graph, Id, KnowledgeBase, PermissionLevel, Team, User, Workspace}
import org.rknown.backend.core.util.FutureOps.NoData

import scala.concurrent.Future

/**
  * Created by Vaclav Zeman on 13. 2. 2020.
  */
trait WorkspaceOps {
  def changeName(name: String): Future[NoData]

  def transferOwnership(owner: User): Future[NoData]

  def delete(): Future[NoData]

  def addSecondaryOwner(email: Email, firstLoginCode: Option[String]): Future[Workspace.SecondaryOwner.Resolved]

  def removeSecondaryOwner(user: User): Future[NoData]

  def getSecondaryOwners: Future[IndexedSeq[User]]

  def getSecondaryOwnersCount: Future[Int]

  def getGraphs(user: Option[User]): Future[IndexedSeq[Graph.GraphWithFolders]]

  def createTeam(name: String, isPrimary: Boolean): Future[Team]

  def getTeams(user: Option[User]): Future[IndexedSeq[Team.TeamWithFolders]]

  def getTeamsFolders: Future[IndexedSeq[(Team, IndexedSeq[(Folder, Set[PermissionLevel])])]]

  def getTeam(id: Id, user: Option[User]): Future[Option[Team]]

  def getTeamsCount: Future[Int]

  def createFolder(name: String, parent: Option[Folder]): Future[Folder]

  def getSharedFolders: Future[IndexedSeq[Folder]]

  def getFolders(user: Option[User]): Future[IndexedSeq[(Folder, Set[PermissionLevel])]]

  def getFolder(id: Id, user: User): Future[Option[(Folder, Set[PermissionLevel])]]

  def getFoldersCount: Future[Int]

  def getKnowledgeBases: Future[IndexedSeq[KnowledgeBase]]
}

object WorkspaceOps {

  trait Factory {
    def getWorkspace(id: Id): Future[Option[Workspace]]

    def getMaxId: Future[Long]
  }

}
