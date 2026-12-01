package org.rknown.backend.sla.storage

import org.rknown.backend.core.models.sla.{Entity, Restriction, Subscription, UsedUnits}
import org.rknown.backend.core.models.{Email, Hash, Id}
import org.rknown.backend.core.util.BasicExceptions.NotImplementedException
import org.rknown.backend.core.util.FutureOps.NoData
import org.rknown.backend.sla.Subscriptions
import org.rknown.backend.sql.dao.MetadataTables
import org.rknown.backend.sql.postgresql.{PgDatabase, PgProfile}

import scala.concurrent.{ExecutionContext, Future}

final class PostgreSqlSlaMetadataProvider(db: PgDatabase)(implicit ec: ExecutionContext) extends SlaMetadataProvider {

  import Hash.Provider._
  import PgProfile.api._

  private val PrivateMapsRestriction = Restriction.Id("privateMaps")
  private val WorkspacesRestriction = Restriction.Id("workspaces")

  private def databaseId(entity: Entity): Option[Long] = entity match {
    case Entity.User(id) => id.toNumber[Hash.Type.Uni].map(_.number)
    case Entity.Workspace(id) => id.toNumber[Hash.Type.Uni].map(_.number)
    case Entity.Graph(id) => id.toNumber[Hash.Type.Uni].map(_.number)
    case _: Entity.Ip => None
  }

  private def userEntity(id: Long): Entity.User = Entity.User(Id.Number(id).toName[Hash.Type.Uni])

  private def unsupported[T](operation: String): Future[T] = {
    Future.failed(NotImplementedException(s"$operation is not implemented by the PostgreSQL SLA metadata provider."))
  }

  def fetchEntity(email: Email): Future[Option[Entity.User]] = {
    val query = MetadataTables.users
      .filter(_.email === email.email)
      .map(_.id)
      .result
      .headOption

    db.run(query).map(_.map(userEntity))
  }

  def fetchEntities(emails: Iterable[Email]): Future[Set[Entity.User]] = {
    val normalizedEmails = emails.iterator.map(_.email).toSet
    if (normalizedEmails.isEmpty) {
      Future.successful(Set.empty)
    } else {
      val query = MetadataTables.users
        .filter(_.email.inSet(normalizedEmails))
        .map(_.id)
        .result

      db.run(query).map(_.iterator.map(userEntity).toSet)
    }
  }

  def fetchSubscription(entity: Entity): Future[Subscription] = entity match {
    case _: Entity.User =>
      databaseId(entity) match {
        case Some(userId) =>
          val query = MetadataTables.users
            .filter(_.id === userId)
            .map(_.subscription)
            .result
            .headOption

          db.run(query).map { storedSubscription =>
            storedSubscription.flatten
              .flatMap(value => Subscriptions.get(Subscription.Id(value)))
              .getOrElse(Subscriptions.defaultSubscription(entity))
          }
        case None => Future.successful(Subscriptions.defaultSubscription(entity))
      }
    case _ => Future.successful(Subscriptions.defaultSubscription(entity))
  }

  def fetchUsedUnits(entity: Entity, subUsers: Iterable[Email]): Future[Map[Restriction.Id, UsedUnits]] = entity match {
    case _: Entity.User =>
      databaseId(entity) match {
        case Some(userId) =>
          val personalGraphCount = MetadataTables.graphs
            .filter(graph => graph.ownerId === userId && graph.workspaceId.isEmpty)
            .length
            .result
          val ownedWorkspaceCount = MetadataTables.workspaces
            .filter(_.ownerId === userId)
            .length
            .result

          db.run(personalGraphCount.zip(ownedWorkspaceCount)).map { case (privateMaps, workspaces) =>
            Map(
              PrivateMapsRestriction -> UsedUnits.Credit(privateMaps.toDouble),
              WorkspacesRestriction -> UsedUnits.Credit(workspaces.toDouble)
            )
          }
        case None => Future.successful(zeroUserUsage)
      }
    case _: Entity.Workspace =>
      databaseId(entity) match {
        case Some(workspaceId) =>
          val graphCount = MetadataTables.graphs
            .filter(_.workspaceId === Option(workspaceId))
            .length
            .result

          db.run(graphCount).map(count => Map(PrivateMapsRestriction -> UsedUnits.Credit(count.toDouble)))
        case None => Future.successful(zeroWorkspaceUsage)
      }
    case _ => Future.successful(Map.empty)
  }

  def fetchEmail(entity: Entity): Future[Option[Email]] = entity match {
    case _: Entity.User =>
      databaseId(entity) match {
        case Some(userId) =>
          val query = MetadataTables.users
            .filter(_.id === userId)
            .map(_.email)
            .result
            .headOption

          db.run(query).map(_.map(Email(_)))
        case None => Future.successful(None)
      }
    case _ => Future.successful(None)
  }

  def fetchSubUsers(entity: Entity): Future[IndexedSeq[Email]] = Future.successful(IndexedSeq.empty)

  def fetchSuperEntity(entity: Entity): Future[Option[Entity]] = Future.successful(None)

  def putSubscription(entity: Entity, subscription: Subscription.Id): Future[NoData] = entity match {
    case _: Entity.User =>
      databaseId(entity) match {
        case Some(userId) =>
          val update = MetadataTables.users
            .filter(_.id === userId)
            .map(_.subscription)
            .update(Some(subscription.toString))

          db.run(update).map(_ => NoData)
        case None => Future.successful(NoData)
      }
    case _ => unsupported("Subscription persistence for non-user entities")
  }

  def deleteSubscription(entity: Entity): Future[NoData] = entity match {
    case _: Entity.User =>
      databaseId(entity) match {
        case Some(userId) =>
          val update = MetadataTables.users
            .filter(_.id === userId)
            .map(_.subscription)
            .update(None)

          db.run(update).map(_ => NoData)
        case None => Future.successful(NoData)
      }
    case _ => unsupported("Subscription deletion for non-user entities")
  }

  def createLifetimeCode(subscription: Subscription.Id): Future[String] = unsupported("Lifetime-code persistence")

  private def zeroUserUsage: Map[Restriction.Id, UsedUnits] = Map(
    PrivateMapsRestriction -> UsedUnits.Credit(0.0),
    WorkspacesRestriction -> UsedUnits.Credit(0.0)
  )

  private def zeroWorkspaceUsage: Map[Restriction.Id, UsedUnits] = Map(
    PrivateMapsRestriction -> UsedUnits.Credit(0.0)
  )
}
