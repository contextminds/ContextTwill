package org.rknown.backend.core

import scala.concurrent.Future

trait KVStore[K, V] {

  def put(k: K, v: V): Future[_]

  def putAll(entries: Iterable[(K, V)]): Future[_]

  def delete(k: K): Future[_]

  def deleteAll(keys: Iterable[K]): Future[_]

  def get(k: K): Future[Option[V]]

}
