package org.rknown.backend.api.utils

import org.apache.pekko
import org.apache.pekko.actor.Scheduler
import org.apache.pekko.actor.typed.scaladsl.AskPattern.{Askable, schedulerFromActorSystem}
import org.apache.pekko.actor.typed.scaladsl.Behaviors
import org.apache.pekko.actor.typed.scaladsl.adapter._
import org.apache.pekko.actor.typed.{ActorRef, ActorSystem, Behavior}
import org.apache.pekko.stream.BufferOverflowException
import org.apache.pekko.util.Timeout
import org.rknown.backend.core.pekko.actor.{ActorBuilder, ActorHub}
import org.rknown.backend.core.models.dataversions.Revisioned
import org.rknown.backend.core.util.FutureOps.NoData

import java.util.concurrent.TimeoutException
import scala.concurrent.duration.DurationInt
import scala.concurrent.{ExecutionContext, Future, Promise}
import scala.language.postfixOps

trait Revisioning[K] {
  def transaction[T](id: K, revision: Long, forced: Boolean)(f: => Future[T]): Future[Revisioned[T]]

  def revisioned[T](id: K)(f: => Future[T]): Future[Revisioned[T]]

  def reset(id: K): Unit
}

object Revisioning {

  private sealed trait Command

  private final case class Transaction(task: () => Future[Any], replyTo: ActorRef[Future[Any]]) extends Command

  private case object ProcessNext extends Command

  private final case class QueuedTransaction(task: () => Future[Any], promise: Promise[Any])

  private def serializedTransactions(capacity: Int)(implicit ec: ExecutionContext): Behavior[Command] = Behaviors.setup[Command] { context =>
    val queue = collection.mutable.Queue.empty[QueuedTransaction]
    var firstStart = true

    def processTransaction(tx: QueuedTransaction): Unit = Future {
      tx.task()
    }.flatten.onComplete { x =>
      tx.promise.complete(x)
      context.self ! ProcessNext
    }

    Behaviors.receiveMessage[Command] {
      case tx: Transaction =>
        if (queue.length >= capacity) {
          tx.replyTo ! Future.failed(BufferOverflowException("Too many waiting processes in queue."))
          Behaviors.same
        } else {
          val promise = Promise[Any]()
          queue.enqueue(QueuedTransaction(tx.task, promise))
          if (firstStart) {
            firstStart = false
            context.self ! ProcessNext
          }
          tx.replyTo ! promise.future
          Behaviors.same
        }
      case ProcessNext =>
        if (queue.isEmpty) {
          Behaviors.stopped
        } else {
          processTransaction(queue.dequeue())
          Behaviors.same
        }
    }
  }

  private class SerializedRevisioning[K](hub: ActorRef[ActorHub.Command[NoData, Command]], revisioning: Revisioning[K])(implicit system: ActorSystem[_], ec: ExecutionContext, timeout: Timeout, idToString: K => String) extends Revisioning[K] {
    private val taskTimeout = timeout

    def transaction[T](id: K, revision: Long, forced: Boolean)(f: => Future[T]): Future[Revisioned[T]] = {
      implicit val timeout: Timeout = 1 second;
      implicit val scheduler: Scheduler = system.scheduler.toClassic
      pekko.pattern.retry(() => hub.askWithStatus(ActorHub.Command.getOrCreate[NoData, Command](id, NoData)), 3, timeout.duration).flatMap { revisioningActor =>
        revisioningActor.ask[Future[Revisioned[T]]](replyTo => Transaction(() => revisioning.transaction(id, revision, forced)(f), replyTo.unsafeUpcast[Any]))
      }.flatMap { taskResult =>
        Future.firstCompletedOf(Iterator(taskResult, pekko.pattern.after[Revisioned[T]](taskTimeout.duration)(Future.failed[Revisioned[T]](new TimeoutException(s"Serialized revisioning task timeout exception (ID: ${idToString(id)}, revision: $revision, forced: $forced).")))))
      }
    }

    def revisioned[T](id: K)(f: => Future[T]): Future[Revisioned[T]] = revisioning.revisioned(id)(f)

    def reset(id: K): Unit = revisioning.reset(id)
  }

  def serialized[K](revisioning: Revisioning[K], capacity: Int)(implicit system: ActorSystem[_], ec: ExecutionContext, timeout: Timeout, actorBuilder: ActorBuilder, idToString: K => String): Revisioning[K] = {
    new SerializedRevisioning[K](
      actorBuilder.spawn(ActorHub[NoData, Command](_ => serializedTransactions(capacity))),
      revisioning
    )
  }

}
