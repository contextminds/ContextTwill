package org.rknown.backend.api.oauth

import org.apache.pekko.actor.ActorSystem
import org.apache.pekko.http.scaladsl.Http
import org.apache.pekko.http.scaladsl.marshallers.sprayjson.SprayJsonSupport._
import org.apache.pekko.http.scaladsl.model.{HttpMethods, HttpRequest, Uri}
import org.apache.pekko.http.scaladsl.unmarshalling.Unmarshal
import com.google.api.client.googleapis.auth.oauth2.GoogleIdTokenVerifier
import com.google.api.client.googleapis.javanet.GoogleNetHttpTransport
import com.google.api.client.json.gson.GsonFactory
import org.rknown.backend.core.Conf
import org.rknown.backend.core.pekko.ToUntyped
import org.rknown.backend.core.models.{AccessToken, Email}
import spray.json.DefaultJsonProtocol._
import spray.json._

import java.util.Collections
import scala.concurrent.{ExecutionContext, Future}

/**
 * Created by Vaclav Zeman on 23. 8. 2017.
 */
object Google extends ToUntyped {

  private val offlineMode = {
    for {
      offline <- Conf[Boolean]("OFFLINE").toOption if offline
      googleToken <- Conf[String]("GOOGLE_ACCESS_TOKEN").toOption.map(AccessToken(_))
      email <- Conf[String]("GOOGLE_USER_EMAIL").toOption
    } yield {
      googleToken -> email
    }
  }

  /**
   * OAuth client ID of this deployment's own Google sign-in (`cm.google.client-id`).
   * Google login is disabled while it is empty, which is the default: Google tokens then
   * neither log in nor create accounts, and no token is sent to Google.
   */
  private val clientId: Option[String] = Conf[String]("cm.google.client-id").toOption.map(_.trim).filter(_.nonEmpty)

  private val verifier = clientId.map { id =>
    val transport = GoogleNetHttpTransport.newTrustedTransport
    val jsonFactory = GsonFactory.getDefaultInstance
    new GoogleIdTokenVerifier.Builder(transport, jsonFactory).setAudience(Collections.singletonList(id)).build
  }

  /**
   * Resolves a Google access token to its account's verified email address.
   *
   * The token must have been issued to this deployment's own client ID. Google's tokeninfo
   * endpoint reports the token's audience, so a token that another app or website obtained
   * from its users cannot be replayed here to log in as them.
   */
  def loginWithAccessToken(accessToken: AccessToken.Google)(implicit actorSystem: ActorSystem, ec: ExecutionContext): Future[Option[String]] = {
    offlineMode match {
      case Some((validAccessToken, email)) =>
        Future.successful(if (accessToken == validAccessToken) Some(email) else None)
      case None => clientId match {
        case None => Future.successful(None)
        case Some(id) =>
          Http().singleRequest(
            HttpRequest(
              HttpMethods.GET,
              Uri("https://oauth2.googleapis.com/tokeninfo").withQuery(Uri.Query("access_token" -> accessToken.token))
            )
          ).flatMap { response =>
            if (response.status.isSuccess()) {
              Unmarshal(response.entity).to[JsObject].map(verifiedEmail(_, id))
            } else {
              response.discardEntityBytes()
              Future.successful(None)
            }
          }
      }
    }
  }

  /** The token's email when the token was issued to `clientId` and Google has verified the address. */
  private def verifiedEmail(tokenInfo: JsObject, clientId: String): Option[String] = {
    def field(name: String): Option[String] = tokenInfo.fields.get(name).collect {
      case JsString(x) => x
      case JsBoolean(x) => x.toString
    }

    if (field("aud").contains(clientId) && field("email_verified").contains("true")) field("email") else None
  }

  /** Resolves a Google ID token, checked against this deployment's client ID, to its verified email address. */
  def loginWithGoogleId(googleId: String)(implicit ec: ExecutionContext): Future[Option[Email]] = Future {
    verifier.flatMap { verifier =>
      Option(verifier.verify(googleId))
        .map(_.getPayload)
        .filter(payload => java.lang.Boolean.TRUE.equals(payload.getEmailVerified))
        .map(payload => Email(payload.getEmail))
    }
  }

}
