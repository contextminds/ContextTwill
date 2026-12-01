package org.rknown.backend.api.service

import org.apache.pekko.actor.typed.ActorSystem
import org.apache.pekko.http.scaladsl.marshallers.sprayjson.SprayJsonSupport._
import org.apache.pekko.http.scaladsl.model.headers.HttpChallenges
import org.apache.pekko.http.scaladsl.server.Directives._
import org.apache.pekko.http.scaladsl.server.{AuthenticationFailedRejection, Directive0, Route}
import org.rknown.backend.api.operations.UserOps
import org.rknown.backend.api.service.Attributes._
import org.rknown.backend.api.service.UserService.PimpedUser
import org.rknown.backend.api.utils.Files
import org.rknown.backend.core.Constraints
import org.rknown.backend.core.http.marshaller.BooleanToResponseMarshaller._
import org.rknown.backend.core.http.util.BasicDirectives.{attributes, namedPath, namedPathPrefix}
import org.rknown.backend.core.http.util.HttpValidation._
import org.rknown.backend.core.http.util.Trimmed._
import org.rknown.backend.core.models._
import org.rknown.backend.core.node.formats.JsonFormats._
import org.rknown.backend.core.validators.CommonValidators
import spray.json.JsValue

import scala.concurrent.ExecutionContext
import scala.concurrent.duration._
import scala.language.postfixOps

/**
  * Created by Vaclav Zeman on 14. 8. 2017.
  */
class UserService(implicit ec: ExecutionContext, system: ActorSystem[_], userToUserOps: User => UserOps) {

  val route: Route = namedPathPrefix("user", "user") {
    attributes[User].apply { user =>
      user.mustBeLogged {
        pathEnd {
          get {
            complete(user)
          } ~ post {
            toStrictEntity(10 seconds) {
              formFields(
                "nick".vtrim.validate(CommonValidators.MaxLength(Constraints.maxNickLength)).?,
                "locale".vtrim.validate(CommonValidators.NonEmptyMaxLength(2)).?,
                "password".vtrim.validate(CommonValidators.NonEmptyMaxLength(Constraints.maxPasswordLength)).?
              ) { (nick, locale, password) =>
                complete(user.update(nick, password, locale.map(Locale[Locale.Localization](_))))
              }
            }
          }
        } ~ path("new-token") {
          post {
            formFields(
              "lifetime".validate(CommonValidators.NonEmpty()).as[Int]
                .validate(CommonValidators.GreaterThan(0) & CommonValidators.LowerThanOrEqualsTo(Constraints.maxLoginLifetime.toMinutes.toInt)).?,
              "exclusive".validate(CommonValidators.RegExp("true|false", msg = "Value must be true or false")).?
            ) { (lifetime, exclusive) =>
              complete(user.issueAccessToken(lifetime.map(Duration(_, MINUTES)), exclusive.contains("true")))
            }
          }
        } ~ path("settings") {
          get {
            Files.downloadRoute(_ => user.getSettings, None, withRanges = false)
          } ~ put {
            entity(as[JsValue]) { data =>
              complete(user.putSettings(data))
            }
          }
        }
      }
    }
  } ~ namedPath("logout", "user") {
    attributes[User].apply { user =>
      user.mustBeLogged {
        attributes[AccessToken].apply { token =>
          complete(user.logout(token))
        }
      }
    }
  } ~ namedPathPrefix("subscription", "user") {
    attributes[User].apply { user =>
      user.mustBeLogged {
        pathEnd {
          complete(user.getSubscription)
        }
      }
    }
  }

}

object UserService {

  implicit class PimpedUser(user: User) {
    def mustBeLogged: Directive0 = if (User.isGuest(user)) reject(AuthenticationFailedRejection(AuthenticationFailedRejection.CredentialsRejected, HttpChallenges.oAuth2("user"))) else pass

    def mustBeOwner(graph: Graph): Directive0 = mustBeLogged & authorize(graph.user.hasSameIdAs(user.id))

    def mustBeMetadataEditor(graph: Graph): Directive0 = mustBeLogged & (mustBeOwner(graph) | attribute(Attributes.graphRoleKey).flatMap(role => authorize(role.canEditMetadata)))

    def mustBeEditor(graph: Graph): Directive0 = mustBeLogged & (mustBeOwner(graph) | attribute(Attributes.graphRoleKey).flatMap(role => authorize(role.canEditContent)))
  }

}
