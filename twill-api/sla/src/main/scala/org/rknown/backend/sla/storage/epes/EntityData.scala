package org.rknown.backend.sla.storage.epes

import org.apache.pekko.Done
import org.apache.pekko.actor.typed.scaladsl.AskPattern._
import org.apache.pekko.actor.typed.scaladsl.Behaviors
import org.apache.pekko.actor.typed.{ActorRef, ActorSystem, Behavior}
import org.apache.pekko.pattern.StatusReply
import org.apache.pekko.util.Timeout
import org.rknown.backend.core.Conf
import org.rknown.backend.core.models.Email
import org.rknown.backend.core.models.sla._
import org.rknown.backend.core.pekko.actor.ActorRefOps.PimpedActorRefWithStatusSender
import org.rknown.backend.core.util.BasicExceptions.ValidationException
import org.rknown.backend.core.util.FutureOps.PimpedFuture
import org.rknown.backend.core.util.TypedKeyMap
import org.rknown.backend.sla.EntityCountersStorage
import org.rknown.backend.sla.storage.{EntityCountersDump, SlaMetadataProvider}

import scala.concurrent.duration.{DurationInt, FiniteDuration}
import scala.concurrent.{ExecutionContext, Future}
import scala.language.postfixOps
import scala.util.{Failure, Success, Try}

private[epes] object EntityData {
  sealed trait Data extends TypedKeyMap.Value {
    def companion: TypedKeyMap.Key[Data]
  }

  case class EntityCountersData(privateEntityCounters: EntityCounters, sharedEntityCounters: Option[EntityCounters]) extends Data {
    lazy val merged: EntityCounters = EntityCounters(privateEntityCounters.subscription, sharedEntityCounters.foldLeft(privateEntityCounters.counters)(_ ++ _.counters))

    def companion: EntityCountersData.type = EntityCountersData
  }

  case object EntityCountersData extends TypedKeyMap.Key[EntityCountersData]

  case class SaleData(sale: Option[Sale]) extends Data {
    def companion: SaleData.type = SaleData
  }

  case object SaleData extends TypedKeyMap.Key[SaleData]

  case class SubUsersData(subUsers: Set[Email]) extends Data {
    def companion: SubUsersData.type = SubUsersData
  }

  case object SubUsersData extends TypedKeyMap.Key[SubUsersData]

  sealed trait Command

  sealed trait StatusSender[T] extends Command {
    def sender: ActorRef[StatusReply[T]]
  }

  case object Timeout extends Command

  case class Accumulate(oldData: EntityCounters, newData: EntityCounters, sharedOnly: Boolean, sender: ActorRef[StatusReply[Option[EntityCounters]]]) extends StatusSender[Option[EntityCounters]]

  case class GetEntityCounters(sender: ActorRef[StatusReply[EntityCounters]]) extends StatusSender[EntityCounters]

  case class GetSale(sender: ActorRef[StatusReply[Option[Sale]]]) extends StatusSender[Option[Sale]]

  case class GetSubUsers(sender: ActorRef[StatusReply[Set[Email]]]) extends StatusSender[Set[Email]]

  case class GetSuperEntity(sender: ActorRef[StatusReply[Option[Entity]]]) extends StatusSender[Option[Entity]]

  case object DeleteEntity extends Command

  case class PersistAndStop(sender: ActorRef[StatusReply[Done]]) extends StatusSender[Done]

  private case object Stop extends Command

  private case class FetchedSubscription(subscription: Try[Subscription]) extends Command

  trait StateCommand extends Command

  private[epes] def fetchUsedUnits(entity: Entity,
                                   subscription: Subscription,
                                   subUsers: Iterable[Email])(
                                    implicit metadataProvider: SlaMetadataProvider,
                                    ec: ExecutionContext,
                                    storage: EntityCountersStorage
                                  ): Future[EntityCounters] = {
    metadataProvider.fetchUsedUnits(entity, subUsers).flatMap { fetchedUsedUnits =>
      storage.get(entity).map {
        case Some(usedUnits) =>
          val merged = usedUnits.iterator.foldLeft(fetchedUsedUnits) { case (res, (id, usedUnits)) =>
            if (res.contains(id)) res else res + (id -> usedUnits)
          }
          EntityCounters(subscription, merged)
        case None => EntityCounters(subscription, fetchedUsedUnits)
      }
    }
  }

  private[epes] def deleted(entity: Entity)(implicit storage: EntityCountersStorage, ec: ExecutionContext): Behavior[Command] = Behaviors.setup[Command] { context =>
    val deleted = storage.delete(entity).map(_ => Done).logFailed()
    context.pipeToSelf(deleted)(_ => Stop)
    Behaviors.receiveMessage[Command] {
      case x: PersistAndStop =>
        x.sender.completeWith(deleted)
        Behaviors.same
      case sender: StatusSender[_] =>
        sender.sender ! StatusReply.error(ValidationException("EntityDeleted", "Entity has been deleted."))
        Behaviors.same
      case Stop => Behaviors.stopped
      case _ => Behaviors.same
    }
  }

  private[epes] def persisted(entity: Entity, counters: Map[Restriction.Id, UsedUnits])(implicit storage: EntityCountersStorage, ec: ExecutionContext): Behavior[Command] = Behaviors.setup[Command] { context =>
    val persisted = storage.put(entity, counters).map(_ => Done).logFailed()
    context.pipeToSelf(persisted)(_ => Stop)
    Behaviors.receiveMessage[Command] {
      case x: PersistAndStop =>
        x.sender.completeWith(persisted)
        Behaviors.same
      case sender: StatusSender[_] =>
        sender.sender ! StatusReply.error(ValidationException("EntityPersisting", "Entity is persisting."))
        Behaviors.same
      case Stop => Behaviors.stopped
      case _ => Behaviors.same
    }
  }

  private[epes] def fetchSale(entity: Entity, subscription: Subscription): Future[Option[Sale]] = Future.successful(None)

  def apply(entity: Entity)(implicit ec: ExecutionContext,
                            system: ActorSystem[_],
                            metadataProvider: SlaMetadataProvider,
                            cache: ActorRef[Cache.Command],
                            timeout: Timeout,
                            ecd: EntityCountersDump,
                            storage: EntityCountersStorage): Behavior[Command] = Behaviors.setup[Command] { implicit context =>
    context.setReceiveTimeout(2 hours, Timeout)
    Behaviors.withTimers { timer =>
      timer.startSingleTimer(Timeout, Conf[FiniteDuration]("cm.sla.counters-life-time").value)
      //first of all we need to fetch subscription of the entity from the disk
      context.pipeToSelf(metadataProvider.fetchSubscription(entity).logFailed())(FetchedSubscription)
      val buffer = collection.mutable.Queue.empty[StatusSender[_]]
      var stopping = false
      Behaviors.receiveMessagePartial {
        //entity data is always removed from the cache after 1 day. Then all data must be revalidated from persisted storages.
        case Timeout =>
          stopping = true
          Behaviors.same
        case DeleteEntity =>
          while (buffer.nonEmpty) {
            context.self ! buffer.dequeue()
          }
          deleted(entity)
        //once subscription is fetched we go to the other state with regard to the subscription FreeOrShared or Premium.
        case FetchedSubscription(Success(subscription)) =>
          while (buffer.nonEmpty) {
            context.self ! buffer.dequeue()
          }
          if (stopping) context.self ! Timeout
          if (Iterator("free", "anon", "graphBasic").contains(subscription.id.toString)) {
            new FreeOrShared(entity, subscription)
          } else {
            new PremiumOrShared(entity, subscription)
          }
        //failed fetching - all waiting requests are also failed
        case FetchedSubscription(Failure(exception)) =>
          buffer.foreach(_.sender ! StatusReply.error(exception))
          Behaviors.stopped
        //all getting data requests are queued and waiting for loading data from the disk
        case x: StatusSender[_] =>
          buffer.enqueue(x)
          Behaviors.same
      }
    }
  }

  def getSubUsers(implicit actorRef: ActorRef[Command], system: ActorSystem[_], timeout: Timeout): Future[Set[Email]] = actorRef.askWithStatus(GetSubUsers)

  def getSuperEntity(implicit actorRef: ActorRef[Command], system: ActorSystem[_], timeout: Timeout): Future[Option[Entity]] = actorRef.askWithStatus(GetSuperEntity)

  def getEntityCounters(implicit actorRef: ActorRef[Command], system: ActorSystem[_], timeout: Timeout): Future[EntityCounters] = actorRef.askWithStatus(GetEntityCounters)

  def getSale(implicit actorRef: ActorRef[Command], system: ActorSystem[_], timeout: Timeout): Future[Option[Sale]] = actorRef.askWithStatus(GetSale)

  def accumulate(oldData: EntityCounters, newData: EntityCounters, sharedOnly: Boolean)(implicit actorRef: ActorRef[Command], system: ActorSystem[_], timeout: Timeout): Future[Option[EntityCounters]] = actorRef.askWithStatus(Accumulate(oldData, newData, sharedOnly, _))

  def persistAndStop(implicit actorRef: ActorRef[Command], system: ActorSystem[_], timeout: Timeout): Future[Done] = actorRef.askWithStatus(PersistAndStop)
}
