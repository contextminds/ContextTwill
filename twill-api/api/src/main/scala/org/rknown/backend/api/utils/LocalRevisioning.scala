package org.rknown.backend.api.utils

import org.apache.pekko
import org.apache.pekko.actor.typed.ActorSystem
import org.apache.pekko.stream.Materializer
import org.rknown.backend.core.pekko.StreamPersistentIndexAsync
import org.rknown.backend.core.models.dataversions.Revisioned
import org.rknown.backend.core.util.BasicExceptions.Conflict
import org.rknown.backend.core.util.FutureOps.PimpedFuture
import org.rknown.backend.core.util.PersistentIndex.Value
import org.rknown.backend.core.util.{FutureOps, PersistentIndex}

import scala.concurrent.duration.DurationInt
import scala.concurrent.{ExecutionContext, Future}
import scala.language.postfixOps
import scala.util.Try

class LocalRevisioning[K](cache: MetaStorage)(implicit _ec: ExecutionContext, system: ActorSystem[_], idToString: K => String) extends Revisioning[K] {

  private val index = new StreamPersistentIndexAsync[K, Value[Long]] {
    protected def ec: ExecutionContext = implicitly

    protected def mat: Materializer = implicitly

    protected def isValuePersisted(v: Value[Long]): Boolean = false

    protected def isMissingKeyPersisted(k: K): Boolean = true

    protected def valueLastAccess(v: Value[Long]): Long = v.lastAccess

    protected def deletedValue: Value[Long] = Value.deleted

    protected def loadFromDisk(k: K): Future[Option[PersistentIndex.FetchedValue[Value[Long]]]] = {
      cache.getRevision(k).map[Option[PersistentIndex.FetchedValue[Value[Long]]]](x => x)
    }

    protected def saveToDisk(k: K, v: Value[Long]): Future[Option[Value[Long]]] = {
      val res = if (v == Value.deleted) {
        cache.deleteRevision(k)
      } else {
        cache.putRevision(k, v)
      }
      res.map(_ => None)
    }
  }

  private def persistNow(): Future[_] = index.checkLifetime(1 millisecond)

  private def cron(): Unit = {
    pekko.pattern.after(1 hour)(Future {
      println("Local revisioning flushing...")
      index.checkLifetime(2 hours)
    }.flatten).logFailed().onComplete(_ => cron())
  }

  cron()
  LocalRevisioning.subscribe(this)

  private def getCurrentVersion(id: K): Future[Long] = index.get(id).map(_.value.map(_.value).getOrElse(1L))

  def transaction[T](id: K, revision: Long, forced: Boolean)(f: => Future[T]): Future[Revisioned[T]] = {
    getCurrentVersion(id).flatMap { currentRevision =>
      if (revision == currentRevision + 1 || forced) {
        Try(f).fold[Future[T]](Future.failed, x => x).tap(_ => index.put(id, currentRevision + 1)).map(Revisioned(currentRevision + 1, _))
      } else {
        Future.failed(Conflict(idToString(id), revision.toString, currentRevision.toString))
      }
    }
  }

  def revisioned[T](id: K)(f: => Future[T]): Future[Revisioned[T]] = {
    getCurrentVersion(id).flatMap(revision => f.map(Revisioned(revision, _)))
  }

  def reset(id: K): Unit = index.remove(id)
}

object LocalRevisioning {

  private[this] var createdLocalRevisionings: List[LocalRevisioning[_]] = Nil

  private def subscribe(revisioning: LocalRevisioning[_]): Unit = createdLocalRevisionings = revisioning :: createdLocalRevisionings

  def persistAll()(implicit ec: ExecutionContext): Future[_] = FutureOps.foreach(createdLocalRevisionings)(_.persistNow())

}