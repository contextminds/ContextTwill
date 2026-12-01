package org.rknown.backend.user.operations.validation

import org.rknown.backend.core.Constraints
import org.rknown.backend.core.models._
import org.rknown.backend.core.models.validators.GraphValidators
import org.rknown.backend.core.util.FutureOps.AutoFuture._
import org.rknown.backend.core.util.FutureOps.NoData
import org.rknown.backend.core.util.TryOps._
import org.rknown.backend.core.validators.CommonValidators
import org.rknown.backend.core.validators.CommonValidators.{EmailValidator, ForAll, MaxSize, NotEqualTo}
import org.rknown.backend.core.validators.Validator.{PimpedAnyColl, validate}
import org.rknown.backend.user.operations.UserOps
import org.rknown.backend.user.operations.transitive.TransitiveUserOps

import scala.concurrent.{ExecutionContext, Future}

/**
  * Created by Vaclav Zeman on 17. 2. 2020.
  */
class ValidationUserOps(user: User, userOps: UserOps)(implicit ec: ExecutionContext) extends TransitiveUserOps(userOps) {

  override def changePassword(newPassword: String): Future[NoData] = {
    for {
      newPassword <- validate(newPassword)(CommonValidators.NonEmpty() & CommonValidators.MaxLength(Constraints.maxPasswordLength))
    } yield {
      userOps.changePassword(newPassword)
    }
  }

  override def update(nick: String, locale: Locale): Future[NoData] = {
    for {
      nick <- validate(nick)(CommonValidators.MaxLength(Constraints.maxNickLength))
    } yield {
      userOps.update(nick, locale)
    }
  }

  override def delete(): Future[NoData] = {
    userOps.getWorkspacesCount.zip(userOps.getPersonalGraphsCount).flatMap { case (wc, gc) =>
      for {
        _ <- validate(wc)(CommonValidators.EqualTo(0))
        _ <- validate(gc)(CommonValidators.EqualTo(0))
      } yield {
        userOps.delete()
      }
    }
  }

  override def createWorkspace(name: String): Future[Workspace] = {
    for (name <- validate(name)(CommonValidators.MaxLength(50) & CommonValidators.NonEmpty())) yield {
      val validated = if (Constraints.superAdmins(user.email.email)) {
        Future.successful(0)
      } else {
        userOps.getWorkspacesCount.flatMap { numberOfWorkspaces =>
          validate(numberOfWorkspaces)(CommonValidators.LowerThan(Constraints.maxWorkspacesPerUser))
        }
      }
      validated.flatMap(_ => userOps.createWorkspace(name))
    }
  }

  override def createGraph(workspace: Option[Id], name: String, isPrivate: Boolean, linkSharing: Boolean, comment: String, tags: Set[String]): Future[Graph] = {
    for {
      name <- validate(name)(GraphValidators.GraphName)
      comment <- validate(comment)(CommonValidators.MaxLength(Constraints.maxDescriptionLength))
      tags <- validate(tags)(CommonValidators.MaxSize(Constraints.maxGraphTags)).flatMap(_.validateItems(CommonValidators.MaxLength(Constraints.maxNameLength)))
    } yield {
      val validated = if (Constraints.superAdmins(user.email.email)) {
        Future.successful(0)
      } else {
        userOps.getPersonalGraphsCount.flatMap {
          validate(_)(CommonValidators.LowerThan(Constraints.maxGraphsPerUser))
        }
      }
      validated.flatMap(_ => userOps.createGraph(workspace, name, isPrivate, linkSharing, comment, tags))
    }
  }

  override def copyGraphsTo(ids: Set[Id], target: Option[Either[Workspace, Folder]]): Future[IndexedSeq[(Id, Graph)]] = {
    if (Constraints.superAdmins(user.email.email)) {
      userOps.copyGraphsTo(ids, target)
    } else {
      userOps.getPersonalGraphsCount.flatMap { x =>
        validate(x + ids.size - 1)(CommonValidators.LowerThan(Constraints.maxGraphsPerUser)).map(_ => userOps.copyGraphsTo(ids, target))
      }
    }
  }

  override def putSubUsers(emails: IndexedSeq[Email]): Future[NoData] = {
    validate(emails.distinct)(MaxSize(Constraints.maxSubUsers))
      .flatMap(emails => validate(emails)(ForAll()(EmailValidator.map[Email](_.email) & NotEqualTo(user.email).map(_.email))))
      .map(emails => userOps.putSubUsers(emails))
  }

}

object ValidationUserOps {

  class Factory(userFactoryOps: UserOps.Factory) extends UserOps.Factory {
    def getUser(id: Id, password: Option[String]): Future[Option[User]] = userFactoryOps.getUser(id, password)

    def getUserByFirstLoginCode(email: Email, code: String): Future[Option[User]] = {
      for {
        email <- validate(email)(CommonValidators.EmailValidator.map(_.email))
        code <- validate(code)(CommonValidators.NonEmptyMaxLength(1500))
      } yield {
        userFactoryOps.getUserByFirstLoginCode(email, code)
      }
    }

    def register(email: Email, nick: String, password: Option[String], locale: Locale, firstLoginCode: Option[String]): Future[User] = {
      for {
        email <- validate(email)(CommonValidators.EmailValidator.map(_.email))
        nick <- validate(nick)(CommonValidators.MaxLength(Constraints.maxNickLength))
        password <- password.map(validate(_)(CommonValidators.NonEmpty() & CommonValidators.MaxLength(Constraints.maxPasswordLength))).toTry
        firstLoginCode <- firstLoginCode.map(validate(_)(CommonValidators.Length(32))).toTry
      } yield {
        userFactoryOps.register(email, nick, password, locale, firstLoginCode)
      }
    }
  }

}
