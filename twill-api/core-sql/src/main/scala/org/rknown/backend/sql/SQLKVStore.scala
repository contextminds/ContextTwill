package org.rknown.backend.sql

import org.apache.pekko.actor.Cancellable
import org.rknown.backend.core.KVStore
import org.rknown.backend.core.serialization.{SerializationSize, Serializer}
import org.rknown.backend.sql.SQLKVStore.TtlResolver

import java.security.MessageDigest
import scala.concurrent.Future
import scala.concurrent.duration.FiniteDuration

trait SQLKVStore[K, V] extends KVStore[K, V] {
  implicit protected def keySerializer: Serializer[K]

  protected def keySerializationSize: SerializationSize[K]

  protected def ttlResolver: TtlResolver[K, V] = TtlResolver.Empty()

  protected def isDynamicKey: Boolean = keySerializationSize.size > 32 || keySerializationSize.size < 0

  protected def resolveKey(k: K): (Array[Byte], Array[Byte]) = {
    val originalKey = keySerializer.serialize(k)
    if (isDynamicKey) {
      SQLKVStore.hashing.clone().asInstanceOf[MessageDigest].digest(originalKey) -> originalKey
    } else {
      originalKey -> originalKey
    }
  }

  protected def cleanOnStart: Boolean = false

  def cron(timeout: FiniteDuration): Option[Cancellable]

  def initiated: Future[this.type]

  def deleteDb(): Future[Unit]
}

object SQLKVStore {

  private val hashing = MessageDigest.getInstance("SHA-256")

  sealed trait TtlResolver[K, V] {
    def resolve(k: K, v: V): Option[FiniteDuration]
  }

  object TtlResolver {
    case class Empty[K, V]() extends TtlResolver[K, V] {
      def resolve(k: K, v: V): Option[FiniteDuration] = None
    }

    case class Fixed[K, V](ttl: FiniteDuration) extends TtlResolver[K, V] {
      def resolve(k: K, v: V): Option[FiniteDuration] = Some(ttl)
    }
  }

}