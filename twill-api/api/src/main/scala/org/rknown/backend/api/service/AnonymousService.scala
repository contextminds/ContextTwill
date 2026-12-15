package org.rknown.backend.api.service

import org.apache.pekko.http.scaladsl.marshallers.sprayjson.SprayJsonSupport._
import org.apache.pekko.http.scaladsl.server.Directives._
import org.apache.pekko.http.scaladsl.server.Route
import org.rknown.backend.api.operations.UserOps
import org.rknown.backend.api.service.Attributes._
import org.rknown.backend.api.utils.ProtectedOperations
import org.rknown.backend.core.http.marshaller.BooleanToResponseMarshaller._
import org.rknown.backend.core.http.util.BasicDirectives._
import org.rknown.backend.core.http.util.HttpValidation._
import org.rknown.backend.core.http.util.Trimmed._
import org.rknown.backend.core.models._
import org.rknown.backend.core.node.formats.JsonFormats._
import org.rknown.backend.core.validators.CommonValidators
import org.rknown.backend.core.{Conf, Constraints}

import scala.concurrent.duration._
import scala.language.postfixOps

/**
 * Created by Vaclav Zeman on 22. 9. 2018.
 */
class AnonymousService(implicit userToFactoryOps: User.type => UserOps.Factory) {

  val route: Route = namedPathPrefix("login", "user") {
    post {
      toStrictEntity(10 seconds) {
        formFields(
          "email".vtrim.validate(CommonValidators.EmailValidator),
          "password".vtrim.validate(CommonValidators.NonEmptyMaxLength(Constraints.maxPasswordLength)),
          "lifetime".as[Int].validate(CommonValidators.GreaterThan(0) & CommonValidators.LowerThanOrEqualsTo(Constraints.maxLoginLifetime.toMinutes.toInt)).?
        ) { (email, password, lifetime) =>
          rejectEmptyResponseWith400("LoginFailed", "Email or password is not valid.") {
            complete(User.login(email, password, lifetime.map(Duration(_, MINUTES))))
          }
        } ~ formFields(
          "token".vtrim.validate(CommonValidators.NonEmpty()).as[AccessToken],
          "lifetime".as[Int].validate(CommonValidators.GreaterThan(0) & CommonValidators.LowerThanOrEqualsTo(Constraints.maxLoginLifetime.toMinutes.toInt)).?,
          "masterKey".?
        ) { (token, lifetime, masterKey) =>
          rejectEmptyResponseWith400("LoginFailed", "Token is not valid.") {
            attributes[Locale].apply { locale =>
              complete(User.login(token, locale, lifetime.map(Duration(_, MINUTES)), masterKey))
            }
          }
        } ~ formFields(
          "googleId".vtrim.validate(CommonValidators.NonEmpty()),
          "lifetime".as[Int].validate(CommonValidators.GreaterThan(0) & CommonValidators.LowerThanOrEqualsTo(Constraints.maxLoginLifetime.toMinutes.toInt)).?,
          "masterKey".?
        ) { (googleId, lifetime, masterKey) =>
          rejectEmptyResponseWith400("LoginFailed", "Token is not valid.") {
            attributes[Locale].apply { locale =>
              complete(User.login(googleId, locale, lifetime.map(Duration(_, MINUTES)), masterKey))
            }
          }
        }
      }
    }
  } ~ namedPath("register", "user") {
    post {
      toStrictEntity(10 seconds) {
        formFields(
          "email".vtrim.validate(CommonValidators.EmailValidator),
          "password".vtrim.validate(CommonValidators.NonEmptyMaxLength(Constraints.maxPasswordLength)),
          "nick".vtrim.validate(CommonValidators.NonEmptyMaxLength(Constraints.maxNickLength)).?,
          "token".vtrim.validate(CommonValidators.NonEmptyMaxLength(1500)).?,
          "locale".vtrim.validate(CommonValidators.NonEmptyDefaultLength).?,
          "noTrial".as[Boolean].?,
          "masterKey".?
        ) { (email, password, nick, token, localeStr, noTrial, masterKey) =>
          authorize(ProtectedOperations.configured.allowsSignUp(masterKey)) {
            attributes[Locale].apply { localeBrowser =>
              val locale = localeStr.map(Locale[Locale.Localization](_)).getOrElse(localeBrowser)
              complete(User.register(email, nick.getOrElse(""), password, locale, token.getOrElse(""), noTrial.contains(true)))
            }
          }
        }
      }
    }
  } ~ namedPath("activate-account", "user") {
    get {
      parameter("code".vtrim) { code =>
        rejectEmptyResponseWith404 {
          complete(User.activateAccount(code))
        }
      }
    }
  } ~ namedPath("reset-password", "user") {
    post {
      formField(
        "email".vtrim.validate(CommonValidators.EmailValidator),
        "token".vtrim.validate(CommonValidators.NonEmptyMaxLength(1500)).?
      ) { (email, token) =>
        complete(User.resetPassword(email, token.getOrElse("")))
      }
    }
  } ~ namedPath("change-password", "user") {
    post {
      formField(
        "password".vtrim.validate(CommonValidators.NonEmptyMaxLength(Constraints.maxPasswordLength)),
        "code".vtrim
      ) { (password, code) =>
        rejectEmptyResponseWith404 {
          complete(User.changePassword(password, code))
        }
      }
    }
  } ~ namedPath("login-with-invitation-code", "user") {
    get {
      parameters(
        "email".vtrim.validate(CommonValidators.EmailValidator),
        "code".vtrim.validate(CommonValidators.NonEmptyMaxLength(1500))
      ) { (email, code) =>
        rejectEmptyResponseWith404 {
          complete(User.validateInvitationCode(email, code))
        }
      }
    } ~ post {
      toStrictEntity(10 seconds) {
        formFields(
          "email".vtrim.validate(CommonValidators.EmailValidator),
          "code".vtrim.validate(CommonValidators.NonEmptyMaxLength(1500)),
          "newPassword".vtrim.validate(CommonValidators.NonEmptyMaxLength(Constraints.maxPasswordLength)),
          "lifetime".as[Int].validate(CommonValidators.GreaterThan(0) & CommonValidators.LowerThanOrEqualsTo(Constraints.maxLoginLifetime.toMinutes.toInt)).?
        ) { (email, code, newPassword, lifetime) =>
          rejectEmptyResponseWith404 {
            complete(User.loginWithInvitationCode(email, code, newPassword, lifetime.map(Duration(_, MINUTES))))
          }
        }
      }
    }
  }

}

object AnonymousService {

  val secretKey: String = Conf[String]("cm.sla.secret-key").value

}
