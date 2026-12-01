package org.rknown.backend.user.operations.postgresql

import org.rknown.backend.core.models.Graph.GraphWithRole
import org.rknown.backend.core.models.Hash.Provider.Uni
import org.rknown.backend.core.models._
import org.rknown.backend.core.util.FutureOps.NoData
import org.rknown.backend.core.util.PasswordHash
import org.rknown.backend.sql.dao.MetadataRows.{GraphRow, GraphTagRow, TeamRow, UserRow, WorkspaceRow}
import org.rknown.backend.sql.dao.{MetadataInsertions, MetadataTables}
import org.rknown.backend.sql.postgresql.{PgDatabase, PgProfile}
import org.rknown.backend.user.operations.UserOps

import java.time.Instant
import scala.concurrent.{ExecutionContext, Future}
import scala.util.control.NonFatal

final class PostgresqlUserOps(user: User, database: PgDatabase)(implicit ec: ExecutionContext) extends UserOps {

  import PgProfile.api._
  import PostgresqlQueries._
  import PostgresqlSupport._

  private lazy val persistedUserId = requiredId(user.id, "user")

  override def changePassword(newPassword: String): Future[NoData] =
    database.run(
      MetadataTables.users.filter(_.id === persistedUserId)
        .map(row => (row.password, row.firstLoginCode))
        .update((Some(PasswordHash.hash(newPassword)), None))
        .map(_ => NoData)
        .transactionally
    )

  override def deleteFirstLoginCode(): Future[NoData] =
    database.run(MetadataTables.users.filter(_.id === persistedUserId).map(_.firstLoginCode).update(None).map(_ => NoData))

  override def update(nick: String, locale: Locale): Future[NoData] =
    database.run(
      MetadataTables.users.filter(_.id === persistedUserId)
        .map(row => (row.nick, row.locale))
        .update((Option(nick).filter(_.nonEmpty), Some(locale.code)))
        .map(_ => NoData)
        .transactionally
    )

  override def delete(): Future[NoData] =
    database.run(MetadataTables.users.filter(_.id === persistedUserId).delete.map(_ => NoData).transactionally)

  override def createWorkspace(name: String): Future[Workspace] = {
    val action = for {
      workspaceRow <- MetadataInsertions.workspaces += WorkspaceRow(None, name, persistedUserId, None)
      workspaceId = workspaceRow.id.get
      _ <- MetadataInsertions.teams += TeamRow(None, "Everyone", workspaceId, isPrimary = true)
    } yield materializeWorkspace(workspaceRow)
    database.run(action.transactionally)
  }

  override def getWorkspaces: Future[IndexedSeq[Workspace]] =
    database.run(
      userContext(user).flatMap { maybeContext =>
        val action: DBIO[IndexedSeq[Workspace]] = maybeContext match {
          case Some(context) => workspaceRowsFor(context).map(_.map(materializeWorkspace))
          case None => DBIO.successful(IndexedSeq.empty)
        }
        action
      }
    )

  override def getWorkspace(id: Id): Future[Option[Workspace.WorkspaceWithRole]] =
    idNumber(id) match {
      case None => Future.successful(None)
      case Some(workspaceId) => database.run(userContext(user).flatMap { maybeContext =>
        val action: DBIO[Option[Workspace.WorkspaceWithRole]] = maybeContext match {
          case Some(context) => workspaceWithRole(workspaceId, context).map(_.map { case (workspace, role) =>
            Workspace.WorkspaceWithRole(materializeWorkspace(workspace), role)
          })
          case None => DBIO.successful(None)
        }
        action
      })
    }

  override def getWorkspacesCount: Future[Int] =
    database.run(MetadataTables.workspaces.filter(_.ownerId === persistedUserId).length.result)

  override def copyGraphsTo(ids: Set[Id], target: Option[Either[Workspace, Folder]]): Future[IndexedSeq[(Id, Graph)]] = {
    val graphIds = ids.flatMap(idNumber)
    val action = idNumber(user.id) match {
      case Some(userId) => PostgresqlGraphCopy.copy(user, userId, graphIds, target)
      case None => DBIO.successful(IndexedSeq.empty[(Id, Graph)])
    }
    database.run(action.transactionally)
  }

  override def getGraphs: Future[IndexedSeq[GraphWithRole]] = {
    val action = userContext(user).flatMap {
      case None => DBIO.successful(IndexedSeq.empty[GraphWithRole])
      case Some(context) => PostgresqlGraphListing.forUser(context)
    }
    database.run(action)
  }

  override def getPersonalGraphsCount: Future[Int] =
    database.run(MetadataTables.graphs.filter(_.ownerId === persistedUserId).length.result)

  override def getGraph(id: Id): Future[Option[GraphWithRole]] = id.extract[Id.SharedName] match {
    case Some(_) => unsupported("Shared graph ID lookup")
    case None => idNumber(id) match {
      case None => Future.successful(None)
      case Some(graphId) => database.run(for {
        context <- userContext(user)
        graph <- context match {
          case Some(userContext) => PostgresqlGraphListing.forGraph(graphId, userContext)
          case None => DBIO.successful(None)
        }
      } yield graph)
    }
  }

  override def getPermissions: Future[Permissions] = {
    val action = userContext(user).flatMap {
      case None => DBIO.successful(Permissions.empty)
      case Some(context) => for {
        workspaces <- PostgresqlFolderAccess.workspaceRowsWithRolesFor(context)
        folders <- accessibleFolders(None, context)
      } yield {
        val foldersByWorkspace = folders.groupBy(_._1.workspaceId)
        Permissions(workspaces.iterator.map { case (workspace, role) =>
          val folderPermissions = foldersByWorkspace.getOrElse(workspace.id.get, IndexedSeq.empty).iterator.map {
            case (folder, rights) => Id.Number(folder.id.get).toName[Hash.Type.Uni] -> rights
          }.toMap
          Id.Number(workspace.id.get).toName[Hash.Type.Uni] -> Permissions.Workspace(role, folderPermissions)
        }.toMap)
      }
    }
    database.run(action)
  }

  override def getFolders: Future[IndexedSeq[Folder]] =
    database.run(userContext(user).flatMap { maybeContext =>
      val action: DBIO[IndexedSeq[Folder]] = maybeContext match {
        case Some(context) => accessibleFolders(None, context).map(_.map(value => materializeFolder(value._1)))
        case None => DBIO.successful(IndexedSeq.empty)
      }
      action
    })

  override def createGraph(workspace: Option[Id],
                           name: String,
                           isPrivate: Boolean,
                           linkSharing: Boolean,
                           comment: String,
                           tags: Set[String]): Future[Graph] = {
    if (!isPrivate) {
      validation("InvalidGraphPrivacy", "PostgreSQL metadata supports private graphs only.")
    } else {
      val workspaceId = workspace.map(requiredId(_, "workspace"))
      val now = Instant.now()
      val action = for {
        row <- MetadataInsertions.graphs += GraphRow(None, name, persistedUserId, workspaceId, linkSharing, comment, now, now)
        graphId = row.id.get
        normalizedTags = tags.iterator.map(_.replace('|', ';')).toSet
        _ <- MetadataTables.graphTags ++= normalizedTags.iterator.map(GraphTagRow(graphId, _)).toSeq
      } yield graphFromTags(row, normalizedTags)
      database.run(action.transactionally)
    }
  }

  override def putSubUsers(emails: IndexedSeq[Email]): Future[NoData] = unsupported("Sub-user persistence")

  override def getSubUsers: Future[IndexedSeq[Email]] = unsupported("Sub-user persistence")

  override def getKnowledgeBases: Future[IndexedSeq[KnowledgeBase]] = unsupported("KnowledgeBase persistence")

}

object PostgresqlUserOps {

  final class Factory(database: PgDatabase)(implicit ec: ExecutionContext) extends UserOps.Factory {

    import PgProfile.api._
    import PostgresqlSupport._

    private val userByEmailCompiled = Compiled((email: Rep[String]) =>
      MetadataTables.users.filter(_.email === email))
    private val userByIdCompiled = Compiled((userId: Rep[Long]) =>
      MetadataTables.users.filter(_.id === userId))
    private val userByFirstLoginCodeCompiled = Compiled((email: Rep[String], code: Rep[String]) =>
      MetadataTables.users.filter(row => row.email === email && row.firstLoginCode === code.?))

    override def getUser(id: Id, password: Option[String]): Future[Option[User]] = {
      val action = id.extract[Id.Email] match {
        case Some(value) => userByEmailCompiled(value.email.email).result.headOption
        case None => idNumber(id) match {
          case Some(value) => userByIdCompiled(value).result.headOption
          case None => MetadataTables.users.filter(_ => LiteralColumn(false)).result.headOption
        }
      }
      database.run(action).flatMap { row =>
        password match {
          case Some(secret) => checkPassword(row, secret)
          case None => Future.successful(row)
        }
      }.map(_.map(toUser))
    }

    /**
      * Returns the row only when `password` matches its stored hash. After a successful check,
      * a legacy MD5 or weaker hash is replaced with a current one. A failed replacement does not
      * fail the login; it is retried at the next login.
      */
    private def checkPassword(row: Option[UserRow], password: String): Future[Option[UserRow]] = {
      val matched = for {
        found <- row
        stored <- found.password if PasswordHash.verify(password, stored)
      } yield found -> stored
      matched match {
        case Some((found, stored)) if PasswordHash.needsRehash(stored) && found.id.nonEmpty =>
          database.run(
            MetadataTables.users.filter(r => r.id === found.id.get && r.password === stored)
              .map(_.password)
              .update(Some(PasswordHash.hash(password)))
          ).recover { case NonFatal(_) => 0 }.map(_ => Some(found))
        case other => Future.successful(other.map(_._1))
      }
    }

    override def getUserByFirstLoginCode(email: Email, code: String): Future[Option[User]] =
      database.run(
        userByFirstLoginCodeCompiled(email.email, code).result.headOption
          .map(_.map(toUser))
      )

    override def register(email: Email,
                          nick: String,
                          password: Option[String],
                          locale: Locale,
                          firstLoginCode: Option[String]): Future[User] =
      database.run(insertUser(email, nick, password.map(PasswordHash.hash), locale, firstLoginCode).map(toUser).transactionally)
  }
}
