package org.rknown.backend.user.operations.postgresql

import org.rknown.backend.core.models.Hash.Provider.Uni
import org.rknown.backend.core.models._
import org.rknown.backend.core.util.BasicExceptions.{NotImplementedException, ValidationException}
import org.rknown.backend.sql.dao.MetadataRows.{FolderPermission, UserRow}
import org.rknown.backend.sql.dao.{MetadataInsertions, MetadataTables}
import org.rknown.backend.sql.postgresql.PgProfile

import java.time.Instant
import java.sql.Timestamp
import java.util.{Locale => JavaLocale}
import scala.concurrent.{ExecutionContext, Future}

private[postgresql] object PostgresqlSupport {

  import PgProfile.api._

  final case class ResolvedUser(row: UserRow, existedBefore: Boolean)

  val AllFolderPermissions: Set[PermissionLevel] =
    Set(PermissionLevel.CanRead, PermissionLevel.CanAdd, PermissionLevel.CanRemove)

  def idNumber(id: Id): Option[Long] =
    id.extract[Id.Number].map(_.number)
      .orElse(id.extract[Id.Name].flatMap(_.toNumber[Hash.Type.Uni]).map(_.number))
      .orElse(id.extract[Id.Uri].flatMap(_.toName.toNumber[Hash.Type.Uni]).map(_.number))

  def requiredId(id: Id, entityName: String): Long =
    idNumber(id).getOrElse(throw ValidationException("InvalidId", s"Invalid $entityName ID."))

  def userId(id: Long, email: Email): Id = {
    val name = Id.Number(id).toName[Hash.Type.Uni]
    name + name.toUri[User] + Id.Email(email)
  }

  def workspaceId(id: Long): Id = entityId[Workspace](id)

  def teamId(id: Long): Id = entityId[Team](id)

  def folderId(id: Long): Id = entityId[Folder](id)

  def graphId(id: Long): Id = entityId[Graph](id)

  private def entityId[T: TypedPrefix](id: Long): Id = {
    val name = Id.Number(id).toName[Hash.Type.Uni]
    name + name.toUri[T]
  }

  def toUser(row: UserRow): User = {
    val id = row.id.getOrElse(throw new IllegalStateException("A persisted user row has no ID."))
    val email = Email(row.email)
    User(userId(id, email), email, row.nick.getOrElse(""), row.locale.map(Locale[Locale.Localization]))
  }

  def domain(email: Email): String =
    email.email.substring(email.email.lastIndexOf('@') + 1).toLowerCase(JavaLocale.ROOT)

  def wildcardDomain(email: Email): Option[String] =
    Option.when(email.isWildcard)(domain(email)).filter(_.nonEmpty)

  def folderPermission(permission: PermissionLevel): FolderPermission = permission match {
    case PermissionLevel.CanRead => FolderPermission.CanRead
    case PermissionLevel.CanAdd => FolderPermission.CanAdd
    case PermissionLevel.CanRemove => FolderPermission.CanRemove
  }

  def permissionLevel(permission: FolderPermission): PermissionLevel = permission match {
    case FolderPermission.CanRead => PermissionLevel.CanRead
    case FolderPermission.CanAdd => PermissionLevel.CanAdd
    case FolderPermission.CanRemove => PermissionLevel.CanRemove
  }

  def unsupported[A](operation: String): Future[A] =
    Future.failed(unsupportedException(operation))

  def unsupportedDbio[A](operation: String): DBIO[A] =
    DBIO.failed(unsupportedException(operation))

  def validation[A](code: String, message: String): Future[A] =
    Future.failed(ValidationException(code, message))

  def validationDbio[A](code: String, message: String): DBIO[A] =
    DBIO.failed(ValidationException(code, message))

  private def unsupportedException(operation: String): NotImplementedException =
    NotImplementedException(s"$operation is not implemented by the PostgreSQL metadata provider.")

  def findUserByEmail(email: Email): DBIO[Option[UserRow]] =
    MetadataTables.users.filter(_.email === email.email).result.headOption

  def findUserById(id: Long): DBIO[Option[UserRow]] =
    MetadataTables.users.filter(_.id === id).result.headOption

  def insertUser(email: Email,
                 nick: String,
                 password: Option[String],
                 locale: Locale,
                 firstLoginCode: Option[String]): DBIO[UserRow] = {
    validateFirstLoginCode(firstLoginCode)
    MetadataInsertions.users += UserRow(
      id = None,
      email = email.email,
      nick = Option(nick).filter(_.nonEmpty),
      locale = Some(locale.code),
      password = password,
      firstLoginCode = firstLoginCode,
      subscription = None,
      createdAt = Some(Instant.now())
    )
  }

  /**
    * Resolves or atomically creates a concrete user. PostgreSQL's conflict
    * handling keeps the transaction usable when another request wins the race.
    */
  def resolveOrCreateUser(email: Email,
                          locale: Locale,
                          firstLoginCode: Option[String])
                         (implicit ec: ExecutionContext): DBIO[ResolvedUser] = {
    validateFirstLoginCode(firstLoginCode)
    val nick = Option.empty[String]
    val localeCode = Option(locale.code)
    val password = Option.empty[String]
    val subscription = Option.empty[String]
    val createdAt = Option(Timestamp.from(Instant.now()))
    val insert = sql"""insert into core."user"
      (email, nick, locale, password, first_login_code, subscription, created_at)
      values (${email.email}, $nick, $localeCode, $password, $firstLoginCode, $subscription, $createdAt)
      on conflict (email) do nothing
      returning id""".as[Long].headOption

    findUserByEmail(email).flatMap {
      case Some(row) => DBIO.successful(ResolvedUser(row, existedBefore = true))
      case None =>
        insert.flatMap {
          case Some(id) => findUserById(id).map(_.map(ResolvedUser(_, existedBefore = false)).getOrElse(
            throw new IllegalStateException("The inserted user could not be loaded.")))
          case None => findUserByEmail(email).map(_.map(ResolvedUser(_, existedBefore = true)).getOrElse(
            throw new IllegalStateException("The concurrently inserted user could not be loaded.")))
        }
    }
  }

  def validateFirstLoginCode(firstLoginCode: Option[String]): Unit =
    if (firstLoginCode.exists(_.length != org.rknown.backend.sql.dao.MetadataRows.MetadataValues.FirstLoginCodeLength)) {
      throw ValidationException("InvalidFirstLoginCode", "First-login code must contain exactly 32 characters.")
    }
}
