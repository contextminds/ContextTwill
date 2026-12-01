package org.rknown.backend.core.models.data

import org.rknown.backend.core.util.BasicExtractors.AnyToDouble

import java.time.Instant

case class TimestampFilter(timestamp: Instant, comparisonType: TimestampFilter.Type.Value)

object TimestampFilter {
  object Type extends Enumeration {
    val LT, GT = Value
  }

  private val TimestampFilterPattern = "([<>]) (\\d+)".r

  def apply(str: String): Option[TimestampFilter] = str match {
    case TimestampFilterPattern(sign, AnyToDouble(timestamp)) =>
      val condType = if (sign == ">") Type.GT else Type.LT
      Some(TimestampFilter(Instant.ofEpochSecond(timestamp.toLong), condType))
    case _ => None
  }
}
