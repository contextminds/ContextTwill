package org.rknown.backend.user.operations.postgresql

import org.rknown.backend.core.models.{PermissionLevel, Role}
import org.rknown.backend.sql.dao.MetadataRows.{FolderRow, WorkspaceRow}
import org.rknown.backend.sql.dao.MetadataTables
import org.rknown.backend.sql.postgresql.PgProfile
import org.rknown.backend.user.operations.postgresql.PostgresqlQueries.UserContext

import scala.concurrent.ExecutionContext

private[postgresql] object PostgresqlFolderAccess {

  import PgProfile.api._
  import MetadataTables.folderPermissionJdbcType
  import PostgresqlSupport.{AllFolderPermissions, permissionLevel}

  private implicit val dbioExecutionContext: ExecutionContext = ExecutionContext.parasitic

  private def workspaceRoleRows(userId: Rep[Long], userDomain: Rep[String]) = {
    val ownedIds = MetadataTables.workspaces.filter(_.ownerId === userId).map(_.id)
    val administeredIds = MetadataTables.workspaceAdmins.filter(_.userId === userId).map(_.workspaceId)
    val concreteIds = for {
      member <- MetadataTables.teamMembers if member.userId === userId
      team <- MetadataTables.teams if team.id === member.teamId
    } yield team.workspaceId
    val domainIds = for {
      member <- MetadataTables.teamDomainMembers if member.domain === userDomain
      team <- MetadataTables.teams if team.id === member.teamId
    } yield team.workspaceId
    val candidateIds = ownedIds.union(administeredIds).union(concreteIds).union(domainIds)
    val candidates = for {
      workspaceId <- candidateIds
      workspace <- MetadataTables.workspaces if workspace.id === workspaceId
    } yield workspace
    candidates.map { workspace =>
      val owner = workspace.ownerId === userId
      val admin = MetadataTables.workspaceAdmins
        .filter(row => row.workspaceId === workspace.id && row.userId === userId)
        .exists
      val concreteMembership = for {
        team <- MetadataTables.teams if team.workspaceId === workspace.id
        member <- MetadataTables.teamMembers if member.teamId === team.id && member.userId === userId
      } yield member
      val editor = concreteMembership.filter(_.isEditor).exists
      (workspace, owner, admin, editor)
    }
  }

  private lazy val workspaceRolesCompiled = Compiled((userId: Rep[Long], userDomain: Rep[String]) =>
    workspaceRoleRows(userId, userDomain))

  def workspaceRowsWithRolesFor(user: UserContext): DBIO[IndexedSeq[(WorkspaceRow, Role)]] =
    workspaceRolesCompiled(user.id, user.domain).result.map(_.iterator.map { case (workspace, owner, admin, editor) =>
      val role = if (owner) Role.Owner
      else if (admin) Role.Admin
      else if (editor) Role.Editor
      else Role.Member
      workspace -> role
    }.toIndexedSeq)

  private def privilegedFolderRows(folders: Query[MetadataTables.Folders, FolderRow, Seq], userId: Rep[Long]) = {
    val ownedIds = MetadataTables.workspaces.filter(_.ownerId === userId).map(_.id)
    val administeredIds = MetadataTables.workspaceAdmins.filter(_.userId === userId).map(_.workspaceId)
    val privilegedIds = ownedIds.union(administeredIds)
    for {
      privilegedId <- privilegedIds
      folder <- folders if folder.workspaceId === privilegedId
    } yield folder
  }

  private def grantedFolderRows(folders: Query[MetadataTables.Folders, FolderRow, Seq],
                                userId: Rep[Long], userDomain: Rep[String]) = {
    // Start with the user's teams so the grant lookup can use the team_id index.
    val teamIds = MetadataTables.teamMembers.filter(_.userId === userId).map(_.teamId)
      .union(MetadataTables.teamDomainMembers.filter(_.domain === userDomain).map(_.teamId))
    for {
      teamId <- teamIds
      permission <- MetadataTables.folderPermissions if permission.teamId === teamId
      folder <- folders if folder.id === permission.folderId
    } yield (folder, permission.permission)
  }

  private lazy val allPrivilegedFoldersCompiled = Compiled((userId: Rep[Long]) =>
    privilegedFolderRows(MetadataTables.folders, userId))
  private lazy val workspacePrivilegedFoldersCompiled = Compiled((userId: Rep[Long], workspaceId: Rep[Long]) =>
    privilegedFolderRows(MetadataTables.folders.filter(_.workspaceId === workspaceId), userId))
  private lazy val allGrantedFoldersCompiled = Compiled((userId: Rep[Long], userDomain: Rep[String]) =>
    grantedFolderRows(MetadataTables.folders, userId, userDomain))
  private lazy val workspaceGrantedFoldersCompiled = Compiled((userId: Rep[Long], userDomain: Rep[String], workspaceId: Rep[Long]) =>
    grantedFolderRows(MetadataTables.folders.filter(_.workspaceId === workspaceId), userId, userDomain))

  def accessibleFolders(workspaceId: Option[Long],
                        user: UserContext): DBIO[IndexedSeq[(FolderRow, Set[PermissionLevel])]] = {
    val privilegedFolders = workspaceId match {
      case Some(id) => workspacePrivilegedFoldersCompiled(user.id, id).result
      case None => allPrivilegedFoldersCompiled(user.id).result
    }
    val grants = workspaceId match {
      case Some(id) => workspaceGrantedFoldersCompiled(user.id, user.domain, id).result
      case None => allGrantedFoldersCompiled(user.id, user.domain).result
    }

    for {
      privileged <- privilegedFolders
      granted <- grants
    } yield {
      val privilegedIds = privileged.iterator.map(_.id.get).toSet
      val teamRights = granted.iterator.filterNot { case (folder, _) => privilegedIds(folder.id.get) }
        .toSeq.groupMap(_._1)(value => permissionLevel(value._2))
      privileged.iterator.map(_ -> AllFolderPermissions).toIndexedSeq ++
        teamRights.iterator.map { case (folder, rights) => folder -> rights.toSet }.toIndexedSeq
    }
  }
}
