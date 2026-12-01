package org.rknown.backend.core.models.data

import java.time.Instant

sealed trait Metadata extends Description

object Metadata {
  case class CreatedAt(timestamp: Instant) extends Metadata

  case class LastModified(timestamp: Instant) extends Metadata
}
