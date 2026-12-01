package org.rknown.backend.core.models.sla

sealed trait Recurrence

object Recurrence {
  case object Monthly extends Recurrence {
    override def toString: String = "monthly"
  }

  case object Quarterly extends Recurrence {
    override def toString: String = "quarterly"
  }

  case object Biannually extends Recurrence {
    override def toString: String = "biannually"
  }

  case object Yearly extends Recurrence {
    override def toString: String = "yearly"
  }

  def apply(x: String): Option[Recurrence] = Iterator(Monthly, Yearly, Quarterly, Biannually).find(_.toString == x)
}
