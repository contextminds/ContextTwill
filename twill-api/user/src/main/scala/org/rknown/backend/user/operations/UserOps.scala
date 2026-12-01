package org.rknown.backend.user.operations

import org.rknown.backend.core.models.Graph.GraphWithRole
import org.rknown.backend.core.util.FutureOps.NoData
import org.rknown.backend.core.models._

import scala.concurrent.Future

/**
  * Created by Vaclav Zeman on 13. 2. 2020.
  */
trait UserOps {
  def changePassword(newPassword: String): Future[NoData]

  def deleteFirstLoginCode(): Future[NoData]

  def update(nick: String, locale: Locale): Future[NoData]

  def delete(): Future[NoData]

  def createWorkspace(name: String): Future[Workspace]

  def getWorkspaces: Future[IndexedSeq[Workspace]]

  def getWorkspace(id: Id): Future[Option[Workspace.WorkspaceWithRole]]

  def getWorkspacesCount: Future[Int]

  /**
    * Copy graphs to user workspace or a folder of a workspace.
    * Only graphs, which the user has access to, are copied.
    *
    * @param ids    source graphs, this operation checks whether the user has read access to graphs
    * @param target None = user workspace, Some(Folder) = a folder of a workspace.
    *               It does not check whether the user has access to the folder and workspace. It must be checked before (in http service)
    * @return IndexedSeq(SourceGraphId -> TargetGraph)
    */
  def copyGraphsTo(ids: Set[Id], target: Option[Either[Workspace, Folder]]): Future[IndexedSeq[(Id, Graph)]]

  def getGraphs: Future[IndexedSeq[GraphWithRole]]

  def getPersonalGraphsCount: Future[Int]

  def getGraph(id: Id): Future[Option[GraphWithRole]]

  def getPermissions: Future[Permissions]

  def getFolders: Future[IndexedSeq[Folder]]

  def createGraph(workspace: Option[Id], name: String, isPrivate: Boolean, linkSharing: Boolean, comment: String, tags: Set[String]): Future[Graph]

  def putSubUsers(emails: IndexedSeq[Email]): Future[NoData]

  def getSubUsers: Future[IndexedSeq[Email]]

  def getKnowledgeBases: Future[IndexedSeq[KnowledgeBase]]
}

object UserOps {

  trait Factory {
    def getUser(id: Id, password: Option[String]): Future[Option[User]]

    def getUserByFirstLoginCode(email: Email, code: String): Future[Option[User]]

    def register(email: Email, nick: String, password: Option[String], locale: Locale, firstLoginCode: Option[String]): Future[User]
  }

  trait IdFactory {
    def getMaxId: Future[Long]
  }

}
