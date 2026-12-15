package org.rknown.backend.api.operations

import org.apache.pekko.stream.scaladsl.Source
import org.apache.pekko.util.ByteString
import org.rknown.backend.api.models.SubscriptionDetail
import org.rknown.backend.core.models.Graph.GraphWithRole
import org.rknown.backend.core.models._
import org.rknown.backend.core.util.FutureOps.NoData
import org.rknown.backend.files.models.FileInfo
import spray.json.JsValue

import scala.concurrent.Future
import scala.concurrent.duration.FiniteDuration

/**
  * Created by Vaclav Zeman on 1. 9. 2017.
  */
trait UserOps {
  def update(nick: Option[String], password: Option[String], locale: Option[Locale]): Future[NoData]

  def createWorkspace(name: String): Future[Workspace]

  def getWorkspaces: Future[IndexedSeq[Workspace]]

  def getWorkspace(id: Id): Future[Option[Workspace.WorkspaceWithRole]]

  def getGraphs: Future[IndexedSeq[GraphWithRole]]

  def getGraph(id: Id): Future[Option[GraphWithRole]]

  def getPermissions: Future[Permissions]

  def getSubscription: Future[SubscriptionDetail]

  def getSubUsers: Future[IndexedSeq[Email]]

  def putSubUsers(emails: IndexedSeq[Email]): Future[NoData]

  def getSettings: Future[(FileInfo, Source[ByteString, _])]

  def putSettings(data: JsValue): Future[FileInfo]

  def issueAccessToken(lifetime: Option[FiniteDuration], exclusive: Boolean = false): Future[AccessToken]

  def logout(token: AccessToken): Future[NoData]

  def createGraph(workspace: Option[Id], name: String, isPrivate: Boolean, linkSharing: Boolean, comment: String, tags: Set[String]): Future[Graph]

  def copyGraphs(graphs: Set[Id], target: Option[Either[Workspace, Folder]]): Future[IndexedSeq[(Id, Graph)]]
}

object UserOps {

  trait Factory {
    def loginByAccessToken(accessToken: AccessToken, locale: Locale, lifetime: Option[FiniteDuration]): Future[Option[User]]

    def login(email: Email, password: String, lifetime: Option[FiniteDuration]): Future[Option[AccessToken]]

    def login(googleId: String, locale: Locale, lifetime: Option[FiniteDuration]): Future[Option[AccessToken]] =
      login(googleId, locale, lifetime, None)

    def login(googleId: String, locale: Locale, lifetime: Option[FiniteDuration], masterKey: Option[String]): Future[Option[AccessToken]]

    def login(token: AccessToken, locale: Locale, lifetime: Option[FiniteDuration]): Future[Option[AccessToken]] =
      login(token, locale, lifetime, None)

    def login(token: AccessToken, locale: Locale, lifetime: Option[FiniteDuration], masterKey: Option[String]): Future[Option[AccessToken]]

    def create(email: Email, nick: String, password: String, locale: Locale, noTrial: Boolean): Future[Option[AccessToken]]

    def deleteUser(email: Email): Future[Option[User]]

    def getUserById(user: Id): Future[Option[User]]

    def register(email: Email, nick: String, password: String, locale: Locale, token: String, noTrial: Boolean): Future[NoData]

    def activateAccount(code: String): Future[Option[AccessToken]]

    def resetPassword(email: Email, token: String): Future[NoData]

    def changePassword(password: String, code: String): Future[Option[AccessToken]]

    def validateInvitationCode(email: Email, code: String): Future[Option[NoData]]

    def loginWithInvitationCode(email: Email, code: String, newPassword: String, lifetime: Option[FiniteDuration]): Future[Option[AccessToken]]

    def purchase(email: Email, subscription: String, ended: Boolean): Future[NoData]
  }

}
