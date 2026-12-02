package org.rknown.backend.api.actor

import org.apache.pekko.Done
import org.apache.pekko.actor.typed.scaladsl.AskPattern.{Askable, schedulerFromActorSystem}
import org.apache.pekko.actor.typed.scaladsl.{ActorContext, Behaviors}
import org.apache.pekko.actor.typed.{ActorRef, ActorSystem, Behavior}
import org.apache.pekko.pattern.StatusReply
import org.apache.pekko.util.Timeout
import org.rknown.backend.api.actor
import org.rknown.backend.api.actor.UserSessions._
import org.rknown.backend.api.models.Services
import org.rknown.backend.core.models.AccessToken.InternalExclusive
import org.rknown.backend.core.models.Hash.Provider.Uni
import org.rknown.backend.core.models.{AccessToken, Hash, Id, User}
import org.rknown.backend.core.pekko.actor.ActorHub
import org.rknown.backend.core.util.FutureOps.PimpedFuture
import org.rknown.backend.core.{Conf, Constraints}

import java.time.Instant
import scala.collection.concurrent.TrieMap
import scala.concurrent.duration.{DurationInt, DurationLong, FiniteDuration}
import scala.concurrent.{ExecutionContext, Future}
import scala.language.postfixOps
import scala.util.{Failure, Success}

class UserSessions private(user: User, private val accessTokens: Map[AccessToken, TokenLife],
                           private val exclusiveAccessTokens: Map[InternalExclusive, TokenLife],
                           closingState: Option[(UserSessions, Future[Done])])
                          (implicit context: ActorContext[Command], services: Services,
                           ec: ExecutionContext, now: () => Instant) {

  private def updatedUserSessions(accessTokens: Map[AccessToken, TokenLife], exclusiveAccessTokens: Map[InternalExclusive, TokenLife]) = {
    new UserSessions(user, accessTokens, exclusiveAccessTokens, closingState)
  }

  private def allTokens: Iterator[(AccessToken, TokenLife)] =
    accessTokens.iterator ++ exclusiveAccessTokens.iterator

  private def tokenLife(accessToken: AccessToken): Option[TokenLife] = accessToken match {
    case token: InternalExclusive => exclusiveAccessTokens.get(token)
    case token => accessTokens.get(token)
  }

  private def addTokenToCache(accessToken: AccessToken, allowReuse: Boolean) = tokenCache.get(accessToken) match {
    case Some(x) => allowReuse && x == context.self
    case None => tokenCache.putIfAbsent(accessToken, context.self).isEmpty
  }

  private def withoutAccessToken(accessToken: AccessToken): UserSessions = {
    tokenCache.remove(accessToken, context.self)
    accessToken match {
      case token: InternalExclusive => updatedUserSessions(accessTokens, exclusiveAccessTokens.removed(token))
      case token => updatedUserSessions(accessTokens.removed(token), exclusiveAccessTokens)
    }
  }

  private def persistAccessTokens(): Future[Done] = {
    val currentTime = now()
    val valid = allTokens.filterNot(_._2.isExpiredAt(currentTime)).toMap
    userId(user) match {
      case Some(id) => services.metaStorage.replaceAccessTokens(id, valid).map(_ => Done)
      case None => Future.failed(new IllegalArgumentException("User has no persisted session ID"))
    }
  }

  private def evictIfFull[T <: AccessToken](tokens: Map[T, TokenLife], token: T, limit: Int): UserSessions = {
    if (tokens.size >= limit && !tokens.contains(token)) {
      val evicted = tokens.minBy(_._2.expiration)(instantOrdering)._1
      withoutAccessToken(evicted)
    } else this
  }

  private def withAccessToken(accessToken: AccessToken, life: TokenLife, allowReuse: Boolean): Option[UserSessions] = {
    if (addTokenToCache(accessToken, allowReuse)) {
      val effectiveLife = accessToken match {
        case token: InternalExclusive => exclusiveAccessTokens.getOrElse(token, life)
        case _ => life
      }
      val updated = accessToken match {
        case token: InternalExclusive =>
          val session = evictIfFull(exclusiveAccessTokens, token, maxExclusiveTokensPerUserSession)
          updatedUserSessions(session.accessTokens, session.exclusiveAccessTokens.updated(token, effectiveLife))
        case token =>
          val session = evictIfFull(accessTokens, token, maxTokensPerUserSession)
          updatedUserSessions(session.accessTokens.updated(token, effectiveLife), session.exclusiveAccessTokens)
      }
      Some(updated)
    } else None
  }

  private def getBehaviorAfterTokenRemoved(newUserSession: UserSessions): Behavior[Command] = {
    if (newUserSession.accessTokens.isEmpty && newUserSession.exclusiveAccessTokens.isEmpty) {
      context.self ! Close()
    }
    newUserSession.userSession
  }

  private def userSession: Behavior[Command] = Behaviors.receiveMessage[Command] {
    case AddToken(accessToken, lifetime, allowReuse, replyTo) =>
      withAccessToken(accessToken, TokenLife(now(), lifetime), allowReuse) match {
        case Some(newUserSession) =>
          replyTo ! true
          newUserSession.userSession
        case None =>
          replyTo ! false
          Behaviors.same
      }
    case RemoveToken(accessToken, replyTo) =>
      val updated = withoutAccessToken(accessToken)
      replyTo.foreach(_ ! StatusReply.success(Done))
      getBehaviorAfterTokenRemoved(updated)
    case Close(replyTo) =>
      closingState match {
        case Some((stateBeforeClose, persisted)) =>
          replyTo.foreach(_ ! persisted)
          if (persisted.isCompleted) {
            if (stateBeforeClose.accessTokens != accessTokens || stateBeforeClose.exclusiveAccessTokens != exclusiveAccessTokens) {
              new UserSessions(user, accessTokens, exclusiveAccessTokens, None).userSession
            } else {
              allTokens.foreach { case (token, _) => tokenCache.remove(token, context.self) }
              Behaviors.stopped
            }
          } else {
            Behaviors.same
          }
        case None =>
          val persisted = persistAccessTokens()
          persisted.onComplete(_ => context.self ! Close())
          replyTo match {
            case Some(ref) => ref ! persisted
            case None => persisted.logFailed()
          }
          new UserSessions(user, accessTokens, exclusiveAccessTokens, Some(this -> persisted)).userSession
      }
    case GetUser(accessToken, replyTo) =>
      val currentTime = now()
      tokenLife(accessToken).filterNot(_.isExpiredAt(currentTime)) match {
        case Some(life) =>
          replyTo ! Some(user)
          accessToken match {
            case _: InternalExclusive => Behaviors.same
            case token =>
              updatedUserSessions(accessTokens.updated(token, life.copy(start = currentTime)), exclusiveAccessTokens).userSession
          }
        case None =>
          replyTo ! None
          getBehaviorAfterTokenRemoved(withoutAccessToken(accessToken))
      }
    case UpdateUser(user, replyTo) =>
      replyTo.foreach(_ ! StatusReply.success(Done))
      new UserSessions(user, accessTokens, exclusiveAccessTokens, closingState).userSession
  }

}

object UserSessions {

  type SessionData = (User, Map[AccessToken, TokenLife])
  type Hub = ActorRef[ActorHub.Command[SessionData, Command]]

  //private val logger = Logger[UserSessions]
  private val maxTokensPerUserSession = 5
  private val maxExclusiveTokensPerUserSession = 50
  private val instantOrdering: Ordering[Instant] = Ordering.fromLessThan(_.isBefore(_))
  private val tokenCache = TrieMap.empty[AccessToken, ActorRef[Command]]
  private lazy val loggedUser = Conf[String]("cm.api.logged-user").value.split('=') match {
    case Array(email, token) if email.nonEmpty && token.nonEmpty => Some(email -> token)
    case _ => None
  }

//  private lazy val persisted = collection.mutable.ArrayBuffer.empty[(User, Iterable[(AccessToken, UserSessions.TokenLife)])]
//
//  private implicit val tokenLifeFormat: RootJsonFormat[TokenLife] = jsonFormat2(TokenLife.apply)

//  def persist(): Unit = {
//    val writer = new PrintWriter(Conf[File]("cm.user-sessions-file").value, "UTF-8")
//    try {
//      persisted.synchronized {
//        persisted.foreach(x => writer.println(x.toJson.compactPrint))
//        println("Persisted user sessions: " + persisted.length)
//        persisted.clear()
//      }
//    } finally {
//      writer.close()
//    }
//  }
//
//  def loadPersisted()(implicit hub: Hub, system: ActorSystem[_], ec: ExecutionContext): Unit = {
//    val file = Conf[File]("cm.user-sessions-file").value
//    if (file.exists()) {
//      val source = Source.fromFile(file, "UTF-8")
//      implicit val timeout: Timeout = 10 seconds
//
//      try {
//        val it = for {
//          line <- source.getLines()
//          (user, tokens) = line.parseJson.convertTo[(User, Iterable[(AccessToken, UserSessions.TokenLife)])]
//          (token, tokenLife) <- tokens if !tokenLife.isExpired
//        } yield {
//          val accessToken = loggedUser match {
//            case Some((email, token)) if email == user.email.email => AccessToken(token)
//            case _ => token
//          }
//          newSessionByAccessToken(user, Some(tokenLife.lifetime), accessToken).logFailed()
//        }
//        val loadedSessionsCount = Await.result(FutureOps.reduce(it)(_.map(_ => 1))(_ + _).getOrElse(Future.successful(0)), Duration.Inf)
//        println("Loaded user sessions: " + loadedSessionsCount)
//      } finally {
//        source.close()
//        file.delete()
//      }
//    }
//  }

  sealed trait Command

  private case class Close(replyTo: Option[ActorRef[Future[Done]]] = None) extends Command

  private case class AddToken(accessToken: AccessToken, lifetime: FiniteDuration, allowReuse: Boolean,
                              replyTo: ActorRef[Boolean]) extends Command

  private case class RemoveToken(accessToken: AccessToken, replyTo: Option[ActorRef[StatusReply[Done]]] = None) extends Command

  private case class GetUser(accessToken: AccessToken, replyTo: ActorRef[Option[User]]) extends Command

  private case class UpdateUser(user: User, replyTo: Option[ActorRef[StatusReply[Done]]] = None) extends Command

  case class TokenLife(start: Instant, lifetime: FiniteDuration) {
    def expiration: Instant = start.plusMillis(lifetime.toMillis)

    def isExpired: Boolean = isExpiredAt(Instant.now())

    private[actor] def isExpiredAt(now: Instant): Boolean = !now.isBefore(expiration)

    def timeToExpiration: FiniteDuration = timeToExpirationAt(Instant.now())

    private[actor] def timeToExpirationAt(now: Instant): FiniteDuration = {
      java.time.Duration.between(now, expiration).toMillis.max(0L).milliseconds
    }
  }

  object TokenLife {
    def apply(lifetime: FiniteDuration): TokenLife = new TokenLife(Instant.now(), lifetime)
  }

  private def addTokenCommand(accessToken: AccessToken, lifetime: Option[FiniteDuration], allowReuse: Boolean)(replyTo: ActorRef[Boolean]): AddToken =
    AddToken(accessToken, lifetime.getOrElse(Constraints.defaultLoginLifetime), allowReuse, replyTo)

  private def getUserCommand(accessToken: AccessToken)(replyTo: ActorRef[Option[User]]): GetUser = GetUser(accessToken, replyTo)

  private[actor] def sessionKey(user: User): String = user.email.email

  private def userId(user: User): Option[Id.Number] = user.optId1.flatMap(_.toNumber[Hash.Type.Uni])

  private def getOrCreateSession(user: User)(implicit hub: Hub, system: ActorSystem[_], ec: ExecutionContext,
                                             timeout: Timeout, services: Services): Future[ActorRef[Command]] = {
    val key = sessionKey(user)
    (hub ? ActorHub.Command.get[SessionData, Command](key)).flatMap {
      case Some(session) => Future.successful(session)
      case None => userId(user) match {
        case Some(id) =>
          services.metaStorage.getAccessTokens(id).flatMap { tokens =>
            hub.askWithStatus(ActorHub.Command.getOrCreate[SessionData, Command](key, user -> tokens))
          }
        case None => Future.failed(new IllegalArgumentException("User has no persisted session ID"))
      }
    }
  }

  def newSession(user: User, lifetime: Option[FiniteDuration])(implicit hub: Hub, system: ActorSystem[_], ec: ExecutionContext, timeout: Timeout, services: Services): Future[AccessToken] =
    newSession(user, lifetime, loggedUser)

  private[actor] def newSession(user: User, lifetime: Option[FiniteDuration], configuredUser: Option[(String, String)])(implicit hub: Hub, system: ActorSystem[_], ec: ExecutionContext, timeout: Timeout, services: Services): Future[AccessToken] =
    registerSession(user, lifetime, allowReuse = true) {
      configuredUser match {
        case Some((email, token)) if email == user.email.email => AccessToken(token)
        case _ => AccessToken.create()
      }
    }

  def newSessionWithFreshToken(user: User, lifetime: Option[FiniteDuration], exclusive: Boolean = false)(implicit hub: Hub, system: ActorSystem[_], ec: ExecutionContext, timeout: Timeout, services: Services): Future[AccessToken] =
    registerSession(user, lifetime, allowReuse = false)(if (exclusive) AccessToken.createExclusive() else AccessToken.create())

  private def registerSession(user: User, lifetime: Option[FiniteDuration], allowReuse: Boolean)(createToken: => AccessToken)(implicit hub: Hub, system: ActorSystem[_], ec: ExecutionContext, timeout: Timeout, services: Services): Future[AccessToken] = {
    def newAccessToken(userSession: ActorRef[Command]): Future[AccessToken] = {
      val accessToken = createToken
      (userSession ? addTokenCommand(accessToken, lifetime, allowReuse)).flatMap {
        case true =>
          userSession ! UpdateUser(user)
          Future.successful(accessToken)
        case false => newAccessToken(userSession)
      }
    }

    getOrCreateSession(user).flatMap(newAccessToken)
  }

  def newSessionByAccessToken(user: User, lifetime: Option[FiniteDuration], accessToken: AccessToken)(implicit hub: Hub, system: ActorSystem[_], ec: ExecutionContext, timeout: Timeout, services: Services): Future[Boolean] = {
    getOrCreateSession(user).flatMap { userSession =>
      userSession ! UpdateUser(user)
      userSession ? addTokenCommand(accessToken, lifetime, allowReuse = true)
    }
  }

  def closeSession(accessToken: AccessToken): Unit = {
    for (userSession <- tokenCache.get(accessToken)) {
      userSession ! RemoveToken(accessToken)
    }
  }

  /** Completes once the user's live session (if any) holds the new user, so a following read sees it. */
  def updateUser(user: User)(implicit hub: Hub, system: ActorSystem[_], ec: ExecutionContext, timeout: Timeout): Future[Done] =
    (hub ? ActorHub.Command.get[SessionData, Command](sessionKey(user))).flatMap {
      case Some(userSession) => userSession.askWithStatus(replyTo => UpdateUser(user, Some(replyTo)))
      case None => Future.successful(Done)
    }

  def closeSession(user: User, accessToken: AccessToken)(implicit hub: Hub, system: ActorSystem[_], ec: ExecutionContext,
                                                         timeout: Timeout, services: Services): Future[Done] =
    getOrCreateSession(user).flatMap(_.askWithStatus(replyTo => RemoveToken(accessToken, Some(replyTo))))

  def shutdown(implicit system: ActorSystem[_], ec: ExecutionContext, timeout: Timeout): Future[Done] = {
    val sessions = tokenCache.valuesIterator.toSet
    val saves = sessions.toVector.map(_.ask[Future[Done]](replyTo => Close(Some(replyTo))).flatten)
    Future.sequence(saves.map(_.transform(result => Success(result)))).flatMap { results =>
      results.collectFirst { case Failure(error) => error } match {
        case Some(error) => Future.failed(error)
        case None => Future.successful(Done)
      }
    }
  }

  def getUser(accessToken: AccessToken, clock: () => Instant = () => Instant.now())(userIdToUser: Id => Future[Option[User]])
             (implicit system: ActorSystem[_], ec: ExecutionContext, timeout: Timeout, services: Services, hub: Hub): Future[Option[User]] = {
    tokenCache.get(accessToken) match {
      case Some(userSession) => userSession ? getUserCommand(accessToken)
      case None =>
        services.metaStorage.getAccessToken(accessToken).flatMap {
          case Some((_, life)) if accessToken.isInstanceOf[InternalExclusive] && life.isExpiredAt(clock()) =>
            Future.successful(None)
          case Some((id, _)) =>
            userIdToUser(id).flatMap {
              case Some(user) => getOrCreateSession(user).flatMap(_ ? getUserCommand(accessToken))
              case None => Future.successful(None)
            }
          case None => Future.successful(None)
        }
    }
  }

  private def userSession(user: User, tokens: Map[AccessToken, TokenLife])
                         (implicit ec: ExecutionContext, services: Services, now: () => Instant): Behavior[Command] = {
    Behaviors.setup[Command] { implicit context =>
      val currentTime = now()
      val (exclusive, regular) = tokens.iterator.filterNot(_._2.isExpiredAt(currentTime))
        .toVector.sortBy(_._2.expiration)(instantOrdering.reverse)
        .partition(_._1.isInstanceOf[InternalExclusive])
      val session = new UserSessions(user,
        Map.from(regular.take(maxTokensPerUserSession)),
        Map.from(exclusive.iterator.collect { case (token: InternalExclusive, life) => token -> life }
          .take(maxExclusiveTokensPerUserSession)), None)
      session.allTokens.foreach { case (token, _) => tokenCache.putIfAbsent(token, context.self) }
      context.setReceiveTimeout(10 minutes, Close())
      session.userSession
    }
  }

  private[actor] def withClock(now: () => Instant)(implicit ec: ExecutionContext, services: Services): Behavior[ActorHub.Command[SessionData, Command]] =
    ActorHub[SessionData, Command] { case (user, tokens) => userSession(user, tokens)(ec, services, now) }

  def apply()(implicit ec: ExecutionContext, services: Services): Behavior[ActorHub.Command[SessionData, Command]] =
    withClock(() => Instant.now())

}
