package org.rknown.backend.sla.event

import org.rknown.backend.core.models.sla.UsedUnitsAccumulator._
import org.rknown.backend.core.models.sla._
import org.rknown.backend.core.util.FutureOps.FutureOption
import org.rknown.backend.sla.Subscriptions

import scala.concurrent.{ExecutionContext, Future}
import scala.language.implicitConversions

object EventOps {

  implicit class PimpedEvent(val event: Event) extends AnyVal {
    def eventRestrictions(entityToEntityCounters: Entity => Future[EntityCounters])(implicit ec: ExecutionContext): Future[Seq[EventRestriction]] = {
      val getDelta = event.deltas.lift
      (for {
        eventMapper <- FutureOption.opt(Subscriptions.event(event.id))
        entityCounters <- FutureOption.some(entityToEntityCounters(event.entity))
      } yield {
        eventMapper.restrictions.iterator.flatMap { er =>
          val delta = AccumulatedUnits.Delta(getDelta(er.deltaIndex).getOrElse(1.0)).asInstanceOf[AccumulatedUnits]
          entityCounters.subscription.restrictions.get(er.id).map(r =>
            EventRestriction(er.id, r, entityCounters.counters.get(er.id).orElse(r.defaultUsedUnits).map(_.accumulate(r, delta)))
          )
        }.toList
      }).getOrElse(Nil)
    }

    def accumulatedUnits: Seq[(Restriction.Id, AccumulatedUnits)] = {
      val getDelta = event.deltas.lift
      Subscriptions.event(event.id).iterator.flatMap(_.restrictions).map(x => x.id -> AccumulatedUnits.Delta(getDelta(x.deltaIndex).getOrElse(1.0))).toList
    }
  }

}