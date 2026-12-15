package org.rknown.backend.api.operations.sla

import org.apache.pekko.stream.scaladsl.Source
import org.apache.pekko.util.ByteString
import org.rknown.backend.api.models.{Services, SubscriptionDetail}
import org.rknown.backend.api.operations.UserOps
import org.rknown.backend.core.models.Graph.GraphWithRole
import org.rknown.backend.core.models._
import org.rknown.backend.core.models.sla.{Entity, Event}
import org.rknown.backend.core.util.FutureOps.{FutureOption, PimpedFuture}
import org.rknown.backend.core.util.{BasicExceptions, FutureOps}
import org.rknown.backend.files.models.FileInfo
import spray.json.JsValue

import scala.concurrent.duration.FiniteDuration
import scala.concurrent.{ExecutionContext, Future}

class SlaUserOps(user: User, userOps: UserOps)(implicit services: Services, ec: ExecutionContext) extends UserOps {
  def update(nick: Option[String], password: Option[String], locale: Option[Locale]): Future[FutureOps.NoData] = userOps.update(nick, password, locale)

  def createWorkspace(name: String): Future[Workspace] = {
    val ownerEntity = Entity.User(user.id.forcedExtract[Id.Name])
    services.sla.subscription(ownerEntity).flatMap { subscription =>
      if (subscription.superEntity.isEmpty && subscription.sale.forall(_.trialEnd.isEmpty)) {
        services.sla(Event("workspaceChange", ownerEntity))(_ => userOps.createWorkspace(name))
      } else {
        Future.failed(new BasicExceptions.QuotaExceeded(s"Quota exceeded."))
      }
    }
  }

  def getWorkspaces: Future[IndexedSeq[Workspace]] = userOps.getWorkspaces

  def getWorkspace(id: Id): Future[Option[Workspace.WorkspaceWithRole]] = userOps.getWorkspace(id)

  def getGraphs: Future[IndexedSeq[GraphWithRole]] = userOps.getGraphs

  def getGraph(id: Id): Future[Option[GraphWithRole]] = userOps.getGraph(id)

  def getPermissions: Future[Permissions] = userOps.getPermissions

  def issueAccessToken(lifetime: Option[FiniteDuration], exclusive: Boolean): Future[AccessToken] =
    userOps.issueAccessToken(lifetime, exclusive)

  def logout(token: AccessToken): Future[FutureOps.NoData] = userOps.logout(token)

  def createGraph(workspace: Option[Id], name: String, isPrivate: Boolean, linkSharing: Boolean, comment: String, tags: Set[String]): Future[Graph] = {
    if (isPrivate) {
      val entity = workspace.map(x => Entity.Workspace(x.forcedExtract[Id.Name])).getOrElse(Entity.User(user.id.forcedExtract[Id.Name]))
      services.sla(Event("privateGraphChange", entity))(_ => userOps.createGraph(workspace, name, isPrivate, linkSharing, comment, tags))
    } else {
      userOps.createGraph(workspace, name, isPrivate, linkSharing, comment, tags)
    }
  }

  def copyGraphs(graphs: Set[Id], target: Option[Either[Workspace, Folder]]): Future[IndexedSeq[(Id, Graph)]] = {
    val entity = target.map(x => Entity.Workspace(x.fold(_.id, _.workspace).forcedExtract[Id.Name])).getOrElse(Entity.User(user.id.forcedExtract[Id.Name]))
    val eventPrivate = Event("privateGraphChange", entity, graphs.size)
//    val totalSize = Source(graphs)
//      .mapAsync(5)(graph => services.files.graphFolder(graph).flatMap(services.files.getFiles).map(_.iterator.map(_.size).sum))
//      .runFold(0L)(_ + _)
//    totalSize.flatMap(totalSize => services.sla(Event("fileSystemChange", Entity.User(user.id.forcedExtract[Id.Name]), totalSize / 1000000.0))(_ =>
//      services.sla(eventPrivate, false)(et => userOps.copyGraphs(graphs, target).tap(graphs => et.commit(graphs.size)))
//    ))
    services.sla(eventPrivate, commit = false)(et => userOps.copyGraphs(graphs, target).tap(graphs => et.commit(graphs.size)))
  }

  def getSubscription: Future[SubscriptionDetail] = services.sla.subscription(Entity.User(user.id.forcedExtract[Id.Name]))

  def getSubUsers: Future[IndexedSeq[Email]] = userOps.getSubUsers

  def putSubUsers(emails: IndexedSeq[Email]): Future[FutureOps.NoData] = userOps.putSubUsers(emails).tap(_ => services.sla.revalidate(emails :+ user.email))

  def getSettings: Future[(FileInfo, Source[ByteString, _])] = userOps.getSettings

  def putSettings(data: JsValue): Future[FileInfo] = userOps.putSettings(data)
}

object SlaUserOps {

  class Factory(factory: UserOps.Factory)(implicit services: Services, ec: ExecutionContext) extends UserOps.Factory {
    def loginByAccessToken(accessToken: AccessToken, locale: Locale, lifetime: Option[FiniteDuration]): Future[Option[User]] = factory.loginByAccessToken(accessToken, locale, lifetime)

    def login(email: Email, password: String, lifetime: Option[FiniteDuration]): Future[Option[AccessToken]] = factory.login(email, password, lifetime)

    def login(token: AccessToken, locale: Locale, lifetime: Option[FiniteDuration], masterKey: Option[String]): Future[Option[AccessToken]] =
      factory.login(token, locale, lifetime, masterKey)

    def login(googleId: String, locale: Locale, lifetime: Option[FiniteDuration], masterKey: Option[String]): Future[Option[AccessToken]] =
      factory.login(googleId, locale, lifetime, masterKey)

    def create(email: Email, nick: String, password: String, locale: Locale, noTrial: Boolean): Future[Option[AccessToken]] = factory.create(email, nick, password, locale, noTrial)

    def deleteUser(email: Email): Future[Option[User]] = {
      for {
        user <- FutureOption(factory.deleteUser(email))
        _ <- FutureOption.some(services.sla.deleteEntity(user))
      } yield {
        user
      }
    }

    def getUserById(user: Id): Future[Option[User]] = factory.getUserById(user)

    def register(email: Email, nick: String, password: String, locale: Locale, token: String, noTrial: Boolean): Future[FutureOps.NoData] = factory.register(email, nick, password, locale, token, noTrial)

    def activateAccount(code: String): Future[Option[AccessToken]] = factory.activateAccount(code)

    def resetPassword(email: Email, token: String): Future[FutureOps.NoData] = factory.resetPassword(email, token)

    def changePassword(password: String, code: String): Future[Option[AccessToken]] = factory.changePassword(password, code)

    def validateInvitationCode(email: Email, code: String): Future[Option[FutureOps.NoData]] = factory.validateInvitationCode(email, code)

    def loginWithInvitationCode(email: Email, code: String, newPassword: String, lifetime: Option[FiniteDuration]): Future[Option[AccessToken]] = factory.loginWithInvitationCode(email, code, newPassword, lifetime)

    def purchase(email: Email, subscription: String, ended: Boolean): Future[FutureOps.NoData] = services.sla.purchase(email, subscription, ended)
  }

}
