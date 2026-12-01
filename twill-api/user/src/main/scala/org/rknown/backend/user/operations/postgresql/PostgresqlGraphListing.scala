package org.rknown.backend.user.operations.postgresql

import org.rknown.backend.core.models.{Graph, GraphRole}
import org.rknown.backend.sql.dao.MetadataRows.{FolderPermission, GraphRow}
import org.rknown.backend.sql.dao.MetadataTables
import org.rknown.backend.sql.postgresql.PgProfile

import scala.concurrent.ExecutionContext

private[postgresql] object PostgresqlGraphListing {

  import PgProfile.api._
  import MetadataTables.folderPermissionJdbcType
  import PostgresqlQueries.{UserContext, graphFromTags}
  import PostgresqlSupport.folderId

  private implicit val dbioExecutionContext: ExecutionContext = ExecutionContext.parasitic

  private type GraphRows = Query[MetadataTables.Graphs, GraphRow, Seq]

  private def workspaceOwner(graph: MetadataTables.Graphs, userId: Rep[Long]): Rep[Boolean] =
    MetadataTables.workspaces
      .filter(row => row.id.? === graph.workspaceId && row.ownerId === userId)
      .exists

  private def workspaceAdmin(graph: MetadataTables.Graphs, userId: Rep[Long]): Rep[Boolean] =
    MetadataTables.workspaceAdmins
      .filter(row => row.workspaceId.? === graph.workspaceId && row.userId === userId)
      .exists

  private def teamMember(teamId: Rep[Long], userId: Rep[Long], userDomain: Rep[String]): Rep[Boolean] =
    MetadataTables.teamMembers.filter(row => row.teamId === teamId && row.userId === userId).exists ||
      MetadataTables.teamDomainMembers.filter(row => row.teamId === teamId && row.domain === userDomain).exists

  private def folderPermission(folderId: Rep[Long], userId: Rep[Long], userDomain: Rep[String],
                               level: FolderPermission): Rep[Boolean] =
    MetadataTables.folderPermissions
      .filter(row => row.folderId === folderId && row.permission === level)
      .filter(row => teamMember(row.teamId, userId, userDomain))
      .exists

  private def graphFolderPermission(graph: MetadataTables.Graphs, userId: Rep[Long], userDomain: Rep[String],
                                    level: FolderPermission): Rep[Boolean] =
    (for {
      relation <- MetadataTables.folderGraphs if relation.graphId === graph.id
      permission <- MetadataTables.folderPermissions
      if permission.folderId === relation.folderId && permission.permission === level &&
        teamMember(permission.teamId, userId, userDomain)
    } yield relation.graphId).exists

  private def visibleRows(rows: GraphRows, userId: Rep[Long], userDomain: Rep[String],
                          allowLinkSharing: Boolean): GraphRows =
    rows.filter { graph =>
      val shared = if (allowLinkSharing) graph.linkSharing else LiteralColumn(false)
      (graph.ownerId === userId) || workspaceOwner(graph, userId) || workspaceAdmin(graph, userId) ||
        MetadataTables.graphViewers.filter(row => row.graphId === graph.id && row.userId === userId).exists ||
        shared || graphFolderPermission(graph, userId, userDomain, FolderPermission.CanRead)
    }

  private def roleQuery(rows: GraphRows, userId: Rep[Long], userDomain: Rep[String]) =
    rows.map { graph =>
      val viewer = MetadataTables.graphViewers.filter(row => row.graphId === graph.id && row.userId === userId)
      (
        graph,
        workspaceOwner(graph, userId),
        workspaceAdmin(graph, userId),
        viewer.exists,
        viewer.filter(_.canEdit).exists,
        graphFolderPermission(graph, userId, userDomain, FolderPermission.CanAdd),
        graphFolderPermission(graph, userId, userDomain, FolderPermission.CanRead)
      )
    }

  private def resolvedRoles(rows: Seq[(GraphRow, Boolean, Boolean, Boolean, Boolean, Boolean, Boolean)],
                            user: UserContext, allowLinkSharing: Boolean): IndexedSeq[(GraphRow, GraphRole, Boolean)] =
    rows.flatMap { case (graph, owner, admin, viewer, editor, canAdd, canRead) =>
      val role =
        if (graph.ownerId == user.id || owner || admin) Some(GraphRole.MetadataEditor)
        else if (editor || canAdd) Some(GraphRole.ContentEditor)
        else if (viewer || (allowLinkSharing && graph.linkSharing) || canRead)
          Some(GraphRole.Viewer)
        else None
      role.map(value => (graph, value, editor))
    }.toIndexedSeq

  private def roleRows(rows: GraphRows, user: UserContext,
                       allowLinkSharing: Boolean): DBIO[IndexedSeq[(GraphRow, GraphRole, Boolean)]] =
    roleQuery(rows, user.id, user.domain).result.map(resolvedRoles(_, user, allowLinkSharing))

  private def tagsQuery(rows: GraphRows) =
    (for {
      graph <- rows
      tag <- MetadataTables.graphTags if tag.graphId === graph.id
    } yield (tag.graphId, tag.tagValue))

  private def tagsMap(rows: Seq[(Long, String)]): Map[Long, Set[String]] =
    rows.groupMap(_._1)(_._2).view.mapValues(_.toSet).toMap

  private def tagsFor(rows: GraphRows): DBIO[Map[Long, Set[String]]] =
    tagsQuery(rows).result.map(tagsMap)

  private def userGraphRows(userId: Rep[Long]): GraphRows = {
    val personalIds = MetadataTables.graphs
      .filter(row => row.ownerId === userId && row.workspaceId.isEmpty).map(_.id)
    val viewedIds = MetadataTables.graphViewers.filter(_.userId === userId).map(_.graphId)
    val candidateIds = personalIds.union(viewedIds)
    for {
      graphId <- candidateIds
      graph <- MetadataTables.graphs if graph.id === graphId
    } yield graph
  }

  private lazy val userGraphRolesCompiled = Compiled((userId: Rep[Long], userDomain: Rep[String]) =>
    roleQuery(userGraphRows(userId), userId, userDomain))
  private lazy val userGraphTagsCompiled = Compiled((userId: Rep[Long]) =>
    tagsQuery(userGraphRows(userId)))

  def forUser(user: UserContext): DBIO[IndexedSeq[Graph.GraphWithRole]] =
    for {
      roles <- userGraphRolesCompiled(user.id, user.domain).result.map(resolvedRoles(_, user, allowLinkSharing = true))
      tags <- userGraphTagsCompiled(user.id).result.map(tagsMap)
    } yield roles.map { case (row, role, _) =>
      Graph.GraphWithRole(graphFromTags(row, tags.getOrElse(row.id.get, Set.empty)), role)
    }

  private def visibleSingleGraphRows(graphId: Rep[Long], userId: Rep[Long],
                                     userDomain: Rep[String]): GraphRows =
    visibleRows(MetadataTables.graphs.filter(_.id === graphId), userId, userDomain, allowLinkSharing = true)

  private lazy val singleGraphRolesCompiled = Compiled((graphId: Rep[Long], userId: Rep[Long],
                                                        userDomain: Rep[String]) =>
    roleQuery(visibleSingleGraphRows(graphId, userId, userDomain), userId, userDomain))
  private lazy val singleGraphTagsCompiled = Compiled((graphId: Rep[Long], userId: Rep[Long],
                                                       userDomain: Rep[String]) =>
    tagsQuery(visibleSingleGraphRows(graphId, userId, userDomain)))

  def forGraph(graphId: Long, user: UserContext): DBIO[Option[Graph.GraphWithRole]] =
    for {
      roles <- singleGraphRolesCompiled(graphId, user.id, user.domain).result
        .map(resolvedRoles(_, user, allowLinkSharing = true))
      tags <- singleGraphTagsCompiled(graphId, user.id, user.domain).result.map(tagsMap)
    } yield roles.headOption.map { case (row, role, _) =>
      Graph.GraphWithRole(graphFromTags(row, tags.getOrElse(row.id.get, Set.empty)), role)
    }

  private def folderGraphRows(folderId: Rep[Long]): GraphRows =
    for {
      relation <- MetadataTables.folderGraphs if relation.folderId === folderId
      graph <- MetadataTables.graphs if graph.id === relation.graphId
    } yield graph

  private def visibleFolderGraphRows(folderId: Rep[Long], userId: Rep[Long],
                                     userDomain: Rep[String]): GraphRows =
    visibleRows(folderGraphRows(folderId), userId, userDomain, allowLinkSharing = true)

  private lazy val folderGraphRolesCompiled = Compiled((folderId: Rep[Long], userId: Rep[Long],
                                                        userDomain: Rep[String]) =>
    roleQuery(visibleFolderGraphRows(folderId, userId, userDomain), userId, userDomain))
  private lazy val folderGraphTagsCompiled = Compiled((folderId: Rep[Long], userId: Rep[Long],
                                                       userDomain: Rep[String]) =>
    tagsQuery(visibleFolderGraphRows(folderId, userId, userDomain)))
  private lazy val allFolderGraphsCompiled = Compiled((folderId: Rep[Long]) => folderGraphRows(folderId))
  private lazy val allFolderGraphTagsCompiled = Compiled((folderId: Rep[Long]) =>
    tagsQuery(folderGraphRows(folderId)))

  def forFolder(folderId: Long, context: Option[UserContext]): DBIO[IndexedSeq[Graph.GraphWithRole]] = {
    val roles: DBIO[IndexedSeq[(GraphRow, GraphRole, Boolean)]] = context match {
      case Some(user) => folderGraphRolesCompiled(folderId, user.id, user.domain).result
        .map(resolvedRoles(_, user, allowLinkSharing = true))
      case None => allFolderGraphsCompiled(folderId).result
        .map(_.map(row => (row, GraphRole.Viewer: GraphRole, false)).toIndexedSeq)
    }
    val tags = context match {
      case Some(user) => folderGraphTagsCompiled(folderId, user.id, user.domain).result.map(tagsMap)
      case None => allFolderGraphTagsCompiled(folderId).result.map(tagsMap)
    }
    for {
      values <- roles
      tagsByGraph <- tags
    } yield values.map { case (row, role, _) =>
      Graph.GraphWithRole(graphFromTags(row, tagsByGraph.getOrElse(row.id.get, Set.empty)), role)
    }
  }

  private def visibleWorkspaceGraphRows(workspaceId: Rep[Long], userId: Rep[Long],
                                        userDomain: Rep[String]): GraphRows =
    visibleRows(MetadataTables.graphs.filter(_.workspaceId === workspaceId.?),
      userId, userDomain, allowLinkSharing = false)

  private def folderAssignments(rows: GraphRows, userId: Rep[Long], userDomain: Rep[String]) =
    for {
      graph <- rows
      relation <- MetadataTables.folderGraphs if relation.graphId === graph.id
      folder <- MetadataTables.folders if folder.id === relation.folderId
    } yield (graph.id, folder.id,
      folderPermission(folder.id, userId, userDomain, FolderPermission.CanRead))

  private lazy val workspaceGraphRolesCompiled = Compiled((workspaceId: Rep[Long], userId: Rep[Long],
                                                           userDomain: Rep[String]) =>
    roleQuery(visibleWorkspaceGraphRows(workspaceId, userId, userDomain), userId, userDomain))
  private lazy val workspaceGraphTagsCompiled = Compiled((workspaceId: Rep[Long], userId: Rep[Long],
                                                          userDomain: Rep[String]) =>
    tagsQuery(visibleWorkspaceGraphRows(workspaceId, userId, userDomain)))
  private lazy val workspaceGraphFoldersCompiled = Compiled((workspaceId: Rep[Long], userId: Rep[Long],
                                                             userDomain: Rep[String]) =>
    folderAssignments(visibleWorkspaceGraphRows(workspaceId, userId, userDomain), userId, userDomain))

  def withWorkspaceFolders(workspaceId: Long, user: UserContext): DBIO[IndexedSeq[Graph.GraphWithFolders]] =
    for {
      values <- workspaceGraphRolesCompiled(workspaceId, user.id, user.domain).result
        .map(resolvedRoles(_, user, allowLinkSharing = false))
      tags <- workspaceGraphTagsCompiled(workspaceId, user.id, user.domain).result.map(tagsMap)
      folderRows <- workspaceGraphFoldersCompiled(workspaceId, user.id, user.domain).result
    } yield materializeWithFolders(values, tags, folderRows, Some(user))

  def withFolders(rows: GraphRows, context: Option[UserContext],
                  allowLinkSharing: Boolean = false): DBIO[IndexedSeq[Graph.GraphWithFolders]] = {
    val selected = context.fold(rows)(user => visibleRows(rows, user.id, user.domain, allowLinkSharing))
    val access: DBIO[IndexedSeq[(GraphRow, GraphRole, Boolean)]] = context match {
      case Some(user) => roleRows(selected, user, allowLinkSharing)
      case None => rows.result.map(_.map(row => (row, GraphRole.Viewer: GraphRole, false)).toIndexedSeq)
    }
    val assignments: DBIO[Seq[(Long, Long, Boolean)]] = context match {
      case Some(user) =>
        folderAssignments(selected, user.id, user.domain).result
      case None =>
        (for {
          graph <- rows
          relation <- MetadataTables.folderGraphs if relation.graphId === graph.id
        } yield (graph.id, relation.folderId)).result
          .map(_.map { case (graphId, assignedFolderId) => (graphId, assignedFolderId, true) })
    }
    for {
      values <- access
      tags <- tagsFor(selected)
      folderRows <- assignments
    } yield materializeWithFolders(values, tags, folderRows, context)
  }

  private def materializeWithFolders(values: IndexedSeq[(GraphRow, GraphRole, Boolean)],
                                     tags: Map[Long, Set[String]],
                                     folderRows: Seq[(Long, Long, Boolean)],
                                     context: Option[UserContext]): IndexedSeq[Graph.GraphWithFolders] = {
    val foldersByGraph = folderRows.groupMap(_._1)(entry => entry._2 -> entry._3)
    values.map { case (row, role, directEditor) =>
      val allFoldersVisible = context.isEmpty || role == GraphRole.MetadataEditor || directEditor
      val folders = foldersByGraph.getOrElse(row.id.get, Seq.empty).iterator.collect {
        case (id, allowed) if allFoldersVisible || allowed => folderId(id)
      }.toIndexedSeq.distinct
      Graph.GraphWithFolders(
        Graph.GraphWithRole(graphFromTags(row, tags.getOrElse(row.id.get, Set.empty)), role),
        folders
      )
    }
  }
}
