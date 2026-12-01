package org.rknown.backend.api.utils

import com.typesafe.scalalogging.Logger
import org.apache.pekko.actor.typed.ActorSystem
import org.apache.pekko.stream.scaladsl.{Sink, Source}
import org.apache.pekko.{Done, NotUsed}
import org.postgresql.util.PSQLException
import org.rknown.backend.api.actor.UserSessions.TokenLife
import org.rknown.backend.core.models.GraphChatSession.{Attachment, Summary}
import org.rknown.backend.core.models.Hash.Provider.Uni
import org.rknown.backend.core.models._
import org.rknown.backend.core.node.formats.JsonFormats.graphChatSessionSummaryFormat
import org.rknown.backend.core.util.FutureOps.PimpedFuture
import org.rknown.backend.sql.dao.{MetadataApiDao, MetadataRows}
import org.rknown.backend.sql.postgresql.PgDatabase
import spray.json.{JsonParser, enrichAny}

import java.sql.{BatchUpdateException, SQLException}
import java.time.Instant
import java.util
import scala.concurrent.duration.{Duration, DurationInt}
import scala.concurrent.{ExecutionContext, Future}
import scala.jdk.DurationConverters.{JavaDurationOps, ScalaDurationOps}

trait MetaStorage {
  def getRevision(id: String): Future[Option[Long]]

  def deleteRevision(id: String): Future[Done]

  def putRevision(id: String, revision: Long): Future[Done]

  def getGraphChatSessions(graphId: Long, limit: Int): Source[GraphChatSession, NotUsed]

  def getGraphChatSession(graphId: Long, id: Id.UUID): Future[Option[GraphChatSession]]

  def updateGraphChatSessionWith(graphChatSession: GraphChatSession, newGraphChatSession: GraphChatSession): Future[GraphChatSession]

  def deleteGraphChatSession(graphChatSession: GraphChatSession): Future[Done]

  def deleteGraphChatSessions(graphId: Long): Future[Done]

  def addGraphChatAttachments(attachment: Source[Attachment, NotUsed]): Future[Done]

  def removeGraphChatAttachment(sessionId: Id.UUID, realName: String): Future[Done]

  def getGraphChatAttachments(sessionId: Id.UUID): Source[Attachment, NotUsed]

  def getAccessToken(accessToken: AccessToken): Future[Option[(Id.Number, TokenLife)]]

  def deleteAccessToken(accessToken: AccessToken): Future[Done]

  def getAccessTokens(userId: Id.Number): Future[Map[AccessToken, TokenLife]]

  def replaceAccessTokens(userId: Id.Number, tokens: Map[AccessToken, TokenLife]): Future[Boolean]
}

object MetaStorage {

  class Sql(implicit ec: ExecutionContext, db: PgDatabase, system: ActorSystem[_]) extends MetaStorage {

    private val sessionLogger = Logger(getClass)

    private def isDeletedSessionOwner(error: Throwable): Boolean = {
      val visited = new util.IdentityHashMap[Throwable, java.lang.Boolean]()
      val pending = collection.mutable.Stack(error)
      var matched = false
      var unrelated = false
      while (pending.nonEmpty && !unrelated) {
        val current = pending.pop()
        if (visited.put(current, java.lang.Boolean.TRUE) == null) {
          Option(current.getCause).foreach(pending.push)
          current.getSuppressed.foreach(pending.push)
          current match {
            case sql: SQLException =>
              Option(sql.getNextException).foreach(pending.push)
              sql match {
                case pg: PSQLException =>
                  val missingOwner = pg.getSQLState == "23503" &&
                    Option(pg.getServerErrorMessage).exists(_.getConstraint == "user_login_session_user_fk")
                  matched = matched || missingOwner
                  unrelated = !missingOwner
                // A JDBC batch envelope can repeat the SQLSTATE without server metadata.
                case batch: BatchUpdateException =>
                  unrelated = (batch.getNextException == null && batch.getCause == null) ||
                    (batch.getSQLState != null && batch.getSQLState != "23503")
                case _ => unrelated = true
              }
            case _: java.util.concurrent.TimeoutException => unrelated = true
            case _ =>
          }
        }
      }
      matched && !unrelated
    }

    private def toSession(row: MetadataRows.GraphChatSessionRow): GraphChatSession =
      GraphChatSession(Id.UUID(row.id), Id.Number(row.graphId).toName[Hash.Type.Uni],
        row.editedAt, row.createdAt, JsonParser(row.summary).convertTo[Summary], row.qaIds.toVector)

    private def fromSession(model: GraphChatSession): MetadataRows.GraphChatSessionRow =
      MetadataRows.GraphChatSessionRow(model.id.id, model.graphId, model.editedAt,
        model.createdAt, model.qaIds.toList, model.summary.toJson.compactPrint.getBytes("UTF-8"))

    private def toAttachment(row: MetadataRows.GraphChatAttachmentRow): Attachment =
      Attachment(Id.UUID(row.sessionId), row.realName, row.originalName)

    private def fromAttachment(attachment: Attachment): MetadataRows.GraphChatAttachmentRow =
      MetadataRows.GraphChatAttachmentRow(attachment.sessionId.id, attachment.realName, attachment.name)

    system.scheduler.scheduleAtFixedRate(Duration.Zero, 1.hour) { () =>
      db.run(MetadataApiDao.deleteExpiredAccessTokens(Instant.now())).logFailed()
    }

    def getRevision(id: String): Future[Option[Long]] = db.run(MetadataApiDao.getRevision(id))

    def deleteRevision(id: String): Future[Done] = db.run(MetadataApiDao.deleteRevision(id)).map(_ => Done)

    def putRevision(id: String, revision: Long): Future[Done] =
      db.run(MetadataApiDao.putRevision(MetadataRows.RevisionRow(id, revision))).map(_ => Done)

    def getGraphChatSessions(graphId: Long, limit: Int): Source[GraphChatSession, NotUsed] =
      db.stream(MetadataApiDao.getGraphChatSessions(graphId, limit)).map(toSession)

    def getGraphChatSession(graphId: Long, id: Id.UUID): Future[Option[GraphChatSession]] =
      db.run(MetadataApiDao.getGraphChatSession(graphId, id.id)).map(_.map(toSession))

    def updateGraphChatSessionWith(graphChatSession: GraphChatSession, newGraphChatSession: GraphChatSession): Future[GraphChatSession] = {
      db.run(MetadataApiDao.putGraphChatSession(fromSession(newGraphChatSession))).map(_ => newGraphChatSession)
    }

    def deleteGraphChatSession(graphChatSession: GraphChatSession): Future[Done] =
      db.run(MetadataApiDao.deleteGraphChatSession(graphChatSession.id.id)).map(_ => Done)

    def deleteGraphChatSessions(graphId: Long): Future[Done] =
      db.run(MetadataApiDao.deleteGraphChatSessions(graphId)).map(_ => Done)

    def addGraphChatAttachments(attachment: Source[Attachment, NotUsed]): Future[Done] = {
      attachment
        .grouped(100)
        .mapAsync(1)(attachments => db.run(MetadataApiDao.addGraphChatAttachments(attachments.map(fromAttachment))))
        .runWith(Sink.ignore)
    }

    def removeGraphChatAttachment(sessionId: Id.UUID, realName: String): Future[Done] =
      db.run(MetadataApiDao.removeGraphChatAttachment(sessionId.id, realName)).map(_ => Done)

    def getGraphChatAttachments(sessionId: Id.UUID): Source[Attachment, NotUsed] =
      db.stream(MetadataApiDao.getGraphChatAttachments(sessionId.id)).map(toAttachment)

    def getAccessToken(accessToken: AccessToken): Future[Option[(Id.Number, TokenLife)]] = {
      db.run(MetadataApiDao.getAccessToken(accessToken.id)).map(_.map { row =>
        (Id.Number(row.userId), TokenLife(row.createdAt, row.duration.toScala))
      })
    }

    def deleteAccessToken(accessToken: AccessToken): Future[Done] =
      db.run(MetadataApiDao.deleteAccessToken(accessToken.id)).map(_ => Done)

    def getAccessTokens(userId: Id.Number): Future[Map[AccessToken, TokenLife]] =
      db.run(MetadataApiDao.getAccessTokens(userId.number)).map { rows =>
        rows.iterator.map(row => AccessToken(row.accessToken) -> TokenLife(row.createdAt, row.duration.toScala)).toMap
      }

    def replaceAccessTokens(userId: Id.Number, tokens: Map[AccessToken, TokenLife]): Future[Boolean] = {
      val rows = tokens.iterator.map { case (token, life) =>
        MetadataRows.UserLoginSessionRow(token.id, life.start, life.lifetime.toJava, userId.number)
      }.toVector
      db.run(MetadataApiDao.replaceAccessTokens(userId.number, rows)).map(_ => true).recover {
        case error if isDeletedSessionOwner(error) =>
          sessionLogger.warn(s"Session persistence skipped because the owning user was deleted; sessionCount=${rows.size}")
          false
      }
    }
  }

//  class Cassandra()(implicit ec: ExecutionContext, session: WrappedCassandraSession) extends MetaStorage {
//    private implicit val graphChatSessionMapper: Cassandra.Mapper[GraphChatSession] = (row: Row) => GraphChatSession(
//      Id.UUID(row.getUuid("id")),
//      Id.Number(row.getLong("id_map")).toName[Hash.Type.Uni],
//      row.getInstant("edited_at"),
//      row.getInstant("created_at"),
//      JsonParser(row.getBytesUnsafe("summary").array()).convertTo[Summary],
//      row.getList("qa_ids", classOf[java.lang.Short]).iterator().asScala.map(_.shortValue()).toVector
//    )
//
//    private implicit val accessTokenDetailMapper: Cassandra.Mapper[(Id.Number, TokenLife)] =  (row: Row) => Id.Number(row.getLong("user_id")) -> TokenLife(row.getInstant("created_at"), FiniteDuration(row.getLong("duration"), MILLISECONDS))
//
//    def getRevision(id: String): Future[Option[Long]] = Cassandra.selectOne[Long]("SELECT revision FROM revisions WHERE id = ?", id)
//
//    def deleteRevision(id: String): Future[Done] = Cassandra.executeDML("DELETE FROM revisions WHERE id = ?", id)
//
//    def putRevision(id: String, revision: Long): Future[Done] = Cassandra.executeDML("INSERT INTO revisions (id, revision) VALUES (?, ?)", id, revision)
//
//    def getGraphChatSessions(graphId: Long, limit: Int): Source[GraphChatSession, NotUsed] = Cassandra.select[GraphChatSession](
//      s"SELECT * FROM mapchat_sessions WHERE id_map = ?${if (limit > 0) s" LIMIT $limit" else ""}",
//      graphId
//    )
//
//    def getGraphChatSession(graphId: Long, id: Id.UUID): Future[Option[GraphChatSession]] = Cassandra.selectOne[GraphChatSession](
//      "SELECT * FROM mapchat_sessions WHERE id_map = ? AND id = ?",
//      graphId,
//      id.id
//    )
//
//    def updateGraphChatSessionWith(graphChatSession: GraphChatSession, newGraphChatSession: GraphChatSession): Future[GraphChatSession] = {
//      Cassandra.executeWriteBatch(
//        Stmt("DELETE FROM mapchat_sessions WHERE id_map = ? AND edited_at = ?", graphChatSession.graphId, graphChatSession.editedAt),
//        Stmt("INSERT INTO mapchat_sessions (id_map, edited_at, created_at, id, qa_ids, summary) VALUES (?, ?, ?, ?, ?, ?)",
//          newGraphChatSession.graphId,
//          newGraphChatSession.editedAt,
//          newGraphChatSession.createdAt,
//          newGraphChatSession.id.id,
//          newGraphChatSession.qaIds.asJava,
//          ByteString.fromString(newGraphChatSession.summary.toJson.compactPrint).asByteBuffer
//        )
//      ).map(_ => newGraphChatSession)
//    }
//
//    def deleteGraphChatSession(graphChatSession: GraphChatSession): Future[Done] = Cassandra.executeDML("DELETE FROM mapchat_sessions WHERE id_map = ? AND edited_at = ?", graphChatSession.graphId, graphChatSession.editedAt)
//
//    def deleteGraphChatSessions(graphId: Long): Future[Done] = Cassandra.executeDML("DELETE FROM mapchat_sessions WHERE id_map = ?", graphId)
//
//    def getAccessToken(accessToken: AccessToken): Future[Option[(Id.Number, TokenLife)]] = Cassandra.selectOne[(Id.Number, TokenLife)](
//      "SELECT * FROM user_login_sessions WHERE access_token = ?",
//      accessToken.id
//    )
//
//    def deleteAccessToken(accessToken: AccessToken): Future[Done] = Cassandra.executeDML("DELETE FROM user_login_sessions WHERE access_token = ?", accessToken.id)
//
//    def putAccessTokens(userSession: (AccessToken, TokenLife, User)*): Future[Done] = {
//      val statements = userSession.iterator
//        .flatMap(x => x._3.optId1.flatMap(_.toNumber[Hash.Type.Uni]).map((x._1.id, x._2, x._2.timeToExpiration.toSeconds, _)))
//        .filter(_._3 > 0)
//        .map { case (accessToken, tokenLife, ttl, userId) =>
//          Stmt(s"INSERT INTO user_login_sessions (access_token, created_at, duration, user_id) VALUES (?, ?, ?, ?) USING TTL $ttl",
//            accessToken,
//            tokenLife.start,
//            tokenLife.lifetime.toMillis,
//            userId.number
//          )
//        }.toList
//      Cassandra.executeWriteBatch(statements: _*)
//    }
//  }

}
