package org.rknown.backend.api.service

import org.apache.pekko.http.scaladsl.marshallers.sprayjson.SprayJsonSupport._
import org.apache.pekko.http.scaladsl.server.Directives._
import org.apache.pekko.http.scaladsl.server.Route
import org.rknown.backend.api.operations.UserOps
import org.rknown.backend.core.http.marshaller.BooleanToResponseMarshaller._
import org.rknown.backend.core.http.util.BasicDirectives._
import org.rknown.backend.core.http.util.BasicRejections
import org.rknown.backend.core.http.util.Trimmed._
import org.rknown.backend.core.models._
import org.rknown.backend.core.node.formats.JsonFormats._

import scala.concurrent.duration._
import scala.language.postfixOps

/**
  * Created by Vaclav Zeman on 22. 9. 2018.
  */
class SecretService(implicit userToFactoryOps: User.type => UserOps.Factory) {

  val route: Route = namedPath("delete-test-user", "user") {
    delete {
      rejectEmptyResponseWith404 {
        parameter("pswd".vtrim) {
          case "dfsvlkdsfk368vs4gS" => complete(User.deleteUser("test@contextminds.com"))
          case _ => reject(BasicRejections.NotFoundRejection)
        }
      }
    }
  } ~ namedPath("purchase" / AnonymousService.secretKey, "user") {
    post {
      toStrictEntity(10 seconds) {
        formFields(
          "email".vtrim,
          "permalink".vtrim,
          "ended_at".?
        ) { (email, subscription, ended) =>
          complete(User.purchase(email, subscription, ended.isDefined))
        }
      }
    }
  } ~ namedPath("user" / AnonymousService.secretKey / Segment, "user") { email =>
    delete {
      rejectEmptyResponseWith404 {
        complete(User.deleteUser(email))
      }
    }
  }

}