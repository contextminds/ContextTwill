package org.rknown.backend.api.utils

import com.google.protobuf.empty.Empty
import org.apache.pekko.Done
import org.apache.pekko.grpc.scaladsl.MetadataBuilder
import org.rknown.backend.core.protobuf
import org.rknown.backend.core.protobuf.services.{AccumulateRequest, AskForEventReply, CancelAllSubscriptionsRequest, PurchaseRequest, RegisterRequest, RevalidateRequest, SlaServiceClient, SlaServicePowerApi, SubscriptionReply}

import scala.concurrent.{ExecutionContext, Future}

class SlaServiceLocal(service: SlaServicePowerApi)(implicit ec: ExecutionContext) extends SlaServiceClient {
  def close(): Future[Done] = Future.successful(Done)

  def closed: Future[Done] = Future.successful(Done)

  def subscription(in: protobuf.models.sla.EntityMessage): Future[SubscriptionReply] = Future(service.subscription(in, MetadataBuilder.empty)).flatten

  def restrictions(in: protobuf.models.sla.EntityMessage): Future[protobuf.models.sla.EntityCounters] = Future(service.restrictions(in, MetadataBuilder.empty)).flatten

  def accumulate(in: AccumulateRequest): Future[Empty] = Future(service.accumulate(in, MetadataBuilder.empty)).flatten

  def askForEvent(in: protobuf.models.sla.Event): Future[AskForEventReply] = Future(service.askForEvent(in, MetadataBuilder.empty)).flatten

  def eventPerformed(in: protobuf.models.sla.Event): Future[Empty] = Future(service.eventPerformed(in, MetadataBuilder.empty)).flatten

  def purchase(in: PurchaseRequest): Future[Empty] = Future(service.purchase(in, MetadataBuilder.empty)).flatten

  def revalidate(in: RevalidateRequest): Future[Empty] = Future(service.revalidate(in, MetadataBuilder.empty)).flatten

  def register(in: RegisterRequest): Future[Empty] = Future(service.register(in, MetadataBuilder.empty)).flatten

  def cancelAllSubscriptions(in: CancelAllSubscriptionsRequest): Future[Empty] = Future(service.cancelAllSubscriptions(in, MetadataBuilder.empty)).flatten

  def deleteEntity(in: protobuf.models.sla.EntityMessage): Future[Empty] = Future(service.deleteEntity(in, MetadataBuilder.empty)).flatten
}
