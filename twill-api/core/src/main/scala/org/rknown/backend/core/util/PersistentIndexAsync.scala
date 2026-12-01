package org.rknown.backend.core.util

import scala.concurrent.{ExecutionContext, Future}

/**
  * Created by Vaclav Zeman on 29. 7. 2020.
  */
trait PersistentIndexAsync[K, V] extends PersistentIndex[K, V, Future, Future[Option[V]]] {
  implicit protected def ec: ExecutionContext

  private class FutureMonad[T](x: Future[T]) extends PersistedValueMonad[T] {
    def apply(): Future[T] = x

    def foreach(f: T => Unit): Unit = x.foreach(f)

    def map[A](f: T => A): PersistedValueMonad[A] = new FutureMonad[A](x.map(f))

    def flatMap[A](f: T => PersistedValueMonad[A]): PersistedValueMonad[A] = new FutureMonad[A](x.flatMap(x => f(x)()))
  }

  final protected def fToMonad[T](x: Future[T]): PersistedValueMonad[T] = new FutureMonad[T](x)

  final protected def valueToG(x: Option[V]): Future[Option[V]] = Future.successful(x)

  final protected def gToMonad(x: Future[Option[V]]): PersistedValueMonad[Option[V]] = new FutureMonad[Option[V]](x)

  final protected def fToG(x: Future[Option[V]]): Future[Option[V]] = x

  final protected def anyToF[T](x: T): Future[T] = Future.successful(x)
}