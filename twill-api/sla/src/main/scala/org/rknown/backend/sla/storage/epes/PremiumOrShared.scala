package org.rknown.backend.sla.storage.epes

import org.apache.pekko.actor.typed.scaladsl.{AbstractBehavior, ActorContext, Behaviors}
import org.apache.pekko.actor.typed.{ActorRef, ActorSystem, Behavior}
import org.apache.pekko.pattern.StatusReply
import org.apache.pekko.util.Timeout
import org.rknown.backend.core.models.sla.{Entity, Sale, Subscription}
import org.rknown.backend.core.util.FutureOps.PimpedFuture
import org.rknown.backend.sla.storage.{EntityCountersDump, SlaMetadataProvider}
import org.rknown.backend.sla.storage.epes.EntityData._
import org.rknown.backend.sla.EntityCountersStorage

import scala.concurrent.{ExecutionContext, Future}
import scala.util.{Failure, Success, Try}

private[epes] class PremiumOrShared(entity: Entity, subscription: Subscription)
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

  private case class FetchedSharedOrPremium(entity: Try[Either[Entity, Option[Sale]]]) extends StateCommand

  context.pipeToSelf(
    metadataProvider.fetchSuperEntity(entity).flatMap {
      case Some(superUser) => EntityData.fetchSale(entity, subscription).map {
        case Some(sale) => if (sale.trialEnd.isDefined) Left(superUser) else Right(Some(sale))
        case None => Right(None)
      }
      case None => Future.successful(Right(None))
    }.logFailed()
  )(FetchedSharedOrPremium)

  def onMessage(msg: Command): Behavior[Command] = msg match {
    case EntityData.Timeout =>
      stopping = true
      Behaviors.same
    case EntityData.DeleteEntity =>
      while (buffer.nonEmpty) {
        context.self ! buffer.dequeue()
      }
      deleted(entity)
    case FetchedSharedOrPremium(Success(x)) =>
      while (buffer.nonEmpty) {
        context.self ! buffer.dequeue()
      }
      if (stopping) context.self ! EntityData.Timeout
      x match {
        case Left(superEntity) => new Shared(entity, superEntity, subscription)
        case Right(sale) => new Premium(entity, subscription, sale)
      }
    case FetchedSharedOrPremium(Failure(exception)) =>
      buffer.foreach(_.sender ! StatusReply.error(exception))
      Behaviors.stopped
    case x: StatusSender[_] =>
      buffer.enqueue(x)
      this
    case _ => Behaviors.unhandled
  }
}
