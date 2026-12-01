package org.rknown.backend.core.models.sla

import org.rknown.backend.core.models.sla.UsedUnitsAccumulator.PimpedUsedUnitsForAccumulation
import org.rknown.backend.core.models.sla.UsedUnitsValidator.PimpedUsedUnitsForValidation

sealed trait EntityCounters extends Product {
  val subscription: Subscription

  val counters: Map[Restriction.Id, UsedUnits]

  def nonShared: EntityCounters

  def shared: EntityCounters

  def filterCounters(f: Restriction.Id => Boolean): EntityCounters

  def accumulate(id: Restriction.Id, accumulatedUnits: AccumulatedUnits): EntityCounters

  final def validate(id: Restriction.Id): Boolean = {
    val validationResult = for {
      restriction <- subscription.restrictions.get(id)
      usedUnits <- counters.get(id).orElse(restriction.defaultUsedUnits)
    } yield {
      usedUnits.validate(restriction)
    }
    validationResult.getOrElse(true)
  }

  final def validate(id: Restriction.Id, accumulatedUnits: AccumulatedUnits): Boolean = {
    val validationResult = for {
      restriction <- subscription.restrictions.get(id)
      usedUnits <- counters.get(id).orElse(restriction.defaultUsedUnits)
    } yield {
      usedUnits.accumulate(restriction, accumulatedUnits).validate(restriction)
    }
    validationResult.getOrElse(true)
  }
}

object EntityCounters {

  def apply(subscription: Subscription, counters: Map[Restriction.Id, UsedUnits]): EntityCounters = {
    Basic(subscription, counters.view.filterKeys(subscription.restrictions.contains).toMap)
  }

  private case class Basic(subscription: Subscription, counters: Map[Restriction.Id, UsedUnits]) extends EntityCounters {
    def nonShared: EntityCounters = Basic(
      subscription,
      counters.iterator.filter(x => !subscription.restrictions(x._1).shared).toMap
    )

    def shared: EntityCounters = Basic(
      subscription,
      counters.iterator.filter(x => subscription.restrictions(x._1).shared).toMap
    )

    def filterCounters(f: Restriction.Id => Boolean): EntityCounters = Basic(subscription, counters.view.filterKeys(f).toMap)

    def accumulate(id: Restriction.Id, accumulatedUnits: AccumulatedUnits): EntityCounters = {
      val updatedUsedUnits = for {
        restriction <- subscription.restrictions.get(id)
        usedUnits <- counters.get(id).orElse(restriction.defaultUsedUnits)
      } yield {
        usedUnits.accumulate(restriction, accumulatedUnits)
      }
      updatedUsedUnits.map(x => Basic(subscription, counters + (id -> x))).getOrElse(this)
    }
  }

}

