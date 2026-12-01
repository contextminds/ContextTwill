package org.rknown.backend.sla.storage

import org.apache.pekko.Done
import org.rknown.backend.core.models.Email
import org.rknown.backend.core.models.sla.{Entity, EntityCounters, Sale, Subscription}
import org.rknown.backend.core.util.FutureOps.NoData

import scala.concurrent.Future

trait EntityStorage {
  def entityCounters(entity: Entity): Future[EntityCounters]

  def sale(entity: Entity): Future[Option[Sale]]

  def superEntity(entity: Entity): Future[Option[Entity]]

  def accumulate(entity: Entity)(f: EntityCounters => EntityCounters): Future[EntityCounters]

  def putSubscription(entity: Entity, subscription: Subscription.Id): Future[NoData]

  def deleteSubscription(entity: Entity): Future[NoData]

  def revalidate(entities: Iterable[Email]): Future[NoData]

  def revalidateEntities(entities: Iterable[Entity]): Future[NoData]

  def deleteEntity(entity: Entity): Unit

  def persistAll(): Future[Done]
}

object EntityStorage {

  implicit class PimpedEntityForEntityStorageOps(val entity: Entity) extends AnyVal {
    def entityCounters(implicit es: EntityStorage): Future[EntityCounters] = es.entityCounters(entity)

    def sale(implicit es: EntityStorage): Future[Option[Sale]] = es.sale(entity)

    def superEntity(implicit es: EntityStorage): Future[Option[Entity]] = es.superEntity(entity)

    def accumulate(f: EntityCounters => EntityCounters)(implicit es: EntityStorage): Future[EntityCounters] = es.accumulate(entity)(f)

    def putSubscription(subscription: Subscription.Id)(implicit es: EntityStorage): Future[NoData] = es.putSubscription(entity, subscription)

    def deleteSubscription()(implicit es: EntityStorage): Future[NoData] = es.deleteSubscription(entity)

    def deleteEntity()(implicit es: EntityStorage): Unit = es.deleteEntity(entity)
  }

}