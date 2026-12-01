package org.rknown.backend.sql.dao

import org.rknown.backend.sql.postgresql.PgProfile

object MetadataInsertions {

  import MetadataRows._
  import PgProfile.api._

  val users = MetadataTables.users returning MetadataTables.users.map(_.id) into
    ((row, id) => row.copy(id = Some(id)))

  val workspaces = MetadataTables.workspaces returning MetadataTables.workspaces.map(_.id) into
    ((row, id) => row.copy(id = Some(id)))

  val teams = MetadataTables.teams returning MetadataTables.teams.map(_.id) into
    ((row, id) => row.copy(id = Some(id)))

  val folders = MetadataTables.folders returning MetadataTables.folders.map(_.id) into
    ((row, id) => row.copy(id = Some(id)))

  val graphs = MetadataTables.graphs returning MetadataTables.graphs.map(_.id) into
    ((row, id) => row.copy(id = Some(id)))

}
