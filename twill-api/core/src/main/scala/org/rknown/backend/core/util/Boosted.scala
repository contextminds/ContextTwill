package org.rknown.backend.core.util

case class Boosted[T](value: T, boost: Double) {
  def ~>[A](value: A): Boosted[A] = Boosted(value, boost)

  def map[A](f: T => A): Boosted[A] = Boosted(f(value), boost)

  def isNeutral: Boolean = boost == 1.0

  def nonNeutral: Boolean = !isNeutral
}

object Boosted {
  def apply[T](value: T): Boosted[T] = Boosted(value, 1.0)
}