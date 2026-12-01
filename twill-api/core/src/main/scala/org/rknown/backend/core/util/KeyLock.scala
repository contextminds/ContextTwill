package org.rknown.backend.core.util

import java.util.concurrent.atomic.AtomicInteger
import scala.annotation.tailrec
import scala.collection.concurrent.TrieMap
import scala.collection.mutable
import scala.concurrent.duration.Duration
import scala.concurrent.{Await, ExecutionContext, Future, Promise}

/**
  * Created by Vaclav Zeman on 12. 12. 2018.
  */
object KeyLock {

  private final case class LockKey(env: String, key: String)

  private object LockEntry {
    private val Retired: Int = -1
  }

  private final class LockEntry {
    private val references = new AtomicInteger(0)
    private val waiters = mutable.Queue.empty[Promise[Unit]]
    private var locked = false

    @tailrec
    def tryRetain(): Boolean = {
      val current = references.get()

      if (current == LockEntry.Retired) {
        false
      } else if (references.compareAndSet(current, current + 1)) {
        true
      } else {
        tryRetain()
      }
    }

    def releaseReference(): Boolean = {
      val remaining = references.decrementAndGet()

      remaining == 0 && references.compareAndSet(0, LockEntry.Retired)
    }

    def acquire(): Future[Unit] = synchronized {
      if (locked) {
        val waiter = Promise[Unit]()
        waiters.enqueue(waiter)
        waiter.future
      } else {
        locked = true
        Future.successful(())
      }
    }

    def tryAcquire(): Boolean = synchronized {
      if (locked) {
        false
      } else {
        locked = true
        true
      }
    }

    def release(): Unit = {
      val next = synchronized {
        if (waiters.nonEmpty) {
          Some(waiters.dequeue())
        } else {
          locked = false
          None
        }
      }

      // A completed promise may immediately execute user callbacks.
      next.foreach(_.success(()))
    }
  }

  private val locks = TrieMap.empty[LockKey, LockEntry]

  @tailrec
  private def retainEntry(key: LockKey): LockEntry = {
    val entry = locks.getOrElseUpdate(key, new LockEntry)

    if (entry.tryRetain()) {
      entry
    } else {
      retainEntry(key)
    }
  }

  private def releaseReference(key: LockKey, entry: LockEntry): Unit = {
    if (entry.releaseReference()) {
      locks.remove(key, entry)
    }
  }

  private def releaseLock(key: LockKey, entry: LockEntry): Unit = {
    // Hand the lock over before the entry can be removed and replaced.
    entry.release()
    releaseReference(key, entry)
  }

  private def awaitUninterruptibly(acquisition: Future[Unit]): Unit = {
    var interrupted = false
    var acquired = false

    try {
      while (!acquired) {
        try {
          Await.result(acquisition, Duration.Inf)
          acquired = true
        } catch {
          case _: InterruptedException => interrupted = true
        }
      }
    } finally {
      if (interrupted) {
        Thread.currentThread().interrupt()
      }
    }
  }

  private def executeFuture[T](
    key: LockKey,
    entry: LockEntry,
    acquisition: Future[Unit]
  )(f: => Future[T])(implicit ec: ExecutionContext): Future[T] = {
    val operation = acquisition.flatMap { _ =>
      try {
        Option(f).getOrElse {
          Future.failed(new NullPointerException("The locked operation returned null instead of Future"))
        }
      } catch {
        case throwable: Throwable => Future.failed(throwable)
      }
    }

    operation.transform { result =>
      releaseLock(key, entry)
      result
    }(ExecutionContext.parasitic)
  }

  def synchronize[T](env: String, key: String)(f: => T): T = {
    val lockKey = LockKey(env, key)
    val entry = retainEntry(lockKey)

    awaitUninterruptibly(entry.acquire())

    try {
      f
    } finally {
      releaseLock(lockKey, entry)
    }
  }

  def synchronizeFuture[T](env: String, key: String)(f: => Future[T])(implicit ec: ExecutionContext): Future[T] = {
    val lockKey = LockKey(env, key)
    val entry = retainEntry(lockKey)

    executeFuture(lockKey, entry, entry.acquire())(f)
  }

  def tryLock[T](env: String, key: String)(f: => T): Option[T] = {
    val lockKey = LockKey(env, key)
    val entry = retainEntry(lockKey)

    if (!entry.tryAcquire()) {
      releaseReference(lockKey, entry)
      None
    } else {
      try {
        Some(f)
      } finally {
        releaseLock(lockKey, entry)
      }
    }
  }

  def tryLockFuture[T](env: String, key: String)(f: => Future[T])(implicit ec: ExecutionContext): Future[Option[T]] = {
    val lockKey = LockKey(env, key)
    val entry = retainEntry(lockKey)

    if (!entry.tryAcquire()) {
      releaseReference(lockKey, entry)
      Future.successful(None)
    } else {
      executeFuture(lockKey, entry, Future.successful(()))(f).map(value => Some(value): Option[T])
    }
  }

}
