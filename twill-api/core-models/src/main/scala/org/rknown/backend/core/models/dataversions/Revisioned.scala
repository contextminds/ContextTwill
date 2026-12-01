package org.rknown.backend.core.models.dataversions

case class Revisioned[T](revision: Long, data: T) {
  def map[A](f: T => A): Revisioned[A] = Revisioned(revision, f(data))
}

object Revisioned {
  def apply[T](data: T): Revisioned[T] = Revisioned(-1, data)
}
