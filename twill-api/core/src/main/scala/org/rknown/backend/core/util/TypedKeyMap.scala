package org.rknown.backend.core.util

import org.rknown.backend.core.util.TypedKeyMap.{Key, Value}

import scala.reflect.ClassTag

class TypedKeyMap[-T <: Value] private(m: Map[Key[T], T]) {
  def apply[A <: T](implicit key: Key[A]): A = m(key).asInstanceOf[A]

  def get[A <: T](implicit key: Key[A]): Option[A] = m.get(key).map(_.asInstanceOf[A])

  def exists[A <: T](implicit key: Key[A]): Boolean = m.contains(key)

  def iterator[A <: T](implicit tag: ClassTag[A]): Iterator[A] = m.valuesIterator.flatMap(tag.unapply(_))

  def +(keyValue: (Key[T], T)): TypedKeyMap[T] = new TypedKeyMap(m + keyValue)

  def updated(key: Key[T], value: T): TypedKeyMap[T] = new TypedKeyMap(m.updated(key, value))
}

object TypedKeyMap {

  trait Value {
    def companion: TypedKeyMap.Key[Value]
  }

  trait Key[+T <: Value]

  def apply[T <: Value](col: IterableOnce[T]): TypedKeyMap[T] = new TypedKeyMap(Map.from(col.iterator.map(x => x.companion.asInstanceOf[Key[T]] -> x)))

  def apply[T <: Value](keyValues: (Key[T], T)*): TypedKeyMap[T] = new TypedKeyMap(Map(keyValues: _*))

}