package org.rknown.backend.api.operations

import org.apache.pekko.stream.scaladsl.Source
import org.rknown.backend.api.models.GraphChatStreamingItem
import org.rknown.backend.core.models.{GraphChatSession, Id}

import scala.concurrent.Future

/**
  * Created by Vaclav Zeman on 15. 11. 2017.
  */
trait GraphChatSessionOps {
  def addQa(source: Source[GraphChatStreamingItem.QuestionAnswer, _], afterIndex: Option[Int]): Future[GraphChatSession]

  def removeQa(index: Int): Future[GraphChatSession]

  def getQas: Future[Source[GraphChatStreamingItem.Output, _]]

  def addAttachments(source: Source[GraphChatStreamingItem.InputOutput.Attachment, _]): Future[GraphChatSession]

  def removeAttachment(realName: String): Future[GraphChatSession]

  def getAttachments: Source[GraphChatStreamingItem.InputOutput.Attachment, _]

  def delete(): Future[_]
}