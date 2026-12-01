package org.rknown.backend.core.models.sla

import java.time.Instant
import scala.concurrent.duration.FiniteDuration
import scala.language.implicitConversions

sealed trait Restriction {
  def defaultUsedUnits: Option[UsedUnits]

  def textLimit: String

  def shared: Boolean
}

object Restriction {

  sealed trait Id

  object Id {
    final case class Name(name: String) extends Id {
      override def toString: String = name
    }

    implicit def apply(x: String): Id = Name(x)
  }

  case class FixedLimit(limit: Double)(val shared: Boolean) extends Restriction {
    def defaultUsedUnits: Option[UsedUnits] = None

    def textLimit: String = limit.toString
  }

  case class Credit(limit: Double)(val shared: Boolean) extends Restriction {
    def defaultUsedUnits: Option[UsedUnits.Credit] = Some(UsedUnits.Credit(0.0))

    def textLimit: String = limit.toString
  }

  case class TimeCredit(limit: Double, per: FiniteDuration)(val shared: Boolean) extends Restriction {
    def defaultUsedUnits: Option[UsedUnits.TimeCredit] = Some(UsedUnits.TimeCredit(0.0, Instant.now()))

    def textLimit: String = s"$limit per $per"
  }

  case class Time(duration: FiniteDuration, per: FiniteDuration)(val shared: Boolean) extends Restriction {
    def defaultUsedUnits: Option[UsedUnits.Time] = Some(UsedUnits.Time(Instant.now()))

    def textLimit: String = s"$duration per $per"
  }

}
