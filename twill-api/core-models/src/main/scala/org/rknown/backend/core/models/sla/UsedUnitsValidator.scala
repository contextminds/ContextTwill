package org.rknown.backend.core.models.sla

import java.time.Instant

sealed trait UsedUnitsValidator[R <: Restriction, U <: UsedUnits] {
  def validate(restriction: R, usedUnits: U): Boolean
}

object UsedUnitsValidator {

  implicit val creditValidator: UsedUnitsValidator[Restriction.Credit, UsedUnits.Credit] = new UsedUnitsValidator[Restriction.Credit, UsedUnits.Credit] {
    def validate(restriction: Restriction.Credit, usedUnits: UsedUnits.Credit): Boolean = usedUnits.value <= restriction.limit
  }

  implicit val timeCreditValidator: UsedUnitsValidator[Restriction.TimeCredit, UsedUnits.TimeCredit] = new UsedUnitsValidator[Restriction.TimeCredit, UsedUnits.TimeCredit] {
    def validate(restriction: Restriction.TimeCredit, usedUnits: UsedUnits.TimeCredit): Boolean = {
      usedUnits.value <= restriction.limit || !Instant.now().isBefore(usedUnits.start.plusMillis(restriction.per.toMillis))
    }
  }

  implicit val timeValidator: UsedUnitsValidator[Restriction.Time, UsedUnits.Time] = new UsedUnitsValidator[Restriction.Time, UsedUnits.Time] {
    def validate(restriction: Restriction.Time, usedUnits: UsedUnits.Time): Boolean = {
      val now = Instant.now()
      !now.isAfter(usedUnits.start.plusMillis(restriction.duration.toMillis)) || !now.isBefore(usedUnits.start.plusMillis(restriction.per.toMillis))
    }
  }

  implicit val generalUsedUnitsValidator: UsedUnitsValidator[Restriction, UsedUnits] = new UsedUnitsValidator[Restriction, UsedUnits] {
    def validate(restriction: Restriction, usedUnits: UsedUnits): Boolean = (restriction, usedUnits) match {
      case (r: Restriction.Credit, u: UsedUnits.Credit) => u.validate(r)
      case (r: Restriction.TimeCredit, u: UsedUnits.TimeCredit) => u.validate(r)
      case (r: Restriction.Time, u: UsedUnits.Time) => u.validate(r)
      case _ => true
    }
  }

  implicit class PimpedUsedUnitsForValidation[U <: UsedUnits](val usedUnits: U) extends AnyVal {
    def validate[R <: Restriction](restriction: R)(implicit usedUnitsValidator: UsedUnitsValidator[R, U]): Boolean = usedUnitsValidator.validate(restriction, usedUnits)
  }

}
