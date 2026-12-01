package org.rknown.backend.api.operations

import org.rknown.backend.core.models._
import org.rknown.backend.core.protobuf.services.{DocToGraphResult, MapResourcesReply}
import spray.json.JsValue

import scala.concurrent.Future

/**
  * Created by Vaclav Zeman on 1. 9. 2017.
  */
trait StringOps {
  def alternativeGraphs(user: User, graphId: Option[Id.Name], scopes: Set[Scope], options: String): Future[MapResourcesReply]

  def createGraph(user: User, scopes: Set[Scope], mapping: Boolean, options: String): Future[String]

  def createGraphStatus: Future[TaskStatus[DocToGraphResult, JsValue]]
}