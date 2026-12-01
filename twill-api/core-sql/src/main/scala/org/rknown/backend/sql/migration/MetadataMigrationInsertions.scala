package org.rknown.backend.sql.migration

import org.rknown.backend.sql.dao.MetadataRows._
import org.rknown.backend.sql.dao.MetadataTables
import org.rknown.backend.sql.postgresql.PgProfile

object MetadataMigrationInsertions {

  import PgProfile.api._

  def users(rows: Seq[UserRow]) = {
    require(rows.forall(_.id.isDefined), "Explicit user IDs are required.")
    MetadataTables.users.forceInsertAll(rows)
  }

  def workspaces(rows: Seq[WorkspaceRow]) = {
    require(rows.forall(_.id.isDefined), "Explicit workspace IDs are required.")
    MetadataTables.workspaces.forceInsertAll(rows)
  }

  def teams(rows: Seq[TeamRow]) = {
    require(rows.forall(_.id.isDefined), "Explicit team IDs are required.")
    MetadataTables.teams.forceInsertAll(rows)
  }

  def folders(rows: Seq[FolderRow]) = {
    require(rows.forall(_.id.isDefined), "Explicit folder IDs are required.")
    MetadataTables.folders.forceInsertAll(rows)
  }

  def graphs(rows: Seq[GraphRow]) = {
    require(rows.forall(_.id.isDefined), "Explicit graph IDs are required.")
    MetadataTables.graphs.forceInsertAll(rows)
  }
}
