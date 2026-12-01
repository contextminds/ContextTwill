package org.rknown.backend.sql.dao

import org.rknown.backend.sql.dao.MetadataRows._
import org.rknown.backend.sql.postgresql.PgProfile

import java.time.Instant
import java.util.UUID

object MetadataApiDao {

  import PgProfile.api._

  private def revisionsById(id: Rep[String]) = MetadataTables.revisions.filter(_.id === id)
  private def sessionsByGraph(graphId: Rep[Long]) = MetadataTables.graphChatSessions.filter(_.graphId === graphId)
  private def sortedSessions(graphId: Rep[Long]) = sessionsByGraph(graphId).sortBy(_.editedAt.desc)

  private val revisionValue = Compiled((id: Rep[String]) => revisionsById(id).map(_.revision))
  private val revisionRow = Compiled(revisionsById _)
  private val sessionByGraphAndId = Compiled((graphId: Rep[Long], id: Rep[UUID]) =>
    sessionsByGraph(graphId).filter(_.id === id))
  private val sessionById = Compiled((id: Rep[UUID]) => MetadataTables.graphChatSessions.filter(_.id === id))
  private val sessionsForGraph = Compiled(sessionsByGraph _)
  private val allSessions = Compiled(sortedSessions _)
  private val limitedSessions = Compiled((graphId: Rep[Long], limit: ConstColumn[Long]) =>
    sortedSessions(graphId).take(limit))
  private val attachmentByKey = Compiled((sessionId: Rep[UUID], realName: Rep[String]) =>
    MetadataTables.graphChatAttachments.filter(row =>
      row.sessionId === sessionId && row.realName === realName))
  private val attachmentsForSession = Compiled((sessionId: Rep[UUID]) =>
    MetadataTables.graphChatAttachments.filter(_.sessionId === sessionId))
  private val loginSessionByToken = Compiled((token: Rep[String]) =>
    MetadataTables.userLoginSessions.filter(_.accessToken === token))
  private val loginSessionsByUser = Compiled((userId: Rep[Long]) =>
    MetadataTables.userLoginSessions.filter(_.userId === userId))

  def getRevision(id: String) = revisionValue(id).result.headOption

  def deleteRevision(id: String) = revisionRow(id).delete

  def putRevision(row: RevisionRow) = MetadataTables.revisions.insertOrUpdate(row)

  def getGraphChatSessions(graphId: Long, limit: Int) =
    if (limit > 0) limitedSessions(graphId, limit).result
    else allSessions(graphId).result

  def getGraphChatSession(graphId: Long, id: UUID) =
    sessionByGraphAndId(graphId, id).result.headOption

  def putGraphChatSession(row: GraphChatSessionRow) =
    MetadataTables.graphChatSessions.insertOrUpdate(row)

  def deleteGraphChatSession(id: UUID) = sessionById(id).delete

  def deleteGraphChatSessions(graphId: Long) = sessionsForGraph(graphId).delete

  def addGraphChatAttachments(rows: Seq[GraphChatAttachmentRow]) =
    MetadataTables.graphChatAttachments.insertAll(rows)

  def removeGraphChatAttachment(sessionId: UUID, realName: String) =
    attachmentByKey(sessionId, realName).delete

  def getGraphChatAttachments(sessionId: UUID) = attachmentsForSession(sessionId).result

  def getAccessToken(token: String) = loginSessionByToken(token).result.headOption

  def deleteAccessToken(token: String) = loginSessionByToken(token).delete

  def getAccessTokens(userId: Long) = loginSessionsByUser(userId).result

  def replaceAccessTokens(userId: Long, rows: Seq[UserLoginSessionRow]) =
    DBIO.seq(loginSessionsByUser(userId).delete, MetadataTables.userLoginSessions.insertAll(rows)).transactionally

  def deleteExpiredAccessTokens(now: Instant) =
    MetadataTables.userLoginSessions
      .filter(row => (row.createdAt +++ row.duration) < now)
      .delete
}
