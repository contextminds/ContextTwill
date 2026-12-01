package org.rknown.backend.api.operations

import org.apache.pekko.stream.scaladsl.Source
import org.apache.pekko.util.ByteString
import org.rknown.backend.core.models._
import org.rknown.backend.core.util.FutureOps.NoData
import org.rknown.backend.files.models.FileInfo
import spray.json.JsValue

import scala.concurrent.Future

/**
  * Created by Vaclav Zeman on 25. 2. 2019.
  */
trait WorkspaceOps {

  def changeName(name: String): Future[NoData]

  def transferOwnership(owner: User): Future[NoData]

  def delete(): Future[_]

  def addSecondaryOwner(user: User, email: Email): Future[NoData]

  def removeSecondaryOwner(email: Email): Future[NoData]

  def getSecondaryOwners: Future[IndexedSeq[User]]

  def getGraphs(user: Option[User]): Future[IndexedSeq[Graph.GraphWithFolders]]

  def createTeam(name: String): Future[Team]

  def getTeams(user: User): Future[IndexedSeq[Team.TeamWithFolders]]

  def createFolder(name: String, parent: Option[Folder]): Future[Folder]

  def getSharedFolders: Future[IndexedSeq[Folder]]

  def getFolders(user: User): Future[IndexedSeq[(Folder, Set[PermissionLevel])]]

  def getTeam(id: Id, user: User): Future[Option[Team]]

  def getFolder(id: Id, user: User): Future[Option[(Folder, Set[PermissionLevel])]]

  def getTeamsFolders: Future[IndexedSeq[(Team, IndexedSeq[(Folder, Set[PermissionLevel])])]]

  def getSettings: Future[(FileInfo, Source[ByteString, _])]

  def putSettings(data: JsValue, etag: Option[String]): Future[FileInfo]
}

object WorkspaceOps {

  trait Factory {
    def getWorkspace(id: Id): Future[Option[Workspace]]
  }

}
