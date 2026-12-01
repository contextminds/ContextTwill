package org.rknown.backend.core.util

import org.rknown.backend.core.util.PersistentIndex.FetchedValue

import scala.annotation.tailrec
import scala.collection.concurrent.TrieMap
import scala.concurrent.duration.Duration
import scala.language.implicitConversions

/**
  * Created by Vaclav Zeman on 29. 7. 2020.
  */
trait PersistentIndex[K, V, F[_], G] {
  protected val index: TrieMap[K, V] = TrieMap.empty
  @volatile protected var minLastAccess: Long = System.currentTimeMillis()

  protected def isValuePersisted(v: V): Boolean

  protected def isMissingKeyPersisted(k: K): Boolean

  protected def valueLastAccess(v: V): Long

  protected def deletedValue: V

  final def put(k: K, v: V): Option[V] = index.put(k, v)

  @tailrec
  final def putIfAbsent(k: K, v: V): Option[V] = index.putIfAbsent(k, v) match {
    case x@Some(_x) =>
      if (_x == deletedValue) {
        index.remove(k, deletedValue)
        putIfAbsent(k, v)
      } else {
        x
      }
    case None => None
  }

  final def replace(k: K, old: V, v: V): Boolean = index.replace(k, old, v)

  final def remove(k: K): Option[V] = index.put(k, deletedValue)

  final def remove(k: K, old: V): Boolean = index.replace(k, old, deletedValue)

  final def isPersisted(k: K): Boolean = index.get(k) match {
    case Some(x) => isValuePersisted(x)
    case None => isMissingKeyPersisted(k)
  }

  protected trait PersistedValueMonad[T] {
    def apply(): F[T]

    def foreach(f: T => Unit): Unit

    def map[A](f: T => A): PersistedValueMonad[A]

    def flatMap[A](f: T => PersistedValueMonad[A]): PersistedValueMonad[A]
  }

  protected def traverseIt(it: Iterable[(K, V)])(f: ((K, V)) => F[_]): F[_]

  implicit protected def fToMonad[T](x: F[T]): PersistedValueMonad[T]

  implicit protected def fToG(x: F[Option[V]]): G

  implicit protected def valueToG(x: Option[V]): G

  protected def gToMonad(x: G): PersistedValueMonad[Option[V]]

  protected def anyToF[T](x: T): F[T]

  protected def loadFromDisk(k: K): F[Option[FetchedValue[V]]]

  protected def saveToDisk(k: K, v: V): F[Option[V]]

  final def checkLifetime(lifetime: Duration): F[_] = {
    val currentTime = System.currentTimeMillis()
    val lifetimeMillis = lifetime.toMillis
    if (currentTime > lifetimeMillis + minLastAccess) {
      minLastAccess = currentTime
      traverseIt(index.view.filter(x => !isValuePersisted(x._2))) { case (k, v) =>
        val lastAccess = valueLastAccess(v)
        if (currentTime > lastAccess + lifetimeMillis) {
          val saved = saveToDisk(k, v)
          saved.foreach {
            case Some(x) => index.replace(k, v, x)
            case None => index.remove(k, v)
          }
          saved
        } else {
          minLastAccess = math.min(minLastAccess, lastAccess)
          anyToF(())
        }
      }
    } else {
      anyToF(())
    }
  }

  final def getAndProcess(k: K)(f: Option[V] => Option[V]): F[Unit] = {
    val x = gToMonad(get(k)).flatMap[Unit] {
      case x@Some(v) =>
        f(x) match {
          case Some(nv) => fToMonad(if (!replace(k, v, nv)) getAndProcess(k)(f) else anyToF(()))
          case None => fToMonad(if (!remove(k, v)) getAndProcess(k)(f) else anyToF(()))
        }
      case None =>
        f(None) match {
          case Some(nv) => fToMonad(if (putIfAbsent(k, nv).isDefined) getAndProcess(k)(f) else anyToF(()))
          case None => fToMonad(anyToF(()))
        }
    }
    x()
  }

  final def get(k: K): G = index.get(k) match {
    case Some(x) =>
      if (isValuePersisted(x)) {
        loadFromDisk(k).flatMap[Option[V]] {
          case Some(loadedValue) =>
            if (loadedValue.isNoCache) {
              anyToF[Option[V]](Some(loadedValue.value))
            } else {
              if (index.replace(k, x, loadedValue.value)) {
                anyToF[Option[V]](Some(loadedValue.value))
              } else {
                gToMonad(this.get(k))
              }
            }
          case None =>
            if (index.remove(k, x)) {
              anyToF[Option[V]](None)
            } else {
              gToMonad(this.get(k))
            }
        }()
      } else if (x == deletedValue) {
        None
      } else {
        Some(x)
      }
    case None =>
      if (isMissingKeyPersisted(k)) {
        loadFromDisk(k).flatMap[Option[V]] {
          case Some(loadedValue) =>
            if (loadedValue.isNoCache) {
              anyToF[Option[V]](Some(loadedValue.value))
            } else {
              if (index.putIfAbsent(k, loadedValue.value).isEmpty) {
                anyToF[Option[V]](Some(loadedValue.value))
              } else {
                gToMonad(this.get(k))
              }
            }
          case None => anyToF[Option[V]](None)
        }()
      } else {
        None
      }
  }

}

object PersistentIndex {

  sealed trait FetchedValue[T] {
    val value: T

    def isNoCache: Boolean

    def map[B](f: T => B): FetchedValue[B]
  }

  private class Normal[T](val value: T) extends FetchedValue[T] {
    def isNoCache: Boolean = false

    def map[B](f: T => B): FetchedValue[B] = new Normal(f(value))
  }

  private class NoCache[T](val value: T) extends FetchedValue[T] {
    def isNoCache: Boolean = true

    def map[B](f: T => B): FetchedValue[B] = new NoCache(f(value))
  }

  implicit def anyOptToFetchedValue[T](x: Option[T]): Option[FetchedValue[T]] = x.map(new Normal(_))

  implicit def anyOptToMappedFetchedValue[A, B](x: Option[A])(implicit conv: A => B): Option[FetchedValue[B]] = x.map(x => new Normal(conv(x)))

  def noCache[T](x: Option[T]): Option[FetchedValue[T]] = x.map(new NoCache(_))

  //  trait Preserved[K, V] extends PersistentIndex[K, Option[V]] {
  //    final protected def isValuePersisted(v: Option[V]): Boolean = v.isEmpty
  //
  //    final protected def isMissingKeyPersisted(k: K): Boolean = false
  //
  //    final protected def valueLastAccess(v: Option[V]): Long = valueLastAccess(v.get)
  //
  //    final protected def loadFromDisk(k: K): Option[FetchedValue[Option[V]]] = loadValueFromDisk(k).map(_.map(Option(_)))
  //
  //    final protected def saveToDisk(k: K, v: Option[V]): Option[Option[V]] = {
  //      v.foreach(saveValueToDisk(k, _))
  //      Some(None)
  //    }
  //
  //    protected def valueLastAccess(v: V): Long
  //
  //    protected def loadValueFromDisk(k: K): Option[FetchedValue[V]]
  //
  //    protected def saveValueToDisk(k: K, v: V): Unit
  //  }

  sealed trait PersistedPair[K, +V] {
    val id: K

    def isPersisted: Boolean
  }

  object PersistedPair {

    class Persisted[K](val id: K) extends PersistedPair[K, Nothing] {
      def isPersisted: Boolean = true
    }

    class InMemory[K, V](val id: K, value: V) extends PersistedPair[K, V] {
      def isPersisted: Boolean = false
    }

  }

  sealed trait Value[T] {
    def value: T

    def lastAccess: Long
  }

  object Value {
    class Filled[T] private[Value](x: T) extends Value[T] {
      @volatile private var _lastAccess: Long = System.currentTimeMillis()

      def value: T = {
        _lastAccess = System.currentTimeMillis()
        x
      }

      def lastAccess: Long = _lastAccess
    }

    private case object Deleted extends Value[Nothing] {
      def value: Nothing = throw new NoSuchElementException("Removed value")

      def lastAccess: Long = 0L
    }

    def deleted[T]: Value[T] = Deleted.asInstanceOf[Value[T]]

    def apply[T](x: T): Value[T] = new Filled(x)
  }

  implicit def valueToInnerValue[T](x: Value[T]): T = x.value

  implicit def innerValueToValue[T](x: T): Value[T] = Value(x)

  implicit def optionValueToInnerValue[T](x: Option[Value[T]]): Option[T] = x.map(_.value)

  implicit def optionInnerValueToValue[T](x: Option[T]): Option[Value[T]] = x.map(Value(_))

}