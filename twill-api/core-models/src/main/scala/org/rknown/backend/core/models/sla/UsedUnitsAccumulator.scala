package org.rknown.backend.core.models.sla

import java.time.Instant

sealed trait UsedUnitsAccumulator[R <: Restriction, U <: UsedUnits, A <: AccumulatedUnits] {
  def accumulate(restriction: R, usedUnits: U, accumulatedUnits: A): U
}

object UsedUnitsAccumulator {

  implicit val creditAccumulator: UsedUnitsAccumulator[Restriction.Credit, UsedUnits.Credit, AccumulatedUnits.Delta] = new UsedUnitsAccumulator[Restriction.Credit, UsedUnits.Credit, AccumulatedUnits.Delta] {
    def accumulate(restriction: Restriction.Credit, usedUnits: UsedUnits.Credit, accumulatedUnits: AccumulatedUnits.Delta): UsedUnits.Credit = usedUnits + accumulatedUnits.value
  }

  implicit val timeCreditAccumulator: UsedUnitsAccumulator[Restriction.TimeCredit, UsedUnits.TimeCredit, AccumulatedUnits.Delta] = new UsedUnitsAccumulator[Restriction.TimeCredit, UsedUnits.TimeCredit, AccumulatedUnits.Delta] {
    def accumulate(restriction: Restriction.TimeCredit, usedUnits: UsedUnits.TimeCredit, accumulatedUnits: AccumulatedUnits.Delta): UsedUnits.TimeCredit = {
      if (Instant.now().isAfter(usedUnits.start.plusMillis(restriction.per.toMillis))) restriction.defaultUsedUnits.get + accumulatedUnits.value else usedUnits + accumulatedUnits.value
    }
  }

  implicit val timeAccumulator: UsedUnitsAccumulator[Restriction.Time, UsedUnits.Time, AccumulatedUnits.Signal.type] = new UsedUnitsAccumulator[Restriction.Time, UsedUnits.Time, AccumulatedUnits.Signal.type] {
    def accumulate(restriction: Restriction.Time, usedUnits: UsedUnits.Time, accumulatedUnits: AccumulatedUnits.Signal.type): UsedUnits.Time = {
      if (Instant.now().isAfter(usedUnits.start.plusMillis(restriction.per.toMillis))) restriction.defaultUsedUnits.get else usedUnits
    }
  }

  implicit val generalUsedUnitsAccumulator: UsedUnitsAccumulator[Restriction, UsedUnits, AccumulatedUnits] = new UsedUnitsAccumulator[Restriction, UsedUnits, AccumulatedUnits] {
    def accumulate(restriction: Restriction, usedUnits: UsedUnits, accumulatedUnits: AccumulatedUnits): UsedUnits = (restriction, usedUnits, accumulatedUnits) match {
      case (r: Restriction.Credit, u: UsedUnits.Credit, a: AccumulatedUnits.Delta) => u.accumulate(r, a)
      case (r: Restriction.TimeCredit, u: UsedUnits.TimeCredit, a: AccumulatedUnits.Delta) => u.accumulate(r, a)
      case (r: Restriction.Time, u: UsedUnits.Time, _) => u.accumulate(r, AccumulatedUnits.Signal)
      case _ => usedUnits
    }
  }

  implicit class PimpedUsedUnitsForAccumulation[U <: UsedUnits](val usedUnits: U) extends AnyVal {
    def accumulate[R <: Restriction, A <: AccumulatedUnits](restriction: R, accumulatedUnits: A)(implicit usedUnitsAccumulator: UsedUnitsAccumulator[R, U, A]): U = usedUnitsAccumulator.accumulate(restriction, usedUnits, accumulatedUnits)
  }

}
