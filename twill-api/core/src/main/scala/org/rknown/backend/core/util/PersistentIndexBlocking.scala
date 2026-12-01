package org.rknown.backend.core.util

trait PersistentIndexBlocking[K, V] extends PersistentIndex[K, V, Some, Option[V]] {
  //protected def wrapResult[T](x: T): WrappedValue[T] = x

  //protected def traverseIt[T](it: Iterator[(K, V)])(f: ((K, V)) => WrappedValue[T]): Unit = it.foreach(f)

  private class SomeMonad[T](x: Some[T]) extends PersistedValueMonad[T] {
    def apply(): Some[T] = x

    def foreach(f: T => Unit): Unit = f(x.value)

    def map[A](f: T => A): PersistedValueMonad[A] = new SomeMonad[A](Some(f(x.value)))

    def flatMap[A](f: T => PersistedValueMonad[A]): PersistedValueMonad[A] = f(x.value)
  }

  final protected def traverseIt(it: Iterable[(K, V)])(f: ((K, V)) => Some[_]): Some[_] = {
    it.foreach(f)
    Some(())
  }

  final protected def fToMonad[T](x: Some[T]): PersistedValueMonad[T] = new SomeMonad[T](x)

  final protected def fToG(x: Some[Option[V]]): Option[V] = x.value

  final protected def valueToG(x: Option[V]): Option[V] = x

  final protected def gToMonad(x: Option[V]): PersistedValueMonad[Option[V]] = new SomeMonad[Option[V]](Some(x))

  final protected def anyToF[T](x: T): Some[T] = Some(x)
}