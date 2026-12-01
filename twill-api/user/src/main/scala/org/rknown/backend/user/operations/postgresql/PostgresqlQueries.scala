package org.rknown.backend.user.operations.postgresql

import org.rknown.backend.core.models._
import org.rknown.backend.core.models.Hash.Provider.Uni
import org.rknown.backend.sql.dao.MetadataRows.{FolderRow, GraphRow, TeamRow, WorkspaceRow}
import org.rknown.backend.sql.dao.MetadataTables
import org.rknown.backend.sql.postgresql.PgProfile

import scala.concurrent.ExecutionContext

private[postgresql] object PostgresqlQueries {

  import PgProfile.api._
  import PostgresqlSupport._
  private implicit val dbioExecutionContext: ExecutionContext = ExecutionContext.parasitic

  final case class UserContext(id: Long, email: Email) {
    val domain: String = PostgresqlSupport.domain(email)
  }

  def userContext(user: User): DBIO[Option[UserContext]] =
    idNumber(user.id) match {
      case Some(id) => DBIO.successful(Some(UserContext(id, user.email)))
      case None => MetadataTables.users.filter(_.email === user.email.email).result.headOption.map(
        _.map(row => UserContext(row.id.getOrElse(throw new IllegalStateException("A persisted user row has no ID.")), Email(row.email)))
      )
    }

  private lazy val workspaceWithRoleCompiled = Compiled((workspaceId: Rep[Long], userId: Rep[Long],
                                                         userDomain: Rep[String]) =>
    MetadataTables.workspaces.filter(_.id === workspaceId).map { workspace =>
      val admin = MetadataTables.workspaceAdmins
        .filter(row => row.workspaceId === workspace.id && row.userId === userId).exists
      val concrete = for {
        team <- MetadataTables.teams if team.workspaceId === workspace.id
        member <- MetadataTables.teamMembers if member.teamId === team.id && member.userId === userId
      } yield member.isEditor
      val domain = (for {
        team <- MetadataTables.teams if team.workspaceId === workspace.id
        member <- MetadataTables.teamDomainMembers if member.teamId === team.id && member.domain === userDomain
      } yield member.teamId).exists
      (workspace, admin, concrete.filter(identity).exists, concrete.exists, domain)
    })

  def workspaceWithRole(workspaceId: Long, user: UserContext): DBIO[Option[(WorkspaceRow, Role)]] =
    workspaceWithRoleCompiled(workspaceId, user.id, user.domain).result.headOption
      .map(_.flatMap { case (workspace, admin, editor, member, domain) =>
      val role = if (workspace.ownerId == user.id) Some(Role.Owner)
      else if (admin) Some(Role.Admin)
      else if (editor) Some(Role.Editor)
      else if (member || domain) Some(Role.Member)
      else None
      role.map(workspace -> _)
    })

  def workspaceRowsFor(user: UserContext): DBIO[IndexedSeq[WorkspaceRow]] =
    PostgresqlFolderAccess.workspaceRowsWithRolesFor(user).map(_.map(_._1))

  def accessibleFolders(workspaceId: Option[Long], user: UserContext): DBIO[IndexedSeq[(FolderRow, Set[PermissionLevel])]] =
    PostgresqlFolderAccess.accessibleFolders(workspaceId, user)

  def graphFromTags(row: GraphRow, tags: Set[String]): Graph = {
    val id = row.id.getOrElse(throw new IllegalStateException("A persisted graph row has no ID."))
    Graph(
      id = graphId(id),
      user = userIdForOwner(row.ownerId),
      workspace = row.workspaceId.map(PostgresqlSupport.workspaceId),
      name = row.name,
      isPrivate = true,
      linkSharing = row.linkSharing,
      lastEdit = row.lastModified,
      created = row.createdAt,
      comment = row.comment,
      tags = tags
    )
  }

  def materializeFolder(row: FolderRow): Folder = {
    val id = row.id.getOrElse(throw new IllegalStateException("A persisted folder row has no ID."))
    Folder(folderId(id), row.name, workspaceId(row.workspaceId), row.parentId.map(folderId))
  }

  def materializeTeam(row: TeamRow): Team = {
    val id = row.id.getOrElse(throw new IllegalStateException("A persisted team row has no ID."))
    Team(teamId(id), workspaceId(row.workspaceId), row.name, row.isPrimary)
  }

  def materializeWorkspace(row: WorkspaceRow): Workspace = {
    val id = row.id.getOrElse(throw new IllegalStateException("A persisted workspace row has no ID."))
    Workspace(workspaceId(id), row.name, userIdForOwner(row.ownerId))
  }

  /** Owner references only need their canonical numeric/name identity here. */
  private def userIdForOwner(id: Long): Id = {
    val name = Id.Number(id).toName[Hash.Type.Uni]
    name + name.toUri[User]
  }
}
