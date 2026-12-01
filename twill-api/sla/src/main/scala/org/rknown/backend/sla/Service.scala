package org.rknown.backend.sla

import com.google.protobuf.empty.Empty
import io.grpc.Status
import org.apache.pekko.actor.typed.ActorSystem
import org.apache.pekko.grpc.scaladsl.Metadata
import org.rknown.backend.core.models.sla._
import org.rknown.backend.core.models.{Email, sla}
import org.rknown.backend.core.pekko.{ExecutionContexts, LocalSerialProcessor}
import org.rknown.backend.core.proto.CommonFormats._
import org.rknown.backend.core.proto.GrpcStatus.PimpedStatus
import org.rknown.backend.core.proto.ProtoConversions._
import org.rknown.backend.core.proto.SlaFormats._
import org.rknown.backend.core.protobuf
import org.rknown.backend.core.protobuf.models.sla.{EntityCounters, EntityMessage, Event}
import org.rknown.backend.core.protobuf.services._
import org.rknown.backend.core.util.FutureOps.{FutureOption, NoData, PimpedFuture}
import org.rknown.backend.core.util.SerialProcessor
import org.rknown.backend.sla.event.EventOps._
import org.rknown.backend.sla.storage.EntityStorage.PimpedEntityForEntityStorageOps
import org.rknown.backend.sla.storage.{EntityStorage, SlaMetadataProvider}

import scala.concurrent.duration.DurationInt
import scala.concurrent.{ExecutionContext, Future}
import scala.language.postfixOps

class Service(implicit exc: ExecutionContexts,
              system: ActorSystem[_],
              metadataProvider: SlaMetadataProvider,
              entityStorage: EntityStorage) extends SlaServicePowerApi {

  private implicit val ec: ExecutionContext = exc[ExecutionContexts.Background]
  private implicit val serialProcessor: SerialProcessor = new LocalSerialProcessor

  private def accumulateAtomically(entity: Entity, accumulatedUnits: Iterable[(Restriction.Id, AccumulatedUnits)]): Future[sla.EntityCounters] = {
    entity.accumulate { entityCounters =>
      accumulatedUnits.iterator.foldLeft(entityCounters) { case (entityCounters, (restrictionId, accumulatedUnits)) =>
        entityCounters.accumulate(restrictionId, accumulatedUnits)
      }
    }
  }

  def subscription(in: EntityMessage, metadata: Metadata): Future[SubscriptionReply] = {
    val entity = in.toEntity.fromProto[Entity]
    (for {
      entityCounters <- entity.entityCounters
      sale <- entity.sale
      superEntity <- entity.superEntity
    } yield {
      SubscriptionReply(sale.toProto, Option(entityCounters).toProto, superEntity.toProto[protobuf.models.sla.Entity])
    }).toProtoIn(x => x)
  }

  def restrictions(in: EntityMessage, metadata: Metadata): Future[EntityCounters] = {
    Status.INTERNAL.handle(in.toEntity.fromProto[Entity].entityCounters.toProto)
  }

  def accumulate(in: AccumulateRequest, metadata: Metadata): Future[Empty] = {
    val entity = in.entity.fromProto[Entity]
    val accumulatedUnits = in.accumulatedUnits.fromProto[Map[Restriction.Id, AccumulatedUnits]]
    Future {
      accumulateAtomically(entity, accumulatedUnits).logFailed()
    }
    Future.successful(Empty())
  }

  def askForEvent(in: Event, metadata: Metadata): Future[AskForEventReply] = {
    in.fromProto.eventRestrictions(_.entityCounters).toProtoIn(eventRestrictions => AskForEventReply(eventRestrictions.forall(_.isValid), eventRestrictions.toProto))
  }

  def eventPerformed(in: Event, metadata: Metadata): Future[Empty] = {
    val event = Status.INVALID_ARGUMENT.handle(in.fromProto)
    Future {
      accumulateAtomically(event.entity, event.accumulatedUnits).logFailed()
    }
    Future.successful(Empty())
  }

  def purchase(in: PurchaseRequest, metadata: Metadata): Future[Empty] = {
    (for {
      entity <- FutureOption(metadataProvider.fetchEntity(in.email))
      subscription <- FutureOption.opt(Subscriptions.get(Subscription.Id(in.subscription)))
      entitySubscription <- FutureOption.some(entity.entityCounters.map(_.subscription))
    } yield {
      if (in.ended) {
        if (entitySubscription.id == subscription.id) {
          FutureOption.some(entity.deleteSubscription())
        } else {
          FutureOption.opt(None)
        }
      } else {
        FutureOption.some(entity.putSubscription(subscription.id))
      }
    }).flatten.future.map(_.getOrElse(NoData)).toProto
  }

  def revalidate(in: RevalidateRequest, metadata: Metadata): Future[Empty] = {
    Future {
      entityStorage.revalidate(in.entities.view.map(Email(_))).logFailed()
    }
    Future.successful(Empty())
  }

  def register(in: RegisterRequest, metadata: Metadata): Future[Empty] = Status.INTERNAL.handle {
    SerialProcessor(s"register:${in.email}", 1 minute) {
      val email = Email(in.email)
      (for {
        entity <- FutureOption(metadataProvider.fetchEntity(email))
        subscription <- FutureOption.some(entity.entityCounters.map(_.subscription)) if subscription.id.toString == "free"
        isShared <- FutureOption.some(entity.superEntity.map(_.isDefined)) if !isShared
        saleIsEmpty <- FutureOption.some(entity.sale.map(_.isEmpty)) if saleIsEmpty
        desiredSubscription <- FutureOption.opt(Subscriptions.get(Subscription.Id(in.subscription)))
      } yield {
        FutureOption.some(entity.putSubscription(desiredSubscription.id))
      }).flatten.future.map(_.getOrElse(NoData)).toProto
    }
  }

  def cancelAllSubscriptions(in: CancelAllSubscriptionsRequest, metadata: Metadata): Future[Empty] = {
    val email: Email = in.email
    val res: Future[NoData] = for {
      entity <- FutureOption(metadataProvider.fetchEntity(email))
      _ <- FutureOption.some(entity.deleteSubscription())
      /*_ <- FutureOption.some(email.cancelAllRemoteSubscriptions())*/
    } yield {
      NoData
    }
    res.toProto
  }

  def deleteEntity(in: EntityMessage, metadata: Metadata): Future[Empty] = {
    Status.INTERNAL.handle {
      in.toEntity.fromProto[Entity].deleteEntity()
      Future.successful(Empty())
    }
  }
}
