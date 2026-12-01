package org.rknown.backend.user.operations.postgresql

import org.rknown.backend.core.models._
import org.rknown.backend.sql.dao.MetadataRows.GraphRow
import org.rknown.backend.sql.postgresql.PgProfile
import org.rknown.backend.user.utils.Translations

import java.sql.{Connection, Types}

private[postgresql] object PostgresqlGraphCopy {

  import PgProfile.api._
  import PostgresqlQueries.graphFromTags
  import PostgresqlSupport._

  def copy(user: User, userId: Long, ids: Set[Long],
           target: Option[Either[Workspace, Folder]]): DBIO[IndexedSeq[(Id, Graph)]] = {
    val (workspaceId, folderId) = target match {
      case None => None -> None
      case Some(Left(workspace)) => Some(requiredId(workspace.id, "workspace")) -> None
      case Some(Right(folder)) =>
        Some(requiredId(folder.workspace, "workspace")) -> Some(requiredId(folder.id, "folder"))
    }
    val suffix = Translations.copy.translate(user.locale.getOrElse(Locale.Localization.defaultLocale))
    SimpleDBIO { ctx =>
      val rows = insertGraphs(ctx.connection, ids, userId, domain(user.email), workspaceId, folderId, suffix)
      val tags = if (rows.isEmpty) Map.empty[Long, Set[String]] else insertTags(ctx.connection, rows)
      folderId.foreach(id => if (rows.nonEmpty) insertFolderLinks(ctx.connection, id, rows))
      rows.map { case (sourceId, row) =>
        graphId(sourceId) -> graphFromTags(row, tags.getOrElse(row.id.get, Set.empty))
      }
    }
  }

  private def insertGraphs(connection: Connection, ids: Set[Long], userId: Long, userDomain: String,
                           workspaceId: Option[Long], folderId: Option[Long], suffix: String)
  : IndexedSeq[(Long, GraphRow)] = {
    val (existingNamesQuery, targetId) = folderId match {
      case Some(id) =>
        ("select distinct g.name from core.folder_graph fg " +
          "join core.graph g on g.id = fg.graph_id where fg.folder_id = ?", id)
      case None => workspaceId match {
        case Some(id) => ("select distinct name from core.graph where workspace_id = ?", id)
        case None => ("select distinct name from core.graph where owner_id = ? and workspace_id is null", userId)
      }
    }
    val sql = s"""
      with request_user as (select ?::bigint as user_id, ?::text as domain),
      existing_names as materialized ($existingNamesQuery),
      sources as materialized (
        select g.id as source_id,
               nextval(pg_get_serial_sequence('core.graph', 'id')::regclass) as copy_id,
               case when names.name is null then g.name else g.name || ' ' || ? end as copy_name,
               g.comment
        from core.graph g
        cross join request_user u
        left join existing_names names on names.name = g.name
        where g.id = any (?::bigint[])
          and (g.owner_id = u.user_id
            or exists (select 1 from core.workspace w
                       where w.id = g.workspace_id and w.owner_id = u.user_id)
            or exists (select 1 from core.workspace_admin a
                       where a.workspace_id = g.workspace_id and a.user_id = u.user_id)
            or exists (select 1 from core.graph_viewer v
                       where v.graph_id = g.id and v.user_id = u.user_id)
            or g.link_sharing
            or exists (
              select 1 from core.folder_graph fg
              join core.folder_permission p on p.folder_id = fg.folder_id
              where fg.graph_id = g.id and p.permission = 'CAN_READ'::core.folder_perm
                and (exists (select 1 from core.team_member m
                             where m.team_id = p.team_id and m.user_id = u.user_id)
                     or exists (select 1 from core.team_domain_member m
                                where m.team_id = p.team_id and m.domain = u.domain))
            )
          )
      ),
      inserted as (
        insert into core.graph
          (id, name, owner_id, workspace_id, link_sharing, comment, last_modified, created_at)
        select s.copy_id, s.copy_name, u.user_id, ?::bigint, false, s.comment,
               current_timestamp, current_timestamp
        from sources s cross join request_user u
        returning id, name, owner_id, workspace_id, link_sharing, comment, last_modified, created_at
      )
      select s.source_id, i.id, i.name, i.owner_id, i.workspace_id, i.link_sharing,
             i.comment, i.last_modified, i.created_at
      from inserted i join sources s on s.copy_id = i.id
      order by s.source_id
      """
    val statement = connection.prepareStatement(sql)
    val sourceIds = connection.createArrayOf("bigint", ids.iterator.map(java.lang.Long.valueOf).toArray[AnyRef])
    try {
      statement.setLong(1, userId)
      statement.setString(2, userDomain)
      statement.setLong(3, targetId)
      statement.setString(4, suffix)
      statement.setArray(5, sourceIds)
      workspaceId match {
        case Some(id) => statement.setLong(6, id)
        case None => statement.setNull(6, Types.BIGINT)
      }
      val result = statement.executeQuery()
      try {
        val rows = IndexedSeq.newBuilder[(Long, GraphRow)]
        while (result.next()) {
          val workspace = result.getLong(5)
          val copiedWorkspaceId = if (result.wasNull()) None else Some(workspace)
          rows += result.getLong(1) -> GraphRow(
            id = Some(result.getLong(2)),
            name = result.getString(3),
            ownerId = result.getLong(4),
            workspaceId = copiedWorkspaceId,
            linkSharing = result.getBoolean(6),
            comment = result.getString(7),
            lastModified = result.getTimestamp(8).toInstant,
            createdAt = result.getTimestamp(9).toInstant
          )
        }
        rows.result()
      } finally result.close()
    } finally {
      sourceIds.free()
      statement.close()
    }
  }

  private def insertTags(connection: Connection, rows: IndexedSeq[(Long, GraphRow)]): Map[Long, Set[String]] = {
    val statement = connection.prepareStatement("""
      insert into core.graph_tag (graph_id, tag)
      select mapping.copy_id, tag.tag
      from unnest(?::bigint[], ?::bigint[]) as mapping(source_id, copy_id)
      join core.graph_tag tag on tag.graph_id = mapping.source_id
      returning graph_id, tag
      """)
    val sourceIds = connection.createArrayOf("bigint", rows.iterator.map(x => java.lang.Long.valueOf(x._1)).toArray[AnyRef])
    val copyIds = connection.createArrayOf("bigint", rows.iterator.map(x => java.lang.Long.valueOf(x._2.id.get)).toArray[AnyRef])
    try {
      statement.setArray(1, sourceIds)
      statement.setArray(2, copyIds)
      val result = statement.executeQuery()
      try {
        val tags = IndexedSeq.newBuilder[(Long, String)]
        while (result.next()) tags += result.getLong(1) -> result.getString(2)
        tags.result().groupMap(_._1)(_._2).view.mapValues(_.toSet).toMap
      } finally result.close()
    } finally {
      sourceIds.free()
      copyIds.free()
      statement.close()
    }
  }

  private def insertFolderLinks(connection: Connection, folderId: Long,
                                rows: IndexedSeq[(Long, GraphRow)]): Unit = {
    val statement = connection.prepareStatement("""
      insert into core.folder_graph (folder_id, graph_id)
      select ?, copy_id from unnest(?::bigint[]) as copies(copy_id)
      """)
    val copyIds = connection.createArrayOf("bigint", rows.iterator.map(x => java.lang.Long.valueOf(x._2.id.get)).toArray[AnyRef])
    try {
      statement.setLong(1, folderId)
      statement.setArray(2, copyIds)
      statement.executeUpdate()
    } finally {
      copyIds.free()
      statement.close()
    }
  }
}
