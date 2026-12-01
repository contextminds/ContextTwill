package org.rknown.backend.sla.storage

import org.rknown.backend.core.models.Email
import org.rknown.backend.core.models.sla.{Entity, Restriction, Subscription, UsedUnits}
import org.rknown.backend.core.util.FutureOps.NoData

import scala.concurrent.Future

trait SlaMetadataProvider {
  def fetchEntity(email: Email): Future[Option[Entity.User]]

  def fetchEntities(emails: Iterable[Email]): Future[Set[Entity.User]]

  def fetchSubscription(entity: Entity): Future[Subscription]

  def fetchUsedUnits(entity: Entity, subUsers: Iterable[Email]): Future[Map[Restriction.Id, UsedUnits]]

  def fetchEmail(entity: Entity): Future[Option[Email]]

  def fetchSubUsers(entity: Entity): Future[IndexedSeq[Email]]

  def fetchSuperEntity(entity: Entity): Future[Option[Entity]]

  def putSubscription(entity: Entity, subscription: Subscription.Id): Future[NoData]

  def deleteSubscription(entity: Entity): Future[NoData]

  def createLifetimeCode(subscription: Subscription.Id): Future[String]
}
