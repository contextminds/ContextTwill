package org.rknown.backend.sql.postgresql

import com.typesafe.scalalogging.Logger
import org.apache.pekko.actor.Cancellable
import org.apache.pekko.actor.typed.ActorSystem
import org.rknown.backend.core.serialization.{Deserializer, SerializationSize, Serializer}
import org.rknown.backend.core.util.FutureOps.PimpedFuture
import org.rknown.backend.sql.{SQLDatabase, SQLKVStore}
import org.rknown.backend.sql.SQLKVStore.TtlResolver
import slick.jdbc.meta.MTable

import java.sql.Timestamp
import java.time.Instant
import scala.concurrent.{ExecutionContext, Future}
import scala.concurrent.duration.{DurationInt, FiniteDuration}
import scala.language.existentials

trait PgKVStore[K, V] extends SQLKVStore[K, V] {

  self =>

  implicit protected val ec: ExecutionContext
  implicit protected val system: ActorSystem[_]
  implicit protected val db: SQLDatabase[PgProfile]

  implicit protected def valueSerializer: Serializer[V]

  implicit protected def valueDeserializer: Deserializer[V]

  protected def schemaName: String

  protected def tableName: String

  protected def createIfMissing: Boolean

  import db.profile.api._

  private val logger = Logger[PgKVStore[K, V]]

  private val quotedSchemaName = PgKVStore.quoteIdentifier(schemaName)
  private val qualifiedTableName = s"$quotedSchemaName.${PgKVStore.quoteIdentifier(tableName)}"

  private class KVTable(tag: Tag) extends Table[(Array[Byte], Array[Byte], Array[Byte], Option[Timestamp])](tag, Some(schemaName), tableName) {
    def key = column[Array[Byte]]("key", O.PrimaryKey) // This is the primary key column

    def value = column[Array[Byte]]("value")

    def original_key = column[Array[Byte]]("original_key")

    def timeToDelete = column[Option[Timestamp]]("time_to_delete")

    def * = (key, value, original_key, timeToDelete)

    def timeToDeleteIndex = index(s"${self.tableName}_time_to_delete_idx", timeToDelete)
  }

  private val records = TableQuery[KVTable]

  private def timeToDelete(k: K, v: V): Option[Timestamp] = {
    ttlResolver.resolve(k, v).map(_.toSeconds).filter(_ >= 1L).map(Instant.now().plusSeconds).map(Timestamp.from)
  }

  // --- Compiled Queries ---
  private def filteredRecordsByKeys(hashedKey: Rep[Array[Byte]], originalKey: Rep[Array[Byte]]) = records.filter(x => (x.key === hashedKey) && (x.original_key === originalKey))

  private def filteredRecordsByKey(key: Rep[Array[Byte]]) = records.filter(_.key === key)

  private def filteredOneRecordByKeys(hashedKey: Rep[Array[Byte]], originalKey: Rep[Array[Byte]]) = filteredRecordsByKeys(hashedKey, originalKey).map(_.value).take(1)

  private def filteredOneRecordByKey(key: Rep[Array[Byte]]) = filteredRecordsByKey(key).map(_.value).take(1)

  private lazy val expiratedRecordsCompiled = Compiled((now: Rep[Timestamp]) => records.filter(_.timeToDelete < now))
  private lazy val filteredRecordsByKeysCompiled = Compiled(filteredRecordsByKeys _)
  private lazy val filteredRecordsByKeyCompiled = Compiled(filteredRecordsByKey _)
  private lazy val filteredOneRecordByKeysCompiled = Compiled(filteredOneRecordByKeys _)
  private lazy val filteredOneRecordByKeyCompiled = Compiled(filteredOneRecordByKey _)
  private lazy val filteredRecordsByKeysTtlMappedCompiled = Compiled((hashedKey: Rep[Array[Byte]], originalKey: Rep[Array[Byte]]) => filteredRecordsByKeys(hashedKey, originalKey).map(_.timeToDelete))
  private lazy val filteredRecordsByKeyTtlMappedCompiled = Compiled((key: Rep[Array[Byte]]) => filteredRecordsByKey(key).map(_.timeToDelete))
  // ------------------------

  def cron(timeout: FiniteDuration): Option[Cancellable] = {
    ttlResolver match {
      case TtlResolver.Fixed(_) =>
        Some(system.scheduler.scheduleWithFixedDelay(timeout, timeout) { () =>
          db.run(expiratedRecordsCompiled(Timestamp.from(Instant.now())).delete)
            .logFailed()
        })
      case _ => None
    }
  }

  private lazy val _initiated: Future[Unit] = {
    val ensureSchema: DBIO[Unit] =
      if (createIfMissing) sqlu"create schema if not exists #$quotedSchemaName".map(_ => ())
      else DBIO.successful(())
    val initAction = ensureSchema.flatMap { _ =>
      MTable.getTables(None, Some(schemaName), Some(tableName), None).flatMap { tables =>
        if (tables.exists(table => table.name.schema.contains(schemaName) && table.name.name == tableName)) {
          DBIO.successful(())
        } else if (createIfMissing) {
          records.schema.create
        } else {
          DBIO.failed(new IllegalStateException(s"Required PostgreSQL table $qualifiedTableName does not exist."))
        }
      }
    }

    db.run(initAction.transactionally).flatMap { _ =>
      if (cleanOnStart) {
        db.run(records.schema.truncate)
      } else {
        Future.successful(())
      }
    }
  }

  def initiated: Future[this.type] = _initiated.map(_ => this)

  def deleteDb(): Future[Unit] = db.run(records.schema.drop)

  def put(k: K, v: V): Future[_] = {
    val (hashedKey, originalKey) = resolveKey(k)
    val ttl = timeToDelete(k, v)
    logger.debug(s"[$schemaName.$tableName] [PutOne] [$k]")
    val insertAction = records.insertOrUpdate((hashedKey, valueSerializer.serialize(v), originalKey, ttl))
    db.run(insertAction)
  }

  def putAll(entries: Iterable[(K, V)]): Future[_] = {
    val batchSize = 1000 // Postgres má limit na počet parametrů (~65k), držíme se v bezpečí
    val serialized = entries.iterator.map { case (k, v) =>
      val (hashedKey, originalKey) = resolveKey(k)
      val ttl = timeToDelete(k, v)
      (hashedKey, valueSerializer.serialize(v), originalKey, ttl)
    }.toSeq

    if (serialized.isEmpty) return Future.successful(())

    logger.debug(s"[$schemaName.$tableName] [PutAll] [${serialized.length}]")

    val actions = serialized.grouped(batchSize).map { batch =>
      SimpleDBIO { ctx =>
        val placeholders = batch.iterator.map(_ => "(?, ?, ?, ?)").mkString(",")
        val sql = s"""INSERT INTO $qualifiedTableName ("key", "value", "original_key", "time_to_delete") VALUES $placeholders ON CONFLICT ("key") DO UPDATE SET "value" = EXCLUDED."value", "original_key" = EXCLUDED."original_key", "time_to_delete" = EXCLUDED."time_to_delete""""
        val stmt = ctx.connection.prepareStatement(sql)
        try {
          var i = 1
          batch.foreach { case (key, valBytes, origKey, ttl) =>
            stmt.setBytes(i, key)
            stmt.setBytes(i + 1, valBytes)
            stmt.setBytes(i + 2, origKey)
            ttl match {
              case Some(t) => stmt.setTimestamp(i + 3, t)
              case None => stmt.setNull(i + 3, java.sql.Types.TIMESTAMP)
            }
            i += 4
          }
          stmt.executeUpdate()
        } finally {
          stmt.close()
        }
      }
    }
    db.run(DBIO.sequence(actions))
  }

  def delete(k: K): Future[_] = {
    logger.debug(s"[$schemaName.$tableName] [DeleteOne] [$k]")
    if (isDynamicKey) {
      val (hashedKey, originalKey) = resolveKey(k)
      db.run(filteredRecordsByKeysCompiled(hashedKey, originalKey).delete)
    } else {
      val key = keySerializer.serialize(k)
      db.run(filteredRecordsByKeyCompiled(key).delete)
    }
  }

  def deleteAll(keys: Iterable[K]): Future[_] = {
    if (keys.isEmpty) {
      Future.successful(())
    } else {
      logger.debug(s"[$schemaName.$tableName] [DeleteAll] [${keys.size}]")
      if (isDynamicKey) {
        db.run(records.filter(x => keys.iterator.map { k =>
          val (hashedKey, originalKey) = resolveKey(k)
          (x.key === hashedKey) && (x.original_key === originalKey)
        }.reduce(_ || _)).delete)
      } else {
        db.run(records.filter(_.key.inSet(keys.view.map(keySerializer.serialize))).delete)
      }
    }
  }

  def get(k: K): Future[Option[V]] = {
    val (query, queryTtl) = if (isDynamicKey) {
      val (hashedKey, originalKey) = resolveKey(k)
      filteredOneRecordByKeysCompiled(hashedKey, originalKey) -> filteredRecordsByKeysTtlMappedCompiled(hashedKey, originalKey)
    } else {
      val key = keySerializer.serialize(k)
      filteredOneRecordByKeyCompiled(key) -> filteredRecordsByKeyTtlMappedCompiled(key)
    }
    logger.debug(s"[$schemaName.$tableName] [Get] [$k]")
    val res = db.run(query.result.headOption)
      .map(_.map(valueDeserializer.deserialize))
    res.flatMap {
      case Some(value) =>
        val ttl = timeToDelete(k, value)
        ttl match {
          case Some(value) =>
            db.run(queryTtl.update(Some(value)))
          case None => Future.successful(0)
        }
      case None => Future.successful(0)
    }.logFailed()
    res
  }

}

object PgKVStore {

  private val IdentifierPattern = "[A-Za-z_][A-Za-z0-9_]*".r

  private def quoteIdentifier(identifier: String): String = {
    require(IdentifierPattern.pattern.matcher(identifier).matches(), s"Invalid PostgreSQL identifier: $identifier")
    s"\"$identifier\""
  }

  private class Default[K, V](protected val schemaName: String,
                              protected val tableName: String,
                              override protected val cleanOnStart: Boolean,
                              protected val createIfMissing: Boolean)(
                               implicit protected val db: SQLDatabase[PgProfile],
                               protected val ec: ExecutionContext,
                               protected val system: ActorSystem[_],
                               protected val keySerializer: Serializer[K],
                               protected val valueSerializer: Serializer[V],
                               protected val valueDeserializer: Deserializer[V],
                               protected val keySerializationSize: SerializationSize[K],
                               override protected val ttlResolver: TtlResolver[K, V]
                             ) extends PgKVStore[K, V]

  def apply[K, V](schemaName: String,
                  tableName: String,
                  cleanOnStart: Boolean = false,
                  cronTimeout: FiniteDuration = 5.minutes,
                  createIfMissing: Boolean = true)(
                   implicit db: SQLDatabase[PgProfile],
                   ec: ExecutionContext,
                   system: ActorSystem[_],
                   keySerializer: Serializer[K],
                   valueSerializer: Serializer[V],
                   valueDeserializer: Deserializer[V],
                   keySerializationSize: SerializationSize[K],
                   ttlResolver: TtlResolver[K, V] = TtlResolver.Empty[K, V]()
                 ): Future[(SQLKVStore[K, V], Option[Cancellable])] = {
    new Default[K, V](schemaName, tableName, cleanOnStart, createIfMissing).initiated.map { x =>
      x -> x.cron(cronTimeout)
    }
  }

}
