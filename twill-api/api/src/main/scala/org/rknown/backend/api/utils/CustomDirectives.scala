package org.rknown.backend.api.utils

import org.apache.pekko.NotUsed
import org.apache.pekko.http.scaladsl.model.StatusCodes
import org.apache.pekko.http.scaladsl.model.headers.{EntityTagRange, HttpChallenges, `If-Match`}
import org.apache.pekko.http.scaladsl.server.Directives._
import org.apache.pekko.http.scaladsl.server.directives.{AuthenticationDirective, Credentials}
import org.apache.pekko.http.scaladsl.server.{AuthenticationFailedRejection, Directive, Directive1, Route}
import org.apache.pekko.http.scaladsl.unmarshalling.Unmarshal
import org.apache.pekko.stream.Materializer
import org.apache.pekko.stream.scaladsl.{Sink, Source}
import org.rknown.backend.api.hostnames
import org.rknown.backend.api.operations.UserOps
import org.rknown.backend.core.http.util.BasicRejections
import org.rknown.backend.core.models.{AccessToken, Locale, User, UserSession}
import org.rknown.backend.core.node.formats.JsonFormats.accessTokenUnmarshaller

import scala.concurrent.duration.FiniteDuration
import scala.concurrent.{ExecutionContext, Future}
import scala.util.Try

object CustomDirectives {

  def hostname: Directive1[String] = optionalHeaderValueByName("X-Forwarded-Host").flatMap {
    case Some(x) => provide(x.replaceFirst(",.*", "").trim)
    case None => extractHost
  }.map(host => if (hostnames(host)) host else hostnames.head)

  def authenticateWithTokenOrCookie(locale: Locale, lifetime: Option[FiniteDuration])(implicit ec: ExecutionContext, mat: Materializer, userToFactoryOps: User.type => UserOps.Factory): AuthenticationDirective[UserSession] = AuthenticationDirective(
    authenticateOAuth2Async("user", {
      case Credentials.Provided(token) => Unmarshal(token).to[AccessToken].map(Option(_))
      case _ => Future.successful(None)
    }).or(cookie("cmAccessToken").flatMap(x => onSuccess(Unmarshal(x.value).to[AccessToken]))).recover[Tuple1[AccessToken]](_ => reject(AuthenticationFailedRejection(AuthenticationFailedRejection.CredentialsMissing, HttpChallenges.oAuth2("user"))))
      .flatMap(accessToken => onSuccess(User.loginByAccessToken(accessToken, locale, lifetime).map(_.map(UserSession.Logged(_, accessToken)))).flatMap[Tuple1[UserSession]] {
        case Some(session) => provide(session)
        case None => reject(BasicRejections.NotFoundRejection)
      }.recover(_ =>
        reject(AuthenticationFailedRejection(AuthenticationFailedRejection.CredentialsRejected, HttpChallenges.oAuth2("user")))
      ))
  )

  def completeWithFuture(x: Future[_]): Route = onSuccess(x)(_ => complete(StatusCodes.OK))

  def revision: Directive1[Option[Long]] = optionalHeaderValueByName("Revision").map(_.flatMap(x => Try(x.toLong).toOption))

  /**
    * We need this if we don't want to connection abort during stream materialization and first chunk consuming.
    * If the materialization and head consuming process failed, then this directive is rejected
    *  - (without this directive, it should return 200 and then aborts connection if an error occurs during materialization and streaming process)
    * @param data input stream
    * @tparam T stream item type
    * @return
    */
  def materializeFirstChunk[T](data: Source[T, NotUsed]): Directive1[Source[T, NotUsed]] = {
    extractMaterializer.flatMap { implicit map =>
      val preMat = data.prefixAndTail(1).runWith(Sink.head)
      onSuccess(preMat).tmap { case (head, tail) =>
        Source(head).concat(tail)
      }
    }
  }

  def ifMatchEtagHeader: Directive1[Option[String]] = optionalHeaderValueByType(`If-Match`).map { ifMatch =>
    ifMatch.flatMap(_.m match {
      case EntityTagRange.* => None
      case EntityTagRange.Default(tags) => tags.headOption.map(_.tag)
    })
  }

}