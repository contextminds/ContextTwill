package org.rknown.backend.sla.storage.epes

import org.apache.pekko.actor.typed.{ActorRef, ActorSystem, Behavior}
import org.apache.pekko.actor.typed.scaladsl.{AbstractBehavior, ActorContext, Behaviors}
import org.apache.pekko.pattern.StatusReply
import org.apache.pekko.util.Timeout
import org.rknown.backend.core.models.sla.{Entity, EntityCounters, Subscription}
import org.rknown.backend.sla.EntityCountersStorage
import org.rknown.backend.sla.storage.epes.EntityData._
import org.rknown.backend.core.util.FutureOps.PimpedFuture
import org.rknown.backend.sla.storage.{EntityCountersDump, SlaMetadataProvider}

import scala.concurrent.{ExecutionContext, Future}
import scala.util.{Failure, Success, Try}

private[epes] class FreeOrShared(entity: Entity, subscription: Subscription)
                                (implicit context: ActorContext[Command],
                                 ec: ExecutionContext,
                                 system: ActorSystem[_],
                                 metadataProvider: SlaMetadataProvider,
                                 timeout: Timeout,
                                 cache: ActorRef[Cache.Command],
                                 ecd: EntityCountersDump,
                                 storage: EntityCountersStorage) extends AbstractBehavior[Command](context) {
  private val buffer = collection.mutable.Queue.empty[StatusSender[_]]
  private var stopping = false

  private case class FetchedSharedOrFree(entity: Try[Either[Entity, EntityCounters]]) extends StateCommand

  context.pipeToSelf(
    metadataProvider.fetchSuperEntity(entity)
      .flatMap(_.map(x => Future.successful(Left(x))).getOrElse(fetchUsedUnits(entity, subscription, Nil).map(Right(_))))
      .logFailed()
  )(FetchedSharedOrFree)

  def onMessage(msg: Command): Behavior[Command] = msg match {
    case EntityData.Timeout =>
      stopping = true
      Behaviors.same
    case EntityData.DeleteEntity =>
      while (buffer.nonEmpty) {
        context.self ! buffer.dequeue()
      }
      deleted(entity)
    case FetchedSharedOrFree(Success(x)) =>
      while (buffer.nonEmpty) {
        context.self ! buffer.dequeue()
      }
      if (stopping) context.self ! EntityData.Timeout
      x match {
        case Left(superEntity) => new Shared(entity, superEntity, subscription)
        case Right(entityCounters) => new Free(entity, entityCounters)
      }
    case FetchedSharedOrFree(Failure(exception)) =>
      buffer.foreach(_.sender ! StatusReply.error(exception))
      Behaviors.stopped
    case x: StatusSender[_] =>
      buffer.enqueue(x)
      this
    case _ => Behaviors.unhandled
  }
}
