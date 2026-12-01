package org.rknown.backend.core.models.data

import java.time.Instant

case class Status(value: String, group: String, timestamp: Option[Instant], metadata: Set[String]) extends Description.WithTimestamp {
  def fieldsWithoutTimestamp: Iterator[Any] = Iterator(value, group)

  def singleMetadata: String = metadata.headOption.getOrElse("")
}

