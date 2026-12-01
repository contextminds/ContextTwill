package org.rknown.backend.api.utils

import org.apache.pekko.NotUsed
import org.apache.pekko.actor.typed.ActorSystem
import org.apache.pekko.stream.scaladsl.{Sink, Source}
import org.rknown.backend.api.models.SubscriptionDetail
import org.rknown.backend.api.utils.Sla.PimpedEventRestrictions
import org.rknown.backend.core.models.sla._
import org.rknown.backend.core.models.{Email, Graph, User, Workspace}
import org.rknown.backend.core.pekko.actor.Cache
import org.rknown.backend.core.proto.CommonFormats._
import org.rknown.backend.core.proto.ProtoConversions.PimpedModelForProto
import org.rknown.backend.core.proto.SlaFormats._
import org.rknown.backend.core.protobuf.services._
import org.rknown.backend.core.util.FutureOps.{NoData, PimpedFuture}
import org.rknown.backend.core.{Conf, protobuf}

import scala.concurrent.duration.{DurationInt, FiniteDuration}
import scala.concurrent.{ExecutionContext, Future}
import scala.language.postfixOps

class Sla(slaServiceClient: SlaServiceClient)(implicit ec: ExecutionContext, system: ActorSystem[_]) {

  sla =>

  private lazy val cachingOn = Conf[Boolean]("cm.api.caching").value
  private lazy val trialDays = Conf[Int]("cm.sla.trial.days").value
  private lazy val trialSubscription = Conf[String]("cm.sla.trial.subscription").value
//  private lazy val checkoutSuccessUrl = Conf[String]("cm.sla.checkout.success-url").value
//  private lazy val checkoutCancelUrl = Conf[String]("cm.sla.checkout.cancel-url").value
//  private lazy val subscriptionPortalReturnUrl = Conf[String]("cm.sla.portal.return-url").value

  private val cache = {
    val cache = new Cache[Event, Option[Restriction.FixedLimit]] {
      override val defaultLifetime: FiniteDuration = 10 minutes
    }
    cache.startCleaner()
    cache
  }

  private def commit(event: Event): Unit = {
    slaServiceClient.eventPerformed(event.toProto).logFailed()
  }

  class EventTransaction(val restrictions: Seq[EventRestriction], val isValid: Boolean, event: Event) {
    def commit(): Unit = sla.commit(event)

    def commit(delta: Double, deltas: Double*): Unit = sla.commit(event.copy(deltas = (delta +: deltas).toIndexedSeq))

    def fixedLimit: Option[Restriction.FixedLimit] = restrictions.fixedLimit
  }

  private def prepareSla(event: Event, forced: Boolean): Future[(protobuf.models.sla.Event, EventTransaction)] = {
    val eventMessage = event.toProto
    slaServiceClient.askForEvent(eventMessage).flatMap { askForEventReply =>
      val eventTransaction = new EventTransaction(askForEventReply.eventRestrictions.fromProto[Seq[EventRestriction]], askForEventReply.isValid, event)
      if (forced) {
        Future.successful(eventMessage -> eventTransaction)
      } else {
        eventTransaction.restrictions.find(!_.isValid).fold(Future.successful(eventMessage -> eventTransaction))(x => Future.failed(QuotaExceeded(x.id -> x.restriction)))
      }
    }
  }

  def prepare[T](event: Event, commit: Boolean = true, forced: Boolean = false)(f: EventTransaction => Future[T]): Future[() => Future[T]] = {
    prepareSla(event, forced).map { case (eventMessage, eventTransaction) =>
      () => {
        val res = f(eventTransaction)
        if (commit) {
          res.foreach(_ => slaServiceClient.eventPerformed(eventMessage).logFailed())
        }
        res
      }
    }
  }

  /**
    *
    * @param event  event task with deltas for SLA
    * @param commit ask for event perform, if the event is performed then the accumulation is automaticaly performed if commit = true
    * @param forced event is always performed
    * @param f      event task
    * @tparam T result type
    * @return It returns QuotaExceeded if forced = false and the event can not be performed
    */
  def apply[T](event: Event, commit: Boolean = true, forced: Boolean = false)(f: EventTransaction => Future[T]): Future[T] = {
    prepare(event, commit, forced)(f).flatMap(_.apply())
  }

  def stream[T](event: Event, commit: Boolean = true, forced: Boolean = false)(f: EventTransaction => Source[T, NotUsed]): Source[T, NotUsed] = {
    Source.futureSource(prepareSla(event, forced).map { case (eventMessage, eventTransaction) =>
      val source = f(eventTransaction)
      if (commit) {
        source.alsoToMat(Sink.ignore)((_, done) => done.foreach(_ => slaServiceClient.eventPerformed(eventMessage).logFailed()))
      } else {
        source
      }
    }).mapMaterializedValue(_ => NotUsed)
  }

  def subscription(entity: Entity): Future[SubscriptionDetail] = {
    slaServiceClient.subscription(entity.toProto.asMessage).map(x => SubscriptionDetail(x.entityCounters.fromProto, x.sale.fromProto, x.superEntity.fromProto[Option[Entity]]))
  }

  def fixedLimit(event: Event): Future[Option[Restriction.FixedLimit]] = {
    cache.get(event) match {
      case Some(x) => Future.successful(x)
      case None =>
        val res = slaServiceClient.askForEvent(event.toProto).map(_.eventRestrictions.fromProto[Seq[EventRestriction]].fixedLimit)
        if (cachingOn) res.foreach(cache.putIfAbsent(event, _))
        res
    }
  }

  def purchase(email: Email, subscription: String, ended: Boolean): Future[NoData] = slaServiceClient.purchase(PurchaseRequest(email.email, subscription, ended)).map(_ => NoData)

  def registerUserAndStartTrial(email: Email): Future[NoData] = slaServiceClient.register(RegisterRequest(email.email, trialSubscription, trialDays)).map(_ => NoData)

  def revalidate(emails: Iterable[Email]): Future[NoData] = slaServiceClient.revalidate(RevalidateRequest(emails.view.map(_.email).toSeq)).map(_ => NoData)

  def deleteEntity(graph: Graph): Future[NoData] = graph.futureId1.flatMap(id => slaServiceClient.deleteEntity(Entity.Graph(id).toProto.asMessage)).map(_ => NoData)

  def deleteEntity(user: User): Future[NoData] = user.futureId1.flatMap(id => slaServiceClient.deleteEntity(Entity.User(id).toProto.asMessage)).map(_ => NoData)

  def deleteEntity(workspace: Workspace): Future[NoData] = workspace.futureId1.flatMap(id => slaServiceClient.deleteEntity(Entity.Workspace(id).toProto.asMessage)).map(_ => NoData)
}

object Sla {

  /*implicit class PimpedFutureForSla[T](val future: Future[T]) extends AnyVal {
    def slaCommit(event: Event)(implicit sla: Sla, ec: ExecutionContext): Future[T] = {
      future.foreach(_ => sla.commit(event))
      future
    }

    def slaCommit(f: T => Event)(implicit sla: Sla, ec: ExecutionContext): Future[T] = {
      future.foreach(x => sla.commit(f(x)))
      future
    }
  }*/

  implicit class PimpedEventRestrictions(val eventRestrictions: Seq[EventRestriction]) extends AnyVal {
    def fixedLimit: Option[Restriction.FixedLimit] = eventRestrictions.iterator.map(_.restriction).collectFirst {
      case x: Restriction.FixedLimit => x
    }
  }

}