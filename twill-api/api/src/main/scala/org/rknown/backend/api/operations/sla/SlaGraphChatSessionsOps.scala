package org.rknown.backend.api.operations.sla

import org.apache.pekko.stream.scaladsl.Source
import org.rknown.backend.api.models.GraphChatStreamingItem.InputOutput
import org.rknown.backend.api.models.{GraphChatStreamingItem, Services}
import org.rknown.backend.api.operations.GraphChatSessionOps
import org.rknown.backend.core.models._
import org.rknown.backend.core.models.sla.{Entity, Event}
import org.rknown.backend.core.util.BasicExceptions.ValidationException

import scala.concurrent.Future

class SlaGraphChatSessionsOps(graphChatSession: GraphChatSession, graphChatSessionOps: GraphChatSessionOps)(implicit services: Services) extends GraphChatSessionOps {
  private def entity: Entity.Graph = Entity.Graph(graphChatSession.graph)

  def addQa(source: Source[GraphChatStreamingItem.QuestionAnswer, _], afterIndex: Option[Int]): Future[GraphChatSession] = {
    if (graphChatSession.qaIds.length >= 500) {
      Future.failed(ValidationException("GraphChatSessionUpdateFailed", "Too many question/answer entities added."))
    } else {
      graphChatSessionOps.addQa(source, afterIndex)
    }
  }

  def removeQa(index: Int): Future[GraphChatSession] = graphChatSessionOps.removeQa(index)

  def getQas: Future[Source[GraphChatStreamingItem.Output, _]] = graphChatSessionOps.getQas

  def addAttachments(source: Source[InputOutput.Attachment, _]): Future[GraphChatSession] = graphChatSessionOps.addAttachments(source)

  def removeAttachment(realName: String): Future[GraphChatSession] = graphChatSessionOps.removeAttachment(realName)

  def getAttachments: Source[InputOutput.Attachment, _] = graphChatSessionOps.getAttachments

  def delete(): Future[_] = services.sla(Event("graphChatSessionsChange", entity, -1))(_ => graphChatSessionOps.delete())
}
