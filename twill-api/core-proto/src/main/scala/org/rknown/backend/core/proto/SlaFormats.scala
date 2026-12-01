package org.rknown.backend.core.proto

import com.google.protobuf.duration.{Duration => ProtoDuration}
import com.google.protobuf.timestamp.Timestamp
import org.rknown.backend.core.models.Id
import org.rknown.backend.core.models.sla.SubscriptionSource
import org.rknown.backend.core.proto.CommonFormats._
import org.rknown.backend.core.proto.ProtoConversions.{ProtoFormat, _}
import org.rknown.backend.core.protobuf.models.sla.Entity
import org.rknown.backend.core.{models, protobuf}
import spray.json.deserializationError

import java.net.InetAddress
import java.time.Instant
import scala.concurrent.duration.FiniteDuration

object SlaFormats {

  implicit object EmptyEntity extends Empty[protobuf.models.sla.Entity] {
    def empty: Entity = protobuf.models.sla.Entity.Empty
  }

  implicit val entityProtoFormat: ProtoFormat[protobuf.models.sla.Entity, models.sla.Entity] = new ProtoFormat[protobuf.models.sla.Entity, models.sla.Entity] {
    def write(model: models.sla.Entity): protobuf.models.sla.Entity = model match {
      case x: models.sla.Entity.User => x.toProto
      case x: models.sla.Entity.Workspace => x.toProto
      case x: models.sla.Entity.Ip => x.toProto
      case x: models.sla.Entity.Graph => x.toProto
    }

    def read(proto: protobuf.models.sla.Entity): models.sla.Entity = proto match {
      case protobuf.models.sla.Entity.Empty => deserializationError("Empty entity is not defined.")
      case x: protobuf.models.sla.EntityUser => x.fromProto
      case x: protobuf.models.sla.EntityWorkspace => x.fromProto
      case x: protobuf.models.sla.EntityIp => x.fromProto
      case x: protobuf.models.sla.EntityGraph => x.fromProto
    }
  }

  implicit val entityUserProtoFormat: ProtoFormat[protobuf.models.sla.EntityUser, models.sla.Entity.User] = new ProtoFormat[protobuf.models.sla.EntityUser, models.sla.Entity.User] {
    def write(model: models.sla.Entity.User): protobuf.models.sla.EntityUser = protobuf.models.sla.EntityUser(model.id.name)

    def read(proto: protobuf.models.sla.EntityUser): models.sla.Entity.User = models.sla.Entity.User(Id.Name(proto.id))
  }

  implicit val entityWorkspaceProtoFormat: ProtoFormat[protobuf.models.sla.EntityWorkspace, models.sla.Entity.Workspace] = new ProtoFormat[protobuf.models.sla.EntityWorkspace, models.sla.Entity.Workspace] {
    def write(model: models.sla.Entity.Workspace): protobuf.models.sla.EntityWorkspace = protobuf.models.sla.EntityWorkspace(model.id.name)

    def read(proto: protobuf.models.sla.EntityWorkspace): models.sla.Entity.Workspace = models.sla.Entity.Workspace(Id.Name(proto.id))
  }

  implicit val entityIpProtoFormat: ProtoFormat[protobuf.models.sla.EntityIp, models.sla.Entity.Ip] = new ProtoFormat[protobuf.models.sla.EntityIp, models.sla.Entity.Ip] {
    def write(model: models.sla.Entity.Ip): protobuf.models.sla.EntityIp = protobuf.models.sla.EntityIp(model.address.getHostAddress)

    def read(proto: protobuf.models.sla.EntityIp): models.sla.Entity.Ip = models.sla.Entity.Ip(InetAddress.getByName(proto.id))
  }

  implicit val entityGraphProtoFormat: ProtoFormat[protobuf.models.sla.EntityGraph, models.sla.Entity.Graph] = new ProtoFormat[protobuf.models.sla.EntityGraph, models.sla.Entity.Graph] {
    def write(model: models.sla.Entity.Graph): protobuf.models.sla.EntityGraph = protobuf.models.sla.EntityGraph(model.id.name)

    def read(proto: protobuf.models.sla.EntityGraph): models.sla.Entity.Graph = models.sla.Entity.Graph(Id.Name(proto.id))
  }

  implicit val restrictionProtoFormat: ProtoFormat[protobuf.models.sla.Restriction, (models.sla.Restriction.Id, models.sla.Restriction)] = new ProtoFormat[protobuf.models.sla.Restriction, (models.sla.Restriction.Id, models.sla.Restriction)] {
    def write(model: (models.sla.Restriction.Id, models.sla.Restriction)): protobuf.models.sla.Restriction = model._2 match {
      case m@models.sla.Restriction.Credit(x) => protobuf.models.sla.RestrictionCredit(model._1.toString, x, m.shared)
      case m@models.sla.Restriction.Time(duration, per) => protobuf.models.sla.RestrictionTime(id = model._1.toString, duration = Some(duration.toProto[ProtoDuration]), per = Some(per.toProto[ProtoDuration]), shared = m.shared)
      case m@models.sla.Restriction.FixedLimit(x) => protobuf.models.sla.RestrictionFixedLimit(model._1.toString, x, m.shared)
      case m@models.sla.Restriction.TimeCredit(limit, per) => protobuf.models.sla.RestrictionTimeCredit(id = model._1.toString, limit = limit, per = Some(per.toProto[ProtoDuration]), shared = m.shared)
    }

    def read(proto: protobuf.models.sla.Restriction): (models.sla.Restriction.Id, models.sla.Restriction) = proto match {
      case protobuf.models.sla.Restriction.Empty => deserializationError("Empty restriction is not defined.")
      case x: protobuf.models.sla.RestrictionCredit => models.sla.Restriction.Id(x.id) -> models.sla.Restriction.Credit(x.limit)(x.shared)
      case x: protobuf.models.sla.RestrictionTime => models.sla.Restriction.Id(x.id) -> models.sla.Restriction.Time(x.duration.map(_.fromProto[FiniteDuration]).get, x.per.map(_.fromProto[FiniteDuration]).get)(x.shared)
      case x: protobuf.models.sla.RestrictionFixedLimit => models.sla.Restriction.Id(x.id) -> models.sla.Restriction.FixedLimit(x.limit)(x.shared)
      case x: protobuf.models.sla.RestrictionTimeCredit => models.sla.Restriction.Id(x.id) -> models.sla.Restriction.TimeCredit(x.limit, x.per.map(_.fromProto[FiniteDuration]).get)(x.shared)
    }
  }

  implicit val subscriptionProtoFormat: ProtoFormat[protobuf.models.sla.Subscription, models.sla.Subscription] = new ProtoFormat[protobuf.models.sla.Subscription, models.sla.Subscription] {
    def write(model: models.sla.Subscription): protobuf.models.sla.Subscription = protobuf.models.sla.Subscription(
      model.id.toString,
      model.restrictions.toProto,
      model.maxSubUsers,
      model.lifetime
    )

    def read(proto: protobuf.models.sla.Subscription): models.sla.Subscription = models.sla.Subscription(
      proto.id,
      proto.restrictions.fromProto[Map[models.sla.Restriction.Id, models.sla.Restriction]],
      proto.maxSubUsers,
      proto.lifetime
    )
  }

  implicit val usedUnitsProtoFormat: ProtoFormat[protobuf.models.sla.UsedUnits, (models.sla.Restriction.Id, models.sla.UsedUnits)] = new ProtoFormat[protobuf.models.sla.UsedUnits, (models.sla.Restriction.Id, models.sla.UsedUnits)] {
    def write(model: (models.sla.Restriction.Id, models.sla.UsedUnits)): protobuf.models.sla.UsedUnits = model._2 match {
      case models.sla.UsedUnits.Credit(x) => protobuf.models.sla.UsedUnitsCredit(model._1.toString, x)
      case models.sla.UsedUnits.Time(start) => protobuf.models.sla.UsedUnitsTime(id = model._1.toString, start = Some(start.toProto[Timestamp]))
      case models.sla.UsedUnits.TimeCredit(value, start) => protobuf.models.sla.UsedUnitsTimeCredit(id = model._1.toString, value = value, start = Some(start.toProto[Timestamp]))
    }

    def read(proto: protobuf.models.sla.UsedUnits): (models.sla.Restriction.Id, models.sla.UsedUnits) = proto match {
      case protobuf.models.sla.UsedUnits.Empty => deserializationError("Empty used units is not defined.")
      case x: protobuf.models.sla.UsedUnitsCredit => models.sla.Restriction.Id(x.id) -> models.sla.UsedUnits.Credit(x.value)
      case x: protobuf.models.sla.UsedUnitsTime => models.sla.Restriction.Id(x.id) -> models.sla.UsedUnits.Time(x.start.map(_.fromProto[Instant]).get)
      case x: protobuf.models.sla.UsedUnitsTimeCredit => models.sla.Restriction.Id(x.id) -> models.sla.UsedUnits.TimeCredit(x.value, x.start.map(_.fromProto[Instant]).get)
    }
  }

  implicit val accumulatedUnitsProtoFormat: ProtoFormat[protobuf.models.sla.AccumulatedUnits, (models.sla.Restriction.Id, models.sla.AccumulatedUnits)] = new ProtoFormat[protobuf.models.sla.AccumulatedUnits, (models.sla.Restriction.Id, models.sla.AccumulatedUnits)] {
    def write(model: (models.sla.Restriction.Id, models.sla.AccumulatedUnits)): protobuf.models.sla.AccumulatedUnits = model._2 match {
      case models.sla.AccumulatedUnits.Delta(x) => protobuf.models.sla.AccumulatedUnitsDelta(model._1.toString, x)
      case models.sla.AccumulatedUnits.Signal => protobuf.models.sla.AccumulatedUnitsSignal(model._1.toString)
    }

    def read(proto: protobuf.models.sla.AccumulatedUnits): (models.sla.Restriction.Id, models.sla.AccumulatedUnits) = proto match {
      case protobuf.models.sla.AccumulatedUnits.Empty => deserializationError("Empty accumulated units is not defined.")
      case x: protobuf.models.sla.AccumulatedUnitsDelta => models.sla.Restriction.Id(x.id) -> models.sla.AccumulatedUnits.Delta(x.delta)
      case x: protobuf.models.sla.AccumulatedUnitsSignal => models.sla.Restriction.Id(x.id) -> models.sla.AccumulatedUnits.Signal
    }
  }

  implicit val entityCountersProtoFormat: ProtoFormat[protobuf.models.sla.EntityCounters, models.sla.EntityCounters] = new ProtoFormat[protobuf.models.sla.EntityCounters, models.sla.EntityCounters] {
    def write(model: models.sla.EntityCounters): protobuf.models.sla.EntityCounters = protobuf.models.sla.EntityCounters(
      Option(model.subscription).toProto,
      model.counters.toProto
    )

    def read(proto: protobuf.models.sla.EntityCounters): models.sla.EntityCounters = models.sla.EntityCounters(
      proto.subscription.fromProto[models.sla.Subscription],
      proto.usedUnits.fromProto[Map[models.sla.Restriction.Id, models.sla.UsedUnits]]
    )
  }

  implicit val eventProtoFormat: ProtoFormat[protobuf.models.sla.Event, models.sla.Event] = new ProtoFormat[protobuf.models.sla.Event, models.sla.Event] {
    def write(model: models.sla.Event): protobuf.models.sla.Event = protobuf.models.sla.Event(model.id, model.entity.toProto, model.deltas)

    def read(proto: protobuf.models.sla.Event): models.sla.Event = models.sla.Event(proto.id, proto.entity.fromProto[models.sla.Entity], proto.deltas.toIndexedSeq)
  }

  implicit val eventRestrictionProtoFormat: ProtoFormat[protobuf.models.sla.EventRestriction, models.sla.EventRestriction] = new ProtoFormat[protobuf.models.sla.EventRestriction, models.sla.EventRestriction] {
    def write(model: models.sla.EventRestriction): protobuf.models.sla.EventRestriction = protobuf.models.sla.EventRestriction(
      (model.id -> model.restriction).toProto,
      model.usedUnits.map(model.id -> _).map(_.toProto).getOrElse(protobuf.models.sla.UsedUnits.Empty)
    )

    def read(proto: protobuf.models.sla.EventRestriction): models.sla.EventRestriction = {
      val (id, restriction) = proto.restriction.fromProto
      models.sla.EventRestriction(
        id,
        restriction,
        if (proto.usedUnits.isDefined) Some(proto.usedUnits.fromProto._2) else None
      )
    }
  }

  implicit val recurrenceProtoFormat: ProtoFormat[protobuf.models.sla.Recurrence, models.sla.Recurrence] = new ProtoFormat[protobuf.models.sla.Recurrence, models.sla.Recurrence] {
    def write(model: models.sla.Recurrence): protobuf.models.sla.Recurrence = model match {
      case models.sla.Recurrence.Yearly => protobuf.models.sla.Recurrence.Yearly
      case models.sla.Recurrence.Monthly => protobuf.models.sla.Recurrence.Monthly
      case models.sla.Recurrence.Biannually => protobuf.models.sla.Recurrence.Biannually
      case models.sla.Recurrence.Quarterly => protobuf.models.sla.Recurrence.Quarterly
    }

    def read(proto: protobuf.models.sla.Recurrence): models.sla.Recurrence = proto match {
      case protobuf.models.sla.Recurrence.Yearly => models.sla.Recurrence.Yearly
      case protobuf.models.sla.Recurrence.Monthly => models.sla.Recurrence.Monthly
      case protobuf.models.sla.Recurrence.Biannually => models.sla.Recurrence.Biannually
      case protobuf.models.sla.Recurrence.Quarterly => models.sla.Recurrence.Quarterly
      case protobuf.models.sla.Recurrence.Unrecognized(_) => models.sla.Recurrence.Yearly
    }
  }

  implicit val saleProtoFormat: ProtoFormat[protobuf.models.sla.Sale, models.sla.Sale] = new ProtoFormat[protobuf.models.sla.Sale, models.sla.Sale] {
    def write(model: models.sla.Sale): protobuf.models.sla.Sale = protobuf.models.sla.Sale(model.id, model.subscription.toString, Some(model.started.toProto[Timestamp]), model.recurrence.toProto, model.source.name, model.trialEnd.toProto[Option[Timestamp]])

    def read(proto: protobuf.models.sla.Sale): models.sla.Sale = models.sla.Sale(proto.id, SubscriptionSource(proto.source).getOrElse(deserializationError("Invalid subscription source")), proto.subscription, proto.started.map(_.fromProto[Instant]).get, proto.recurrence.fromProto, proto.trialEnd.fromProto[Option[Instant]])
  }

}
