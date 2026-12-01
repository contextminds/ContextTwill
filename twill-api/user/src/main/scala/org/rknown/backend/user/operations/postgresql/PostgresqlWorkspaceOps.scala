package org.rknown.backend.user.operations.postgresql

import org.rknown.backend.core.models._
import org.rknown.backend.core.util.BasicExceptions.ValidationException
import org.rknown.backend.core.util.FutureOps.NoData
import org.rknown.backend.sql.dao.MetadataRows.{FolderPermission, FolderRow, TeamRow, WorkspaceAdminRow}
import org.rknown.backend.sql.dao.{MetadataInsertions, MetadataTables}
import org.rknown.backend.sql.postgresql.{PgDatabase, PgProfile}
import org.rknown.backend.user.operations.WorkspaceOps

import scala.concurrent.{ExecutionContext, Future}

final class PostgresqlWorkspaceOps(workspace: Workspace, database: PgDatabase)(implicit ec: ExecutionContext) extends WorkspaceOps {

  import PgProfile.api._
  import PostgresqlQueries._
  import PostgresqlSupport._
  import MetadataTables.folderPermissionJdbcType

  private lazy val persistedWorkspaceId = requiredId(workspace.id, "workspace")

  override def changeName(name: String): Future[NoData] =
    database.run(MetadataTables.workspaces.filter(_.id === persistedWorkspaceId).map(_.name).update(name).map(_ => NoData))

  override def transferOwnership(owner: User): Future[NoData] = {
    val ownerId = requiredId(owner.id, "user")
    database.run(
      MetadataTables.workspaces.filter(_.id === persistedWorkspaceId).map(_.ownerId).update(ownerId).map(_ => NoData).transactionally
    )
  }

  override def delete(): Future[NoData] =
    database.run(MetadataTables.workspaces.filter(_.id === persistedWorkspaceId).delete.map(_ => NoData).transactionally)

  override def addSecondaryOwner(email: Email,
                                 firstLoginCode: Option[String]): Future[Workspace.SecondaryOwner.Resolved] = {
    val action = for {
      resolved <- resolveOrCreateUser(email, Locale.default[Locale.Localization], firstLoginCode)
      userId = resolved.row.id.get
      _ <- MetadataTables.workspaceAdmins
        .filter(row => row.workspaceId === persistedWorkspaceId && row.userId === userId)
        .delete
      _ <- MetadataTables.workspaceAdmins += WorkspaceAdminRow(persistedWorkspaceId, userId)
    } yield Workspace.SecondaryOwner.Resolved(toUser(resolved.row), exists = resolved.existedBefore)
    database.run(action.transactionally)
  }

  override def removeSecondaryOwner(user: User): Future[NoData] = {
    val userId = requiredId(user.id, "user")
    database.run(
      MetadataTables.workspaceAdmins
        .filter(row => row.workspaceId === persistedWorkspaceId && row.userId === userId)
        .delete.map(_ => NoData)
    )
  }

  override def getSecondaryOwners: Future[IndexedSeq[User]] =
    database.run((for {
      relation <- MetadataTables.workspaceAdmins if relation.workspaceId === persistedWorkspaceId
      user <- MetadataTables.users if user.id === relation.userId
    } yield user).result.map(_.map(toUser).toIndexedSeq))

  override def getSecondaryOwnersCount: Future[Int] =
    database.run(MetadataTables.workspaceAdmins.filter(_.workspaceId === persistedWorkspaceId).length.result)

  override def getGraphs(user: Option[User]): Future[IndexedSeq[Graph.GraphWithFolders]] = {
    val rows = MetadataTables.graphs.filter(_.workspaceId === Option(persistedWorkspaceId))
    val action = user match {
      case None => PostgresqlGraphListing.withFolders(rows, None)
      case Some(value) => userContext(value).flatMap {
        case None => DBIO.successful(IndexedSeq.empty)
        case Some(context) => PostgresqlGraphListing.withWorkspaceFolders(persistedWorkspaceId, context)
      }
    }
    database.run(action)
  }

  override def createTeam(name: String, isPrimary: Boolean): Future[Team] =
    database.run(
      (MetadataInsertions.teams += TeamRow(None, name, persistedWorkspaceId, isPrimary))
        .map(materializeTeam)
        .transactionally
    )

  override def getTeams(user: Option[User]): Future[IndexedSeq[Team.TeamWithFolders]] = {
    val rows = MetadataTables.teams.filter(_.workspaceId === persistedWorkspaceId)
    val action = user match {
      case None => materializeTeamsWithFolders(rows)
      case Some(value) => userContext(value).flatMap {
        case None => DBIO.successful(IndexedSeq.empty)
        case Some(context) => materializeTeamsWithFolders(visibleTeams(rows, context, workspace.owner.hasSameIdAs(value.id)))
      }
    }
    database.run(action)
  }

  override def getTeamsFolders: Future[IndexedSeq[(Team, IndexedSeq[(Folder, Set[PermissionLevel])])]] = {
    val teams = MetadataTables.teams.filter(_.workspaceId === persistedWorkspaceId)
    val permissions = for {
      team <- teams
      permission <- MetadataTables.folderPermissions if permission.teamId === team.id
      folder <- MetadataTables.folders if folder.id === permission.folderId
    } yield (team.id, folder, permission.permission)
    val action = for {
      teamRows <- teams.result
      permissionRows <- permissions.result
    } yield {
      val permissionsByTeam = permissionRows.groupBy(_._1)
      teamRows.iterator.map { team =>
        val folders = permissionsByTeam.getOrElse(team.id.get, Seq.empty)
          .groupBy(_._2).iterator.map { case (folder, rights) =>
            materializeFolder(folder) -> rights.iterator.map(value => permissionLevel(value._3)).toSet
          }.toIndexedSeq
        materializeTeam(team) -> folders
      }.toIndexedSeq
    }
    database.run(action)
  }

  override def getTeam(id: Id, user: Option[User]): Future[Option[Team]] = idNumber(id) match {
    case None => Future.successful(None)
    case Some(teamId) =>
      val rows = MetadataTables.teams.filter(row => row.id === teamId && row.workspaceId === persistedWorkspaceId)
      val action = user match {
        case None => rows.result.headOption.map(_.map(materializeTeam))
        case Some(value) => userContext(value).flatMap {
          case None => DBIO.successful(None)
          case Some(context) => visibleTeams(rows, context, workspace.owner.hasSameIdAs(value.id))
            .result.headOption.map(_.map(materializeTeam))
        }
      }
      database.run(action)
  }

  override def getTeamsCount: Future[Int] =
    database.run(MetadataTables.teams.filter(_.workspaceId === persistedWorkspaceId).length.result)

  override def createFolder(name: String, parent: Option[Folder]): Future[Folder] = {
    val parentId = parent.map(value => requiredId(value.id, "parent folder"))
    val action = for {
      _ <- if (parent.forall(_.workspace.hasSameIdAs(workspace.id))) DBIO.successful(())
        else DBIO.failed(ValidationException("InvalidFolderParent", "The parent folder does not belong to the workspace."))
      row <- MetadataInsertions.folders += FolderRow(None, name, persistedWorkspaceId, parentId)
    } yield materializeFolder(row)
    database.run(action.transactionally)
  }

  override def getSharedFolders: Future[IndexedSeq[Folder]] = unsupported("Cross-workspace folder sharing")

  override def getFolders(user: Option[User]): Future[IndexedSeq[(Folder, Set[PermissionLevel])]] = user match {
    case None => database.run(
      MetadataTables.folders.filter(_.workspaceId === persistedWorkspaceId).result
        .map(_.map(row => materializeFolder(row) -> Set.empty[PermissionLevel]).toIndexedSeq)
    )
    case Some(value) => database.run(userContext(value).flatMap { maybeContext =>
      val action: DBIO[IndexedSeq[(Folder, Set[PermissionLevel])]] = maybeContext match {
        case Some(context) => accessibleFolders(Some(persistedWorkspaceId), context)
          .map(_.map { case (folder, rights) => materializeFolder(folder) -> rights })
        case None => DBIO.successful(IndexedSeq.empty)
      }
      action
    })
  }

  override def getFolder(id: Id, user: User): Future[Option[(Folder, Set[PermissionLevel])]] = idNumber(id) match {
    case None => Future.successful(None)
    case Some(folderId) => database.run(userContext(user).flatMap { maybeContext =>
      val action: DBIO[Option[(Folder, Set[PermissionLevel])]] = maybeContext match {
        case None => DBIO.successful(None)
        case Some(context) =>
          val owner = workspace.owner.hasSameIdAs(user.id)
          PostgresqlWorkspaceOps.folderRightsCompiled(folderId, persistedWorkspaceId, context.id, context.domain)
            .result.headOption.map(_.flatMap { case (folder, admin, canRead, canAdd, canRemove) =>
              val rights: Set[PermissionLevel] = if (owner || admin) AllFolderPermissions
              else Seq[Option[PermissionLevel]](
                Option.when(canRead)(PermissionLevel.CanRead),
                Option.when(canAdd)(PermissionLevel.CanAdd),
                Option.when(canRemove)(PermissionLevel.CanRemove)
              ).flatten.toSet
              Option.when(rights.nonEmpty)(materializeFolder(folder) -> rights)
            })
      }
      action
    })
  }

  override def getFoldersCount: Future[Int] =
    database.run(MetadataTables.folders.filter(_.workspaceId === persistedWorkspaceId).length.result)

  override def getKnowledgeBases: Future[IndexedSeq[KnowledgeBase]] = unsupported("KnowledgeBase persistence")

  private def visibleTeams(teams: Query[MetadataTables.Teams, TeamRow, Seq],
                           user: UserContext,
                           isOwner: Boolean): Query[MetadataTables.Teams, TeamRow, Seq] =
    if (isOwner) teams
    else teams.filter { team =>
      MetadataTables.workspaceAdmins
        .filter(admin => admin.workspaceId === team.workspaceId && admin.userId === user.id).exists ||
        MetadataTables.teamMembers
          .filter(member => member.teamId === team.id && member.userId === user.id && member.isEditor).exists
    }

  private def materializeTeamsWithFolders(teams: Query[MetadataTables.Teams, TeamRow, Seq]): DBIO[IndexedSeq[Team.TeamWithFolders]] = {
    val folderLinks = (for {
      team <- teams
      permission <- MetadataTables.folderPermissions if permission.teamId === team.id
    } yield (team.id, permission.folderId)).distinct
    for {
      teamRows <- teams.result
      links <- folderLinks.result
    } yield {
      val foldersByTeam = links.groupMap(_._1)(_._2)
      teamRows.iterator.map { row =>
        Team.TeamWithFolders(
          materializeTeam(row),
          foldersByTeam.getOrElse(row.id.get, Seq.empty).map(folderId).toIndexedSeq
        )
      }.toIndexedSeq
    }
  }
}

object PostgresqlWorkspaceOps {

  import PgProfile.api._
  import MetadataTables.folderPermissionJdbcType

  private lazy val folderRightsCompiled = Compiled((folderId: Rep[Long], workspaceId: Rep[Long],
                                                   userId: Rep[Long], userDomain: Rep[String]) =>
    MetadataTables.folders
      .filter(folder => folder.id === folderId && folder.workspaceId === workspaceId)
      .map { folder =>
        val admin = MetadataTables.workspaceAdmins
          .filter(row => row.workspaceId === folder.workspaceId && row.userId === userId).exists
        def granted(permission: FolderPermission): Rep[Boolean] = MetadataTables.folderPermissions
          .filter { grant =>
            grant.folderId === folder.id && grant.permission === permission &&
              (MetadataTables.teamMembers
                .filter(member => member.teamId === grant.teamId && member.userId === userId).exists ||
                MetadataTables.teamDomainMembers
                  .filter(member => member.teamId === grant.teamId && member.domain === userDomain).exists)
          }.exists
        (folder, admin, granted(FolderPermission.CanRead), granted(FolderPermission.CanAdd),
          granted(FolderPermission.CanRemove))
      })

  final class Factory(database: PgDatabase)(implicit ec: ExecutionContext) extends WorkspaceOps.Factory {

    import PgProfile.api._
    import PostgresqlQueries._
    import PostgresqlSupport._

    override def getWorkspace(id: Id): Future[Option[Workspace]] = idNumber(id) match {
      case Some(value) => database.run(MetadataTables.workspaces.filter(_.id === value).result.headOption.map(_.map(materializeWorkspace)))
      case None => Future.successful(None)
    }

    override def getMaxId: Future[Long] = unsupported("Application-generated workspace IDs")
  }
}
