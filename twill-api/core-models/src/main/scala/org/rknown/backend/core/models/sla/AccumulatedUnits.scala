package org.rknown.backend.core.models.sla

sealed trait AccumulatedUnits

object AccumulatedUnits {

  case class Delta(value: Double) extends AccumulatedUnits

  case object Signal extends AccumulatedUnits

}