package org.rknown.backend.core

import scala.concurrent.Future

trait WrappedKVStore[K, V] extends KVStore[K, V] {
  protected def kvStore: KVStore[K, V]

  def put(k: K, v: V): Future[_] = kvStore.put(k, v)

  def putAll(entries: Iterable[(K, V)]): Future[_] = kvStore.putAll(entries)

  def delete(k: K): Future[_] = kvStore.delete(k)

  def deleteAll(keys: Iterable[K]): Future[_] = kvStore.deleteAll(keys)

  def get(k: K): Future[Option[V]] = kvStore.get(k)
}
