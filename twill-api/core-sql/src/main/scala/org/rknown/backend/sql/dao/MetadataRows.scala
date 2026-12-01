package org.rknown.backend.sql.dao

import java.time.Instant
import java.util.{Locale, UUID}

object MetadataRows {

  sealed abstract class FolderPermission(val sqlValue: String)

  object FolderPermission {
    case object CanRead extends FolderPermission("CAN_READ")

    case object CanAdd extends FolderPermission("CAN_ADD")

    case object CanRemove extends FolderPermission("CAN_REMOVE")

    val values: Vector[FolderPermission] = Vector(CanRead, CanAdd, CanRemove)

    def fromSql(value: String): FolderPermission =
      values.find(_.sqlValue == value).getOrElse(throw new IllegalArgumentException(s"Unsupported folder permission: $value"))
  }

  object MetadataValues {
    val FirstLoginCodeLength: Int = 32

    def newFirstLoginCode(): String = UUID.randomUUID().toString.replace("-", "")
  }

  final case class UserRow(id: Option[Long],
                           email: String,
                           nick: Option[String],
                           locale: Option[String],
                           password: Option[String],
                           firstLoginCode: Option[String],
                           subscription: Option[String],
                           createdAt: Option[Instant]) {
    require(firstLoginCode.forall(_.length == MetadataValues.FirstLoginCodeLength),
      s"First login code must contain exactly ${MetadataValues.FirstLoginCodeLength} characters.")
  }

  final case class WorkspaceRow(id: Option[Long], name: String, ownerId: Long, lang: Option[String])

  final case class WorkspaceAdminRow(workspaceId: Long, userId: Long)

  final case class TeamRow(id: Option[Long], name: String, workspaceId: Long, isPrimary: Boolean)

  final case class TeamMemberRow(teamId: Long, userId: Long, isEditor: Boolean)

  final case class TeamDomainMemberRow(teamId: Long, domain: String) {
    require(domain.nonEmpty, "Team domain must not be empty.")
    require(domain == domain.toLowerCase(Locale.ROOT), "Team domain must be lowercase.")
    require(!domain.startsWith("*@") && !domain.contains("@"), "Team domain must not contain an email wildcard or address.")
  }

  final case class FolderRow(id: Option[Long], name: String, workspaceId: Long, parentId: Option[Long])

  final case class FolderPermissionRow(folderId: Long, teamId: Long, permission: FolderPermission)

  final case class GraphRow(id: Option[Long],
                            name: String,
                            ownerId: Long,
                            workspaceId: Option[Long],
                            linkSharing: Boolean,
                            comment: String,
                            lastModified: Instant,
                            createdAt: Instant)

  final case class GraphTagRow(graphId: Long, tag: String)

  final case class GraphViewerRow(graphId: Long, userId: Long, canEdit: Boolean)

  final case class FolderGraphRow(folderId: Long, graphId: Long)

  final case class GraphChatSessionRow(id: UUID,
                                       graphId: Long,
                                       editedAt: Instant,
                                       createdAt: Instant,
                                       qaIds: List[Short],
                                       summary: Array[Byte])

  final case class GraphChatAttachmentRow(sessionId: UUID, realName: String, originalName: String)

  final case class RevisionRow(id: String, revision: Long)

  final case class UserLoginSessionRow(accessToken: String,
                                       createdAt: Instant,
                                       duration: java.time.Duration,
                                       userId: Long)

}
