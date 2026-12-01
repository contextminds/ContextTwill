package org.rknown.backend.sql

import org.apache.pekko.Done
import org.apache.pekko.actor.CoordinatedShutdown
import org.apache.pekko.actor.typed.scaladsl.AskPattern.{Askable, schedulerFromActorSystem}
import org.apache.pekko.actor.typed.scaladsl.{ActorContext, Behaviors}
import org.apache.pekko.actor.typed.{ActorRef, ActorSystem, Behavior}
import org.apache.pekko.util.Timeout
import org.rknown.backend.core.KVStore
import org.rknown.backend.core.pekko.actor.{AsyncActorBuilder, CustomCoordinatedShutdown}
import org.rknown.backend.core.util.FutureOps.AutoFuture.tryFutureToFuture
import org.rknown.backend.core.util.FutureOps.PimpedFuture

import java.util.concurrent.atomic.AtomicInteger
import scala.concurrent.duration.{DurationInt, FiniteDuration}
import scala.concurrent.{ExecutionContext, Future}
import scala.util.{Success, Try}

sealed trait BufferedKVStore[K, V] extends KVStore[K, V] {
  def close(): Future[Done]
}

object BufferedKVStore {

  private val nameCounter = new AtomicInteger(0)

  implicit private val timeout: Timeout = 1.minute

  private class Builder[K, V](kvstore: KVStore[K, V], bufferSize: Int, flushTimeout: FiniteDuration)(implicit ec: ExecutionContext) {
    private sealed trait Command

    private case class PutEntry(k: K, v: V, replyTo: ActorRef[Unit]) extends Command

    private case class PutAllEntry(entries: Iterable[(K, V)], replyTo: ActorRef[Unit]) extends Command

    private case class DeleteEntry(k: K, replyTo: ActorRef[Unit]) extends Command

    private case class DeleteAllEntry(keys: Iterable[K], replyTo: ActorRef[Unit]) extends Command

    private case class Get(k: K, replyTo: ActorRef[Option[Option[V]]]) extends Command

    private case object Flush extends Command

    private case class Close(replyTo: ActorRef[Done]) extends Command

    private case class FlushDone(entries: Map[K, Option[V]]) extends Command

    private val name = s"buffered-kv-store-${nameCounter.incrementAndGet()}"

    private def started: Behavior[Command] = Behaviors.setup[Command] { implicit context =>
      context.setReceiveTimeout(flushTimeout, Flush)
      buffered(Map.empty, Map.empty, Future.successful(()))
    }

    private def buffered(hmap: Map[K, Option[V]], pending: Map[K, Option[V]], flushing: Future[Unit])(implicit context: ActorContext[Command]): Behavior[Command] = Behaviors.receiveMessage[Command] {
      case PutEntry(k, v, replyTo) =>
        flushing.onComplete(_ => replyTo ! ())
        flushed(hmap + (k -> Some(v)), pending, flushing, false)
      case PutAllEntry(entries, replyTo) =>
        flushing.onComplete(_ => replyTo ! ())
        flushed(hmap ++ entries.iterator.map { case (k, v) => k -> Some(v) }, pending, flushing, false)
      case DeleteEntry(k, replyTo) =>
        flushing.onComplete(_ => replyTo ! ())
        flushed(hmap + (k -> None), pending, flushing, false)
      case DeleteAllEntry(keys, replyTo) =>
        flushing.onComplete(_ => replyTo ! ())
        flushed(hmap ++ keys.iterator.map(k => k -> None), pending, flushing, false)
      case Flush => flushed(hmap, pending, flushing, true)
      case Get(k, replyTo) =>
        // Check active buffer first, then pending (history) buffer
        hmap.get(k).orElse(pending.get(k)) match {
          case Some(value) => replyTo ! Some(value)
          case None => replyTo ! None // Non-blocking: if not in memory, go to DB immediately
        }
        Behaviors.same
      case FlushDone(entries) =>
        // Remove flushed entries from pending, but ONLY if they haven't been updated since
        val newPending = pending.filter { case (k, v) =>
          entries.get(k) match {
            case Some(flushedV) => flushedV != v // Keep if current pending value is different (newer)
            case None => true // Keep if not in the flushed batch
          }
        }
        buffered(hmap, newPending, flushing)
      case Close(replyTo) =>
        val lastFlush = if (hmap.nonEmpty) flushing.transformWith(_ => flush(hmap).logFailed()) else flushing
        lastFlush.onComplete(_ => replyTo ! Done)
        Behaviors.stopped
    }

    private def flush(hmap: Map[K, Option[V]]): Future[Unit] = Future {
      val toPut = hmap.iterator.collect { case (k, Some(v)) => k -> v }.toList
      val toDelete = hmap.iterator.collect { case (k, None) => k }.toList
      val putRes: Future[_] = if (toPut.nonEmpty) Try(kvstore.putAll(toPut)) else Future.successful(())
      val delRes: Future[_] = if (toDelete.nonEmpty) Try(kvstore.deleteAll(toDelete)) else Future.successful(())
      putRes.logFailed()
      delRes.logFailed()
      putRes.transformWith(_ => delRes).transform(_ => Success(()))
    }.flatten

    private def flushed(hmap: Map[K, Option[V]], pending: Map[K, Option[V]], flushing: Future[Unit], force: Boolean)(implicit context: ActorContext[Command]): Behavior[Command] = {
      if ((force || hmap.size >= bufferSize) && hmap.nonEmpty) {
        val newPending = pending ++ hmap
        val newFlushing = flushing.transformWith(_ => flush(hmap).logFailed())
        // Notify actor when this specific batch is done to clean up pending history
        context.pipeToSelf(newFlushing)(_ => FlushDone(hmap))
        buffered(Map.empty, newPending, newFlushing)
      } else {
        buffered(hmap, pending, flushing)
      }
    }

    private class InnerBufferedKVStore(actor: ActorRef[Command])(implicit system: ActorSystem[_]) extends BufferedKVStore[K, V] {
      @volatile private var closed = false

      CoordinatedShutdown(system).addTask(CustomCoordinatedShutdown.PhasePostBeforeServiceUnbind, s"$name closed") { () =>
        close()
      }

      def close(): Future[Done] = {
        if (closed) {
          Future.successful(Done)
        } else {
          closed = true
          actor.ask(Close(_))
        }
      }

      def put(k: K, v: V): Future[_] = {
        actor.ask(PutEntry(k, v, _))
      }

      def putAll(entries: Iterable[(K, V)]): Future[_] = {
        actor.ask(PutAllEntry(entries, _))
      }

      def delete(k: K): Future[_] = {
        actor.ask(DeleteEntry(k, _))
      }

      def deleteAll(keys: Iterable[K]): Future[_] = {
        actor.ask(DeleteAllEntry(keys, _))
      }

      def get(k: K): Future[Option[V]] = actor.ask(Get(k, _)).flatMap {
        case Some(x) => Future.successful(x)
        case None => kvstore.get(k)
      }
    }

    def apply()(implicit asyncActorBuilder: AsyncActorBuilder, system: ActorSystem[_]): Future[BufferedKVStore[K, V]] = {
      asyncActorBuilder.spawn(started, name).map(new InnerBufferedKVStore(_))
    }
  }

  def apply[K, V](kvstore: KVStore[K, V], bufferSize: Int, flushTimeout: FiniteDuration)(implicit ec: ExecutionContext, system: ActorSystem[_], asyncActorBuilder: AsyncActorBuilder): Future[BufferedKVStore[K, V]] = {
    val builder = new Builder[K, V](kvstore, bufferSize, flushTimeout)
    builder()
  }

}