package org.rknown.backend.api.oauth

import org.apache.pekko.actor.ActorSystem
import org.apache.pekko.http.scaladsl.Http
import org.apache.pekko.http.scaladsl.marshallers.sprayjson.SprayJsonSupport._
import org.apache.pekko.http.scaladsl.model.{FormData, HttpMethods, HttpRequest, Uri}
import org.apache.pekko.http.scaladsl.unmarshalling.Unmarshal
import org.rknown.backend.api.{hostnames, rootHostnames}
import org.rknown.backend.core.Conf
import spray.json.DefaultJsonProtocol._
import spray.json.JsObject

import scala.concurrent.{ExecutionContext, Future}

/**
 * Created by Vaclav Zeman on 18. 3. 2019.
 */
object GoogleCaptcha {

  private val captchaEnabled = Conf[Boolean](s"cm.api.captcha-enabled").value
  private val secret = Conf[String]("cm.google.recaptcha").value

  def apply(token: String)(implicit actorSystem: ActorSystem, ec: ExecutionContext): Future[Boolean] = {
    if (captchaEnabled) {
      if (secret.isEmpty) {
        Future.successful(false)
      } else {
        Http().singleRequest(
          HttpRequest(
            HttpMethods.POST,
            Uri("https://www.google.com/recaptcha/api/siteverify"),
            entity = FormData(
              "secret" -> secret,
              "response" -> token
            ).toEntity
          )
        ).flatMap { response =>
          if (response.status.isSuccess()) {
            Unmarshal(response.entity).to[JsObject].map { x =>
              val fields = x.fields
              fields.get("success").exists(_.convertTo[Boolean]) && fields.get("hostname").map(_.convertTo[String]).exists(x => hostnames(x) || rootHostnames(x) || x == "localhost")
            }
          } else {
            response.discardEntityBytes()
            Future.successful(false)
          }
        }
      }
    } else {
      Future.successful(true)
    }
  }

}
