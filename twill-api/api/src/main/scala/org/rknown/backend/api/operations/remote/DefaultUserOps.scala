package org.rknown.backend.api.operations.remote

import org.apache.pekko.Done
import org.apache.pekko.actor.typed.ActorSystem
import org.apache.pekko.http.scaladsl.model.StatusCodes
import org.apache.pekko.stream.scaladsl.Source
import org.apache.pekko.util.{ByteString, Timeout}
import org.rknown.backend.api.actor.{Confirm, TestCache, UserSessions}
import org.rknown.backend.api.models.{Actors, Services, SubscriptionDetail}
import org.rknown.backend.api.oauth.{Google, GoogleCaptcha}
import org.rknown.backend.api.operations.{GraphOps, UserOps, WorkspaceOps}
import org.rknown.backend.api.uniPassword
import org.rknown.backend.api.utils.EmailTemplates.{ActivationCode, NewSubuser, ResetPassword}
import org.rknown.backend.api.utils.{Files, ProtectedOperations}
import org.rknown.backend.core.Conf
import org.rknown.backend.core.email.{Email => EmailSender}
import org.rknown.backend.core.email.Email._
import org.rknown.backend.core.http.util.BasicExceptions.StatusCodeException
import org.rknown.backend.core.http.util.GlobalTimeout.timeout
import org.rknown.backend.core.models.Graph.GraphWithRole
import org.rknown.backend.core.models._
import org.rknown.backend.core.node.msg
import org.rknown.backend.core.pekko.ToUntyped
import org.rknown.backend.core.proto.CommonFormats._
import org.rknown.backend.core.proto.DataFormats.workspaceOrFolderFormat
import org.rknown.backend.core.proto.ModelFormats._
import org.rknown.backend.core.proto.ProtoConversions.PimpedModelForProto
import org.rknown.backend.core.protobuf.services.{DataCopyToRequest, GraphUpdateRequest}
import org.rknown.backend.core.util.BasicExceptions.{NotImplementedException, ValidationException}
import org.rknown.backend.core.util.BasicFunctions.md5
import org.rknown.backend.core.util.FutureOps.AutoFuture._
import org.rknown.backend.core.util.FutureOps._
import org.rknown.backend.files.models.FileInfo
import spray.json.{JsObject, JsValue}

import scala.concurrent.duration._
import scala.concurrent.{ExecutionContext, Future}
import scala.language.postfixOps

/**
 * Created by Vaclav Zeman on 21. 11. 2017.
 */
class DefaultUserOps(user: User)(implicit system: ActorSystem[_],
                                 ec: ExecutionContext,
                                 services: Services,
                                 actors: Actors,
                                 graphToGraphOps: Graph => GraphOps) extends UserOps {

  import actors.userSessions

  private def getUser(email: Email, password: Option[String] = None): Future[Option[User]] = (services.userNode ? msg.User.GetOne(Id.Email(email), password)).mapMsg[Option[User]]

  def update(nick: Option[String], password: Option[String], locale: Option[Locale]): Future[NoData] =
    (services.userNode ? msg.User.Update(user, nick, password, locale)).mapMsg[NoData].flatMap { result =>
      // GET /user is served from the session's copy of the user, so refresh it before replying.
      // The update is already committed: a failed refresh is logged and does not fail the request.
      getUser(user.email)
        .flatMap {
          case Some(refreshed) => UserSessions.updateUser(refreshed)
          case None => Future.successful(Done)
        }
        .logFailedAndRecover()(_ => Done)
        .map(_ => result)
    }

  def issueAccessToken(lifetime: Option[FiniteDuration], exclusive: Boolean): Future[AccessToken] =
    UserSessions.newSessionWithFreshToken(user, lifetime, exclusive)

  def logout(token: AccessToken): Future[NoData] =
    UserSessions.closeSession(user, token).map(_ => NoData)

  def createWorkspace(name: String): Future[Workspace] = {
    (services.userNode ? msg.Workspace.Create(user, name)).mapMsg[Workspace]
  }

  def getWorkspaces: Future[IndexedSeq[Workspace]] = {
    (services.userNode ? msg.Workspace.GetAllByUser(user)).mapMsg[IndexedSeq[Workspace]]
  }

  def getWorkspace(id: Id): Future[Option[Workspace.WorkspaceWithRole]] = {
    (services.userNode ? msg.Workspace.GetOne(Some(user), id)).mapMsg[Option[Workspace.WorkspaceWithRole]]
  }

  def getGraphs: Future[IndexedSeq[GraphWithRole]] = {
    (services.userNode ? msg.Graph.GetAll(user)).mapMsg[IndexedSeq[GraphWithRole]]
  }

  def getGraph(id: Id): Future[Option[GraphWithRole]] = {
    (services.userNode ? msg.Graph.GetOne(user, id)).mapMsg[Option[GraphWithRole]]
  }

  def getPermissions: Future[Permissions] = {
    (services.userNode ? msg.User.GetPermissions(user)).mapMsg[Permissions]
  }

  def createGraph(workspace: Option[Id], name: String, isPrivate: Boolean, linkSharing: Boolean, comment: String, tags: Set[String]): Future[Graph] = {
    (services.userNode ? msg.Graph.Create(user, workspace, name, isPrivate, linkSharing, comment, tags)).toMsg.collect {
      case x: Graph =>
        val graph = services.data.graphUpdate(GraphUpdateRequest(Option(x).toProto, hasIsPrivate = true, isPrivate = isPrivate, hasName = true, name = x.name)).map(_ => x)
        graph.failed.foreach(_ => x.delete())
        graph
    }.flatten
  }

  def copyGraphs(graphs: Set[Id], target: Option[Either[Workspace, Folder]]): Future[IndexedSeq[(Id, Graph)]] = {
    implicit val timeout: Timeout = 5 minutes

    for {
      copiedGraphs <- (services.userNode ? msg.Graph.CopyTo(user, graphs, target)).mapMsg[IndexedSeq[(Id, Graph)]]
      _ <- services.data.dataCopyTo(DataCopyToRequest(Option(user).toProto, copiedGraphs.flatMap(x => x._1.extract[Id.Name].zip(x._2.id.extract[Id.Name]).map(x => DataCopyToRequest.IdsCouple(x._1.name, x._2.name))), target.toProto))
      //      _ <- Future.traverse(copiedGraphs) { case (oldGraph, newGraph) =>
      //        for {
      //          sourceFolder <- services.files.graphFolder(oldGraph)
      //          targetFolder <- services.files.graphFolder(newGraph)
      //          files <- services.files.getFiles(sourceFolder).map(_.map(_.path.replaceFirst(".*/", "")))
      //                    _ <- Future.traverse(files)(file => services.files.copy(s"$sourceFolder/$file", s"$targetFolder/$file").recover {
      //                      case x: StatusRuntimeException if x.getStatus.getCode == Status.NOT_FOUND.getCode => NoData
      //                    })
      //        } yield {
      //          NoData
      //        }
      //      }
    } yield {
      copiedGraphs
    }
  }

  def getSubscription: Future[SubscriptionDetail] = Future.failed(new UnsupportedOperationException)

  def getSubUsers: Future[IndexedSeq[Email]] = (services.userNode ? msg.User.GetSubUsers(user)).mapMsg[IndexedSeq[Email]]

  def putSubUsers(emails: IndexedSeq[Email]): Future[NoData] = {
    getSubUsers.flatMap { oldEmails =>
      val res = (services.userNode ? msg.User.PutSubUsers(user, emails)).mapMsg[NoData]
      res.flatMap(_ => getSubUsers).map { newEmails =>
        newEmails.diff(oldEmails).view.filter(!_.isWildcard).foreach { email =>
          NewSubuser(user.email.email)
            .sendEmail(Address.default, email.email)
        }
      }.logFailed()
      res
    }
  }

  def getSettings: Future[(FileInfo, Source[ByteString, _])] = Files.Paths.folderPath(user).flatMap { x =>
    val filePath = s"$x/settings.json"
    services.files.downloadOpt(filePath, None).flatMap {
      case Some(value) => Future.successful(value)
      case None =>
        val emptyData = ByteString.fromString("{}", "UTF-8")
        putSettings(JsObject.empty).map(fileInfo => fileInfo.copy(size = emptyData.length) -> Source.single(emptyData))
    }
  }

  def putSettings(data: JsValue): Future[FileInfo] = Files.Paths.folderPath(user).flatMap(x => services.files.putJson(s"$x/settings.json", data, None))
}

object DefaultUserOps {

  val uniToken: String = Conf[String]("CM_TEST_TOKEN").toOption.getOrElse("")

  def testInvitationCode(email: Email): String = {
    val hash = md5(s"test-invitation:${email.email}")
    "0" * (32 - hash.length) + hash
  }

  class Factory(implicit system: ActorSystem[_],
                ec: ExecutionContext,
                services: Services,
                actors: Actors,
                userToUserOps: User => UserOps,
                workspaceToWorkspaceOps: Workspace => WorkspaceOps,
                graphToGraphOps: Graph => GraphOps) extends UserOps.Factory with ToUntyped {

    import actors._

    private def getUser(email: Email, password: Option[String] = None): Future[Option[User]] = (services.userNode ? msg.User.GetOne(Id.Email(email), password)).mapMsg[Option[User]]

    private def getUserByFirstLoginCode(email: Email, code: String): Future[Option[User]] = {
      (services.userNode ? msg.User.GetByFirstLoginCode(email, code)).mapMsg[Option[User]]
    }

    private def deleteFirstLoginCode(user: User): Future[NoData] = {
      (services.userNode ? msg.User.DeleteFirstLoginCode(user)).mapMsg[NoData]
    }

    private def createUser(email: Email, locale: Locale, nick: String = "", password: Option[String] = None, noTrial: Boolean = false, firstLoginCode: Option[String] = None): Future[User] = {
      for {
        user <- (services.userNode ? msg.User.Create(email, nick, password, locale, firstLoginCode)).mapMsg[User]
        _ <- if (noTrial) Future.successful(true) else services.sla.registerUserAndStartTrial(user.email.email)
      } yield {
        user
      }
    }

    private def userWithLocale(user: User, locale: Locale): User = {
      user.locale match {
        case Some(_) => user
        case None => user.copy(locale = Some(locale))
      }
    }

    protected def verifyGoogleId(googleId: String): Future[Option[Email]] = Google.loginWithGoogleId(googleId)

    protected def verifyGoogleToken(token: AccessToken.Google): Future[Option[Email]] =
      Google.loginWithAccessToken(token).map(_.map(Email(_)))

    private def resolveGoogleUser(email: Email)(create: => Future[Option[User]]): Future[Option[User]] =
      getUser(email).flatMap {
        case Some(user) => deleteFirstLoginCode(user).map(_ => Some(user))
        case None => create
      }

    def loginByAccessToken(accessToken: AccessToken, locale: Locale, lifetime: Option[FiniteDuration]): Future[Option[User]] = {
      UserSessions.getUser(accessToken)(id => getUserById(id)).flatMap {
        case Some(x) => Future.successful(Some(userWithLocale(x, locale)))
        case None =>
          val loggedUser = accessToken match {
            case token: AccessToken.Google =>
              verifyGoogleToken(token).flatMap {
                case Some(email) =>
                  resolveGoogleUser(email) {
                    if (ProtectedOperations.configured.signUp) Future.successful(None)
                    else createUser(email, locale).map(Some(_))
                  }
                case None => Future.successful(None)
              }
            case _ => Future.successful(None)
          }
          for {
            loggedUser <- FutureOption(loggedUser)
            res <- FutureOption(UserSessions.newSessionByAccessToken(loggedUser, lifetime, accessToken).map(x => if (x) Some(loggedUser) else None))
          } yield {
            userWithLocale(res, locale)
          }
      }
    }

    def login(email: Email, password: String, lifetime: Option[FiniteDuration]): Future[Option[AccessToken]] = {
      for {
        user <- FutureOption(getUser(email, if (uniPassword.contains(password)) None else Some(password)))
        accessToken <- FutureOption.some(UserSessions.newSession(user, lifetime))
      } yield {
        accessToken
      }
    }

    def login(googleId: String, locale: Locale, lifetime: Option[FiniteDuration], masterKey: Option[String]): Future[Option[AccessToken]] =
      loginWithGoogle(verifyGoogleId(googleId), locale, lifetime, masterKey)

    def login(token: AccessToken, locale: Locale, lifetime: Option[FiniteDuration], masterKey: Option[String]): Future[Option[AccessToken]] =
      token match {
        case token: AccessToken.Google => loginWithGoogle(verifyGoogleToken(token), locale, lifetime, masterKey)
        case _ => Future.successful(None)
      }

    private def loginWithGoogle(verifiedEmail: Future[Option[Email]], locale: Locale, lifetime: Option[FiniteDuration],
                                masterKey: Option[String]): Future[Option[AccessToken]] = {
      for {
        email <- FutureOption(verifiedEmail)
        user <- FutureOption(resolveGoogleUser(email) {
          if (ProtectedOperations.configured.allowsSignUp(masterKey)) createUser(email, locale).map(Some(_))
          else Future.failed(StatusCodeException(StatusCodes.Forbidden))
        })
        accessToken <- FutureOption.some(UserSessions.newSession(user, lifetime))
      } yield {
        accessToken
      }
    }

    def create(email: Email, nick: String, password: String, locale: Locale, noTrial: Boolean): Future[Option[AccessToken]] = {
      getUser(email).flatCollect {
        case None => createUser(email, locale, nick, Some(password), noTrial).flatMap(_ => login(email, password, None))
      }.recoverWith {
        case _: NoSuchElementException => Future.failed(ValidationException("ActivationFailed", "The user has been already registered."))
      }
    }

    def deleteUser(email: Email): Future[Option[User]] = {
      for {
        user <- FutureOption(getUser(email))
        _ <- FutureOption.some(user.getWorkspaces.map(_.filter(_.owner.hasSameIdAs(user.id)).map(_.delete())).flatMap(Future.sequence(_)).map(_ => NoData))
        _ <- FutureOption.some(user.getGraphs.map(_.filter(_.graph.user.hasSameIdAs(user.id)).map(_.graph.delete())).flatMap(Future.sequence(_)).map(_ => NoData))
        _ <- FutureOption.some((services.userNode ? msg.User.Delete(user)).mapMsg[NoData])
        _ <- FutureOption.some(Files.Paths.folderPath(user).flatMap(services.files.deleteFolderDirectly))
      } yield {
        user
      }
    }

    def getUserById(user: Id): Future[Option[User]] = (services.userNode ? msg.User.GetOne(user, None)).mapMsg[Option[User]]

    def register(email: Email, nick: String, password: String, locale: Locale, token: String, noTrial: Boolean): Future[NoData] = {
      val captcha = if (uniToken.nonEmpty && token == uniToken) {
        Future.successful(NoData)
      } else {
        GoogleCaptcha(token).flatMap {
          case true => Future.successful(NoData)
          case false => Future.failed(ValidationException("InvalidToken", "Invalid captcha token."))
        }
      }
      captcha.flatMap { _ =>
        if (!EmailSender.enabled) {
          create(email, nick, password, locale, noTrial).map(_ => NoData)
        } else {
          Confirm.register(lifetime = 1 day) { () =>
            create(email, nick, password, locale, noTrial)
          }.map { code =>
            if (uniToken.nonEmpty && token == uniToken) {
              TestCache.cache += ("code" -> code)
            } else {
              ActivationCode(code, locale).sendEmail(Address.default, email.email)
            }
            NoData
          }
        }
      }
    }

    def activateAccount(code: String): Future[Option[AccessToken]] = {
      Confirm.confirm[Option[AccessToken]](code).map(_.flatten)
    }

    def resetPassword(email: Email, token: String): Future[NoData] = {
      if (!EmailSender.enabled) {
        return Future.failed(NotImplementedException("Password reset is unavailable because email is disabled."))
      }
      val captcha = if (uniToken.nonEmpty && token == uniToken) {
        Future.successful(NoData)
      } else {
        GoogleCaptcha(token).flatMap {
          case true => Future.successful(NoData)
          case false => Future.failed(ValidationException("InvalidToken", "Invalid captcha token."))
        }
      }
      for {
        user <- FutureOption(captcha.flatMap(_ => getUser(email)))
        code <- FutureOption.some(Confirm.register()(() => user))
      } yield {
        if (uniToken.nonEmpty && token == uniToken) {
          TestCache.cache += ("reset-code" -> code)
        } else {
          ResetPassword(code, user.locale.getOrElse(Locale.default[Locale.Localization]))
            .sendEmail(Address.default, user.email.email)
        }
        NoData
      }
    }

    def changePassword(password: String, code: String): Future[Option[AccessToken]] = {
      for {
        user <- FutureOption(Confirm.confirm[User](code))
        _ <- FutureOption.some(user.update(None, Some(password), None))
        _ <- FutureOption.some(deleteFirstLoginCode(user))
        accessToken <- FutureOption(login(user.email, password, None))
      } yield {
        accessToken
      }
    }

    def validateInvitationCode(email: Email, code: String): Future[Option[NoData]] = {
      getUserByFirstLoginCode(email, code).map(_.map(_ => NoData))
    }

    def loginWithInvitationCode(email: Email, code: String, newPassword: String, lifetime: Option[FiniteDuration]): Future[Option[AccessToken]] = {
      for {
        user <- FutureOption(getUserByFirstLoginCode(email, code))
        _ <- FutureOption.some(user.update(None, Some(newPassword), None))
        _ <- FutureOption.some(deleteFirstLoginCode(user))
        accessToken <- FutureOption.some(UserSessions.newSession(user, lifetime))
      } yield {
        accessToken
      }
    }

    def purchase(email: Email, subscription: String, ended: Boolean): Future[NoData] = Future.failed(new UnsupportedOperationException)
  }

}
