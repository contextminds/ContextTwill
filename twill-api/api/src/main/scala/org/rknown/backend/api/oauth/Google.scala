package org.rknown.backend.api.oauth

import org.apache.pekko.actor.ActorSystem
import org.apache.pekko.http.scaladsl.Http
import org.apache.pekko.http.scaladsl.marshallers.sprayjson.SprayJsonSupport._
import org.apache.pekko.http.scaladsl.model.headers.{Authorization, OAuth2BearerToken}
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

  private val verifier = {
    val clientId = Conf[String]("cm.google.client-id").value
    if (clientId.isEmpty) {
      None
    } else {
      val transport = GoogleNetHttpTransport.newTrustedTransport
      val jsonFactory = GsonFactory.getDefaultInstance
      Some(new GoogleIdTokenVerifier.Builder(transport, jsonFactory).setAudience(Collections.singletonList(clientId)).build)
    }
  }

  def loginWithAccessToken(accessToken: AccessToken.Google)(implicit actorSystem: ActorSystem, ec: ExecutionContext): Future[Option[String]] = {
    offlineMode match {
      case Some((validAccessToken, email)) =>
        Future.successful(if (accessToken == validAccessToken) Some(email) else None)
      case None =>
        Http().singleRequest(
          HttpRequest(
            HttpMethods.GET,
            Uri("https://www.googleapis.com/oauth2/v2/userinfo"),
            List(Authorization(OAuth2BearerToken(accessToken.token)))
          )
        ).flatMap { response =>
          if (response.status.isSuccess()) {
            Unmarshal(response.entity).to[JsObject].map(_.fields.get("email").map(_.convertTo[String]))
          } else {
            response.discardEntityBytes()
            Future.successful(None)
          }
        }
    }
  }

  def loginWithGoogleId(googleId: String)(implicit ec: ExecutionContext): Future[Option[Email]] = Future {
    verifier.flatMap { verifier =>
      val idToken = Option(verifier.verify(googleId))
      idToken.map(_.getPayload).map(x => Email(x.getEmail))
    }
  }

}
