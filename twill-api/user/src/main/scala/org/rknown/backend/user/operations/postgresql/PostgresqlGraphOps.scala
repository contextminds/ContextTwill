package org.rknown.backend.user.operations.postgresql

import org.rknown.backend.core.models._
import org.rknown.backend.core.util.FutureOps.NoData
import org.rknown.backend.sql.dao.MetadataRows.{FolderPermission, GraphTagRow, UserRow}
import org.rknown.backend.sql.dao.MetadataTables
import org.rknown.backend.sql.postgresql.{PgDatabase, PgProfile}
import org.rknown.backend.user.operations.GraphOps

import scala.concurrent.{ExecutionContext, Future}

final class PostgresqlGraphOps(graph: Graph, database: PgDatabase)(implicit ec: ExecutionContext) extends GraphOps {

  import PgProfile.api._
  import MetadataTables.folderPermissionJdbcType
  import PostgresqlQueries._
  import PostgresqlSupport._

  private lazy val persistedGraphId = requiredId(graph.id, "graph")

  override def getViewers: Future[IndexedSeq[GraphViewer]] =
    database.run((for {
      relation <- MetadataTables.graphViewers if relation.graphId === persistedGraphId
      user <- MetadataTables.users if user.id === relation.userId
    } yield (user.email, relation.canEdit)).result.map(_.map { case (email, canEdit) =>
      GraphViewer(Email(email), if (canEdit) GraphViewer.Editor else GraphViewer.Viewer)
    }.toIndexedSeq))

  override def update(name: Option[String],
                      isPrivate: Option[Boolean],
                      linkSharing: Option[Boolean],
                      newLinkSharingId: Boolean,
                      viewers: Option[IndexedSeq[GraphViewer]],
                      comment: Option[String],
                      tags: Option[Set[String]],
                      invitationCodes: Map[Email, String]): Future[IndexedSeq[GraphViewer.Resolved]] = {
    if (newLinkSharingId) {
      unsupported("Persistent graph link-sharing ID rotation")
    } else if (isPrivate.contains(false)) {
      validation("InvalidGraphPrivacy", "PostgreSQL metadata supports private graphs only.")
    } else if (viewers.exists(_.exists(_.email.isWildcard))) {
      validation("WildcardGraphViewer", "Wildcard graph viewers are not supported.")
    } else {
      val action = for {
        updated <- sqlu"""update core.graph
          set name = coalesce($name::text, name),
              link_sharing = coalesce($linkSharing::boolean, link_sharing),
              comment = coalesce($comment::text, comment),
              last_modified = clock_timestamp()
          where id = $persistedGraphId"""
        _ <- if (updated == 0) validationDbio[Unit]("ItemNotFound", "The graph was not found.")
        else DBIO.successful(())
        resolvedViewers <- viewers match {
          case Some(values) => replaceViewers(values, invitationCodes)
          case None => DBIO.successful(IndexedSeq.empty[GraphViewer.Resolved])
        }
        _ <- tags match {
          case Some(values) => for {
            _ <- MetadataTables.graphTags.filter(_.graphId === persistedGraphId).delete
            normalizedTags = values.iterator.map(_.replace('|', ';')).toSet
            _ <- MetadataTables.graphTags ++= normalizedTags.iterator
              .map(GraphTagRow(persistedGraphId, _)).toSeq
          } yield ()
          case None => DBIO.successful(())
        }
      } yield resolvedViewers
      database.run(action.transactionally)
    }
  }

  override def delete(): Future[NoData] =
    database.run(MetadataTables.graphs.filter(_.id === persistedGraphId).delete.map(_ => NoData).transactionally)

  override def transferOwnership(user: User): Future[NoData] = {
    val userId = requiredId(user.id, "user")
    database.run(MetadataTables.graphs.filter(_.id === persistedGraphId).map(_.ownerId).update(userId).map(_ => NoData))
  }

  override def getFolders(user: Option[User]): Future[IndexedSeq[Folder]] = {
    val rows = (for {
      relation <- MetadataTables.folderGraphs if relation.graphId === persistedGraphId
      folder <- MetadataTables.folders if folder.id === relation.folderId
    } yield folder)
    val action = user match {
      case None => rows.result.map(_.map(materializeFolder).toIndexedSeq)
      case Some(value) => userContext(value).flatMap {
        case None => DBIO.successful(IndexedSeq.empty)
        case Some(context) => rows.filter { folder =>
          MetadataTables.workspaces
            .filter(workspace => workspace.id === folder.workspaceId && workspace.ownerId === context.id).exists ||
            MetadataTables.workspaceAdmins
              .filter(admin => admin.workspaceId === folder.workspaceId && admin.userId === context.id).exists ||
            MetadataTables.folderPermissions.filter(permission =>
              permission.folderId === folder.id &&
                permission.permission === (FolderPermission.CanRead: FolderPermission) && (
                MetadataTables.teamMembers
                  .filter(member => member.teamId === permission.teamId && member.userId === context.id).exists ||
                MetadataTables.teamDomainMembers
                  .filter(member => member.teamId === permission.teamId && member.domain === context.domain).exists
              )
            ).exists
        }.result.map(_.map(materializeFolder).toIndexedSeq)
      }
    }
    database.run(action)
  }

  override def getFoldersCount: Future[Int] =
    database.run(MetadataTables.folderGraphs.filter(_.graphId === persistedGraphId).length.result)

  private def replaceViewers(viewers: IndexedSeq[GraphViewer],
                             invitationCodes: Map[Email, String]): DBIO[IndexedSeq[GraphViewer.Resolved]] = {
    val canonical = viewers.groupBy(_.email).valuesIterator.map { entries =>
      if (entries.exists(_.role == GraphViewer.Editor)) GraphViewer(entries.head.email, GraphViewer.Editor)
      else entries.head
    }.toIndexedSeq
    canonical.foreach(viewer => validateFirstLoginCode(invitationCodes.get(viewer.email)))
    val emails = canonical.map(_.email.email)
    val codes = canonical.map(viewer => invitationCodes.getOrElse(viewer.email, ""))
    val insertedUsers = if (codes.forall(_.isEmpty)) DBIO.successful(Set.empty[String])
    else sql"""insert into core."user" (email, locale, first_login_code, created_at)
      select input.email, ${Locale.default[Locale.Localization].code}, input.code, clock_timestamp()
      from unnest($emails::text[], $codes::text[]) as input(email, code)
      where input.code <> ''
        and not exists (select 1 from core."user" existing where existing.email = input.email)
      on conflict (email) do nothing
      returning email""".as[String].map(_.toSet)

    for {
      inserted <- insertedUsers
      users <- if (emails.isEmpty) DBIO.successful(Seq.empty[UserRow])
      else MetadataTables.users.filter(_.email.inSet(emails.toSet)).result
      byEmail = users.iterator.map(row => row.email -> row).toMap
      _ <- if (canonical.exists(viewer => !byEmail.contains(viewer.email.email) && !invitationCodes.contains(viewer.email)))
        validationDbio[Unit]("MissingInvitationCode", "A first-login code is required when a graph viewer user is created.")
      else if (emails.exists(email => !byEmail.contains(email)))
        DBIO.failed(new IllegalStateException("An inserted or concurrently created graph viewer user could not be loaded."))
      else DBIO.successful(())
      resolved = canonical.map { viewer =>
        GraphViewer.Resolved(
          toUser(byEmail(viewer.email.email)),
          viewer.role,
          exists = !inserted(viewer.email.email),
          newlyCreated = inserted(viewer.email.email)
        )
      }
      _ <- MetadataTables.graphViewers.filter(_.graphId === persistedGraphId).delete
      _ <- if (resolved.isEmpty) DBIO.successful(0)
      else {
        val userIds = resolved.map(viewer => requiredId(viewer.user.id, "graph viewer user")).toSeq
        val canEdit = resolved.map(_.role == GraphViewer.Editor).toSeq
        sqlu"""insert into core.graph_viewer (graph_id, user_id, can_edit)
          select $persistedGraphId, input.user_id, input.can_edit
          from unnest($userIds::bigint[], $canEdit::boolean[]) as input(user_id, can_edit)"""
      }
    } yield resolved
  }
}

object PostgresqlGraphOps {

  final class Factory extends GraphOps.Factory {
    override def getMaxId: Future[Long] = PostgresqlSupport.unsupported("Application-generated graph IDs")
  }
}
