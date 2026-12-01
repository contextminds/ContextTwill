package org.rknown.backend.sla.storage.epes

import org.apache.pekko.Done
import org.apache.pekko.actor.typed._
import org.apache.pekko.util.Timeout
import org.rknown.backend.core.models.Email
import org.rknown.backend.core.models.sla.{Entity, EntityCounters, Sale, Subscription}
import org.rknown.backend.core.pekko.actor.ActorBuilder
import org.rknown.backend.core.util.FutureOps.{NoData, PimpedFuture}
import org.rknown.backend.core.util.{BasicFunctions, FutureOps}
import org.rknown.backend.sla.storage.{EntityCountersDump, EntityStorage, SlaMetadataProvider}
import org.rknown.backend.sla.EntityCountersStorage

import scala.concurrent.duration.DurationInt
import scala.concurrent.{ExecutionContext, Future}
import scala.language.postfixOps

class EventuallyPersistentEntityStorage(implicit ec: ExecutionContext,
                                        system: ActorSystem[_],
                                        metadataProvider: SlaMetadataProvider,
                                        actorBuilder: ActorBuilder,
                                        ecd: EntityCountersDump,
                                        storage: EntityCountersStorage) extends EntityStorage {

  private implicit val timeout: Timeout = 1 minute
  private implicit val cache: ActorRef[Cache.Command] = actorBuilder.spawn(Cache(), s"Cache-${BasicFunctions.randomString(5)}")

  def persistAll(): Future[Done] = Cache.persistAll()

  def deleteEntity(entity: Entity): Unit = Cache.get(entity).logFailed().foreach(_ ! EntityData.DeleteEntity)

  def superEntity(entity: Entity): Future[Option[Entity]] = {
    Cache.get(entity).flatMap { implicit entityData =>
      EntityData.getSuperEntity
    }
  }

  def entityCounters(entity: Entity): Future[EntityCounters] = {
    Cache.get(entity).flatMap { implicit entityData =>
      EntityData.getEntityCounters
    }
  }

  def sale(entity: Entity): Future[Option[Sale]] = {
    Cache.get(entity).flatMap { implicit entityData =>
      EntityData.getSale
    }
  }

  def accumulate(entity: Entity)(f: EntityCounters => EntityCounters): Future[EntityCounters] = {
    Cache.get(entity).flatMap { implicit entityData =>
      def accumulateAtomically(entityCounters: EntityCounters): Future[EntityCounters] = {
        val accumulatedData = f(entityCounters)
        EntityData.accumulate(entityCounters, accumulatedData, sharedOnly = false).flatMap {
          case Some(entityCounters) => accumulateAtomically(entityCounters)
          case None => Future.successful(accumulatedData)
        }
      }

      EntityData.getEntityCounters.flatMap(accumulateAtomically)
    }
  }

  def putSubscription(entity: Entity, subscription: Subscription.Id): Future[FutureOps.NoData] = {
    metadataProvider.putSubscription(entity, subscription).map { result =>
      Cache.remove(entity)
      result
    }
  }

  def deleteSubscription(entity: Entity): Future[FutureOps.NoData] = {
    metadataProvider.deleteSubscription(entity).map { result =>
      Cache.remove(entity)
      result
    }
  }

  def revalidate(entities: Iterable[Email]): Future[FutureOps.NoData] = {
    metadataProvider.fetchEntities(entities).flatMap(revalidateEntities)
    Future.successful(NoData)
  }

  def revalidateEntities(entities: Iterable[Entity]): Future[NoData] = {
    entities.foreach(Cache.remove)
    Future.successful(NoData)
  }
}
