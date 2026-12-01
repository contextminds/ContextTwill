package org.rknown.backend.sql.dao

import org.rknown.backend.sql.postgresql.PgProfile
import slick.jdbc.JdbcType
import slick.lifted.ProvenShape

object MetadataTables {

  import MetadataRows._
  import PgProfile.api._

  private val CoreSchema = "core"
  private val ApiSchema = "api"

  implicit val folderPermissionJdbcType: JdbcType[FolderPermission] =
    PgProfile.createEnumJdbcType[FolderPermission](
      s"$CoreSchema.folder_perm",
      _.sqlValue,
      FolderPermission.fromSql,
      quoteName = false
    )

  class Users(tag: Tag) extends Table[UserRow](tag, Some(CoreSchema), "user") {
    def id = column[Long]("id", O.PrimaryKey, O.AutoInc)

    def email = column[String]("email")

    def nick = column[Option[String]]("nick")

    def locale = column[Option[String]]("locale")

    def password = column[Option[String]]("password")

    def firstLoginCode = column[Option[String]]("first_login_code")

    def subscription = column[Option[String]]("subscription")

    def createdAt = column[Option[java.time.Instant]]("created_at")

    def * : ProvenShape[UserRow] =
      (id.?, email, nick, locale, password, firstLoginCode, subscription, createdAt) <> (UserRow.tupled, UserRow.unapply)
  }

  val users: TableQuery[Users] = TableQuery(tag => new Users(tag))

  class Workspaces(tag: Tag) extends Table[WorkspaceRow](tag, Some(CoreSchema), "workspace") {
    def id = column[Long]("id", O.PrimaryKey, O.AutoInc)

    def name = column[String]("name")

    def ownerId = column[Long]("owner_id")

    def lang = column[Option[String]]("lang")

    def * : ProvenShape[WorkspaceRow] = (id.?, name, ownerId, lang) <> (WorkspaceRow.tupled, WorkspaceRow.unapply)

  }

  val workspaces: TableQuery[Workspaces] = TableQuery(tag => new Workspaces(tag))

  class WorkspaceAdmins(tag: Tag) extends Table[WorkspaceAdminRow](tag, Some(CoreSchema), "workspace_admin") {
    def workspaceId = column[Long]("workspace_id")

    def userId = column[Long]("user_id")

    def pk = primaryKey("workspace_admin_pk", (workspaceId, userId))

    def * : ProvenShape[WorkspaceAdminRow] = (workspaceId, userId) <> (WorkspaceAdminRow.tupled, WorkspaceAdminRow.unapply)

  }

  val workspaceAdmins: TableQuery[WorkspaceAdmins] = TableQuery(tag => new WorkspaceAdmins(tag))

  class Teams(tag: Tag) extends Table[TeamRow](tag, Some(CoreSchema), "team") {
    def id = column[Long]("id", O.PrimaryKey, O.AutoInc)

    def name = column[String]("name")

    def workspaceId = column[Long]("workspace_id")

    def isPrimary = column[Boolean]("is_primary")

    def * : ProvenShape[TeamRow] = (id.?, name, workspaceId, isPrimary) <> (TeamRow.tupled, TeamRow.unapply)

  }

  val teams: TableQuery[Teams] = TableQuery(tag => new Teams(tag))

  class TeamMembers(tag: Tag) extends Table[TeamMemberRow](tag, Some(CoreSchema), "team_member") {
    def teamId = column[Long]("team_id")

    def userId = column[Long]("user_id")

    def isEditor = column[Boolean]("is_editor")

    def pk = primaryKey("team_member_pk", (teamId, userId))

    def * : ProvenShape[TeamMemberRow] = (teamId, userId, isEditor) <> (TeamMemberRow.tupled, TeamMemberRow.unapply)

  }

  val teamMembers: TableQuery[TeamMembers] = TableQuery(tag => new TeamMembers(tag))

  class TeamDomainMembers(tag: Tag) extends Table[TeamDomainMemberRow](tag, Some(CoreSchema), "team_domain_member") {
    def teamId = column[Long]("team_id")

    def domain = column[String]("domain")

    def pk = primaryKey("team_domain_member_pk", (teamId, domain))

    def * : ProvenShape[TeamDomainMemberRow] = (teamId, domain) <> (TeamDomainMemberRow.tupled, TeamDomainMemberRow.unapply)

  }

  val teamDomainMembers: TableQuery[TeamDomainMembers] = TableQuery(tag => new TeamDomainMembers(tag))

  class Folders(tag: Tag) extends Table[FolderRow](tag, Some(CoreSchema), "folder") {
    def id = column[Long]("id", O.PrimaryKey, O.AutoInc)

    def name = column[String]("name")

    def workspaceId = column[Long]("workspace_id")

    def parentId = column[Option[Long]]("parent_id")

    def * : ProvenShape[FolderRow] = (id.?, name, workspaceId, parentId) <> (FolderRow.tupled, FolderRow.unapply)

  }

  val folders: TableQuery[Folders] = TableQuery(tag => new Folders(tag))

  class FolderPermissions(tag: Tag) extends Table[FolderPermissionRow](tag, Some(CoreSchema), "folder_permission") {
    def folderId = column[Long]("folder_id")

    def teamId = column[Long]("team_id")

    def permission = column[FolderPermission]("permission")

    def pk = primaryKey("folder_permission_pk", (folderId, teamId, permission))

    def * : ProvenShape[FolderPermissionRow] =
      (folderId, teamId, permission) <> (FolderPermissionRow.tupled, FolderPermissionRow.unapply)

  }

  val folderPermissions: TableQuery[FolderPermissions] = TableQuery(tag => new FolderPermissions(tag))

  class Graphs(tag: Tag) extends Table[GraphRow](tag, Some(CoreSchema), "graph") {
    def id = column[Long]("id", O.PrimaryKey, O.AutoInc)

    def name = column[String]("name")

    def ownerId = column[Long]("owner_id")

    def workspaceId = column[Option[Long]]("workspace_id")

    def linkSharing = column[Boolean]("link_sharing")

    def comment = column[String]("comment")

    def lastModified = column[java.time.Instant]("last_modified")

    def createdAt = column[java.time.Instant]("created_at")

    def * : ProvenShape[GraphRow] =
      (id.?, name, ownerId, workspaceId, linkSharing, comment, lastModified, createdAt) <> (GraphRow.tupled, GraphRow.unapply)

  }

  val graphs: TableQuery[Graphs] = TableQuery(tag => new Graphs(tag))

  class GraphTags(tag: Tag) extends Table[GraphTagRow](tag, Some(CoreSchema), "graph_tag") {
    def graphId = column[Long]("graph_id")

    def tagValue = column[String]("tag")

    def pk = primaryKey("graph_tag_pk", (graphId, tagValue))

    def * : ProvenShape[GraphTagRow] = (graphId, tagValue) <> (GraphTagRow.tupled, GraphTagRow.unapply)

  }

  val graphTags: TableQuery[GraphTags] = TableQuery(tag => new GraphTags(tag))

  class GraphViewers(tag: Tag) extends Table[GraphViewerRow](tag, Some(CoreSchema), "graph_viewer") {
    def graphId = column[Long]("graph_id")

    def userId = column[Long]("user_id")

    def canEdit = column[Boolean]("can_edit")

    def pk = primaryKey("graph_viewer_pk", (graphId, userId))

    def * : ProvenShape[GraphViewerRow] = (graphId, userId, canEdit) <> (GraphViewerRow.tupled, GraphViewerRow.unapply)

  }

  val graphViewers: TableQuery[GraphViewers] = TableQuery(tag => new GraphViewers(tag))

  class FolderGraphs(tag: Tag) extends Table[FolderGraphRow](tag, Some(CoreSchema), "folder_graph") {
    def folderId = column[Long]("folder_id")

    def graphId = column[Long]("graph_id")

    def pk = primaryKey("folder_graph_pk", (folderId, graphId))

    def * : ProvenShape[FolderGraphRow] = (folderId, graphId) <> (FolderGraphRow.tupled, FolderGraphRow.unapply)

  }

  val folderGraphs: TableQuery[FolderGraphs] = TableQuery(tag => new FolderGraphs(tag))

  class GraphChatSessions(tag: Tag) extends Table[GraphChatSessionRow](tag, Some(CoreSchema), "graph_chat_session") {
    def id = column[java.util.UUID]("id", O.PrimaryKey)

    def graphId = column[Long]("id_map")

    def editedAt = column[java.time.Instant]("edited_at")

    def createdAt = column[java.time.Instant]("created_at")

    def qaIds = column[List[Short]]("qa_ids")

    def summary = column[Array[Byte]]("summary")

    def * : ProvenShape[GraphChatSessionRow] =
      (id, graphId, editedAt, createdAt, qaIds, summary) <> (GraphChatSessionRow.tupled, GraphChatSessionRow.unapply)

  }

  val graphChatSessions: TableQuery[GraphChatSessions] = TableQuery(tag => new GraphChatSessions(tag))

  class GraphChatAttachments(tag: Tag) extends Table[GraphChatAttachmentRow](tag, Some(CoreSchema), "graph_chat_attachment") {
    def sessionId = column[java.util.UUID]("session_id")

    def realName = column[String]("real_name")

    def originalName = column[String]("original_name")

    def pk = primaryKey("graph_chat_attachment_pk", (sessionId, realName))

    def * : ProvenShape[GraphChatAttachmentRow] =
      (sessionId, realName, originalName) <> (GraphChatAttachmentRow.tupled, GraphChatAttachmentRow.unapply)

  }

  val graphChatAttachments: TableQuery[GraphChatAttachments] = TableQuery(tag => new GraphChatAttachments(tag))

  class Revisions(tag: Tag) extends Table[RevisionRow](tag, Some(ApiSchema), "revisions") {
    def id = column[String]("id", O.PrimaryKey)

    def revision = column[Long]("revision")

    def * : ProvenShape[RevisionRow] = (id, revision) <> (RevisionRow.tupled, RevisionRow.unapply)
  }

  val revisions: TableQuery[Revisions] = TableQuery(tag => new Revisions(tag))

  class UserLoginSessions(tag: Tag) extends Table[UserLoginSessionRow](tag, Some(ApiSchema), "user_login_sessions") {
    def accessToken = column[String]("access_token", O.PrimaryKey)

    def createdAt = column[java.time.Instant]("created_at")

    def duration = column[java.time.Duration]("duration")

    def userId = column[Long]("user_id")

    def * : ProvenShape[UserLoginSessionRow] =
      (accessToken, createdAt, duration, userId) <> (UserLoginSessionRow.tupled, UserLoginSessionRow.unapply)

  }

  val userLoginSessions: TableQuery[UserLoginSessions] = TableQuery(tag => new UserLoginSessions(tag))
}
