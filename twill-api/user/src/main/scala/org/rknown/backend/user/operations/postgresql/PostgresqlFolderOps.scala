package org.rknown.backend.user.operations.postgresql

import org.rknown.backend.core.models.Graph.GraphWithRole
import org.rknown.backend.core.models._
import org.rknown.backend.core.util.BasicExceptions.ValidationException
import org.rknown.backend.core.util.FutureOps.NoData
import org.rknown.backend.sql.dao.MetadataRows.{FolderGraphRow, FolderPermission, FolderPermissionRow, TeamRow}
import org.rknown.backend.sql.dao.MetadataTables
import org.rknown.backend.sql.postgresql.{PgDatabase, PgProfile}
import org.rknown.backend.user.operations.FolderOps

import scala.concurrent.{ExecutionContext, Future}

final class PostgresqlFolderOps(folder: Folder, database: PgDatabase)(implicit ec: ExecutionContext) extends FolderOps {

  import PgProfile.api._
  import MetadataTables.folderPermissionJdbcType
  import PostgresqlQueries._
  import PostgresqlSupport._

  private lazy val persistedFolderId = requiredId(folder.id, "folder")

  override def changeName(name: String): Future[NoData] =
    database.run(MetadataTables.folders.filter(_.id === persistedFolderId).map(_.name).update(name).map(_ => NoData))

  override def changeParent(parent: Option[Folder]): Future[NoData] = {
    val parentId = parent.map(value => requiredId(value.id, "parent folder"))
    val action = parentId match {
      case None => MetadataTables.folders.filter(_.id === persistedFolderId).map(_.parentId).update(None).map(_ => NoData)
      case Some(value) => for {
        _ <- if (parent.exists(_.workspace.hasSameIdAs(folder.workspace))) DBIO.successful(())
          else DBIO.failed(ValidationException("InvalidFolderParent", "The parent folder does not belong to the workspace."))
        cyclic <- reachesFolder(value, persistedFolderId)
        _ <- if (cyclic) DBIO.failed(ValidationException("CyclicFolderPath", "Cyclic folder paths are not allowed."))
          else DBIO.successful(())
        _ <- MetadataTables.folders.filter(_.id === persistedFolderId).map(_.parentId).update(Some(value))
      } yield NoData
    }
    database.run(action.transactionally)
  }

  override def addViewer(workspace: Workspace): Future[NoData] = unsupported("Cross-workspace folder sharing")

  override def removeViewer(workspace: Workspace): Future[NoData] = unsupported("Cross-workspace folder sharing")

  override def getViewers: Future[IndexedSeq[Workspace]] = unsupported("Cross-workspace folder sharing")

  override def addTeam(team: Team, rights: Set[PermissionLevel]): Future[NoData] = {
    val teamId = requiredId(team.id, "team")
    val persistedRights = (rights + PermissionLevel.CanRead).map(folderPermission)
    val action = for {
      _ <- if (folder.workspace.hasSameIdAs(team.workspace)) DBIO.successful(())
        else DBIO.failed(ValidationException("InvalidFolderTeam", "The team does not belong to the folder workspace."))
      _ <- MetadataTables.folderPermissions
        .filter(row => row.folderId === persistedFolderId && row.teamId === teamId).delete
      _ <- MetadataTables.folderPermissions ++= persistedRights.iterator.map(FolderPermissionRow(persistedFolderId, teamId, _)).toSeq
    } yield NoData
    database.run(action.transactionally)
  }

  override def removeTeam(team: Team): Future[NoData] = {
    val teamId = requiredId(team.id, "team")
    database.run(
      MetadataTables.folderPermissions
        .filter(row => row.folderId === persistedFolderId && row.teamId === teamId).delete.map(_ => NoData)
    )
  }

  override def delete(): Future[NoData] =
    database.run(MetadataTables.folders.filter(_.id === persistedFolderId).delete.map(_ => NoData).transactionally)

  override def addGraph(graph: Graph): Future[NoData] = {
    val graphId = requiredId(graph.id, "graph")
    val action = for {
      _ <- if (graph.workspace.exists(_.hasSameIdAs(folder.workspace))) DBIO.successful(())
        else DBIO.failed(ValidationException("InvalidFolderGraph", "The graph does not belong to the folder workspace."))
      _ <- MetadataTables.folderGraphs
        .filter(row => row.folderId === persistedFolderId && row.graphId === graphId).delete
      _ <- MetadataTables.folderGraphs += FolderGraphRow(persistedFolderId, graphId)
    } yield NoData
    database.run(action.transactionally)
  }

  override def removeGraph(graph: Graph): Future[NoData] = {
    val graphId = requiredId(graph.id, "graph")
    database.run(
      MetadataTables.folderGraphs
        .filter(row => row.folderId === persistedFolderId && row.graphId === graphId).delete.map(_ => NoData)
    )
  }

  override def getGraphs(user: Option[User]): Future[IndexedSeq[GraphWithRole]] = {
    val action = user match {
      case None => PostgresqlGraphListing.forFolder(persistedFolderId, None)
      case Some(value) => userContext(value).flatMap {
        case Some(context) => PostgresqlGraphListing.forFolder(persistedFolderId, Some(context))
        case None => DBIO.successful(IndexedSeq.empty)
      }
    }
    database.run(action)
  }

  override def getTeams(user: Option[User]): Future[IndexedSeq[(Team, Set[PermissionLevel])]] = {
    val rows = for {
      permission <- MetadataTables.folderPermissions if permission.folderId === persistedFolderId
      team <- MetadataTables.teams if team.id === permission.teamId
    } yield (team, permission.permission)
    val action = user match {
      case None => rows.result.map(materializeTeamRights)
      case Some(value) => userContext(value).flatMap {
        case None => DBIO.successful(IndexedSeq.empty)
        case Some(context) =>
          val permittedTeams = MetadataTables.teams.filter { team =>
          MetadataTables.workspaces
            .filter(workspace => workspace.id === team.workspaceId && workspace.ownerId === context.id).exists ||
            MetadataTables.workspaceAdmins
              .filter(admin => admin.workspaceId === team.workspaceId && admin.userId === context.id).exists ||
            MetadataTables.teamMembers
              .filter(member => member.teamId === team.id && member.userId === context.id && member.isEditor).exists
          }
          (for {
            permission <- MetadataTables.folderPermissions if permission.folderId === persistedFolderId
            team <- permittedTeams if team.id === permission.teamId
          } yield (team, permission.permission)).result.map(materializeTeamRights)
      }
    }
    database.run(action)
  }

  private def reachesFolder(currentId: Long, searchedId: Long): DBIO[Boolean] =
    sql"""with recursive ancestors(id, parent_id) as (
      select id, parent_id from core.folder where id = $currentId
      union
      select parent.id, parent.parent_id from core.folder parent
      join ancestors child on parent.id = child.parent_id
    )
    select exists(select 1 from ancestors where id = $searchedId)""".as[Boolean].head

  private def materializeTeamRights(rows: Seq[(TeamRow, FolderPermission)]): IndexedSeq[(Team, Set[PermissionLevel])] =
    rows.groupMap(_._1)(_._2).iterator.map { case (teamRow, permissions) =>
      materializeTeam(teamRow) -> permissions.iterator.map(permissionLevel).toSet
    }.toIndexedSeq
}

object PostgresqlFolderOps {

  final class Factory extends FolderOps.Factory {
    override def getMaxId: Future[Long] = PostgresqlSupport.unsupported("Application-generated folder IDs")
  }
}
