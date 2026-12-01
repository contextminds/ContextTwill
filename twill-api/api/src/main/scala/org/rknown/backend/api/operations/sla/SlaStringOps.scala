package org.rknown.backend.api.operations.sla

import org.rknown.backend.api.models.Services
import org.rknown.backend.api.operations.StringOps
import org.rknown.backend.core.models._
import org.rknown.backend.core.models.sla.{Entity, Event}
import org.rknown.backend.core.protobuf.services.{DocToGraphResult, MapResourcesReply}
import spray.json.JsValue

import scala.concurrent.Future

class SlaStringOps(stringOps: StringOps)(implicit services: Services) extends StringOps {
  def alternativeGraphs(user: User, graphId: Option[Id.Name], scopes: Set[Scope], options: String): Future[MapResourcesReply] = {
    services.sla(Event("graphNlp", Entity.User(user.id.forcedExtract[Id.Name])))(_ => stringOps.alternativeGraphs(user, graphId, scopes, options))
  }

  def createGraph(user: User, scopes: Set[Scope], mapping: Boolean, options: String): Future[String] = stringOps.createGraph(user, scopes, mapping, options)

  def createGraphStatus: Future[TaskStatus[DocToGraphResult, JsValue]] = stringOps.createGraphStatus
}
