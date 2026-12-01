package org.rknown.backend.api.models

import org.rknown.backend.core.models.sla.{Entity, EntityCounters, Sale}
import org.rknown.backend.core.node.formats.JsonFormats._
import spray.json.RootJsonFormat

case class SubscriptionDetail(entityCounters: Option[EntityCounters], sale: Option[Sale], superEntity: Option[Entity])

object SubscriptionDetail {

  implicit val subscriptionDetailFormat: RootJsonFormat[SubscriptionDetail] = jsonFormat3(SubscriptionDetail.apply)

}