package org.rknown.backend.core.models

import org.rknown.backend.core.models.GraphChatSession.Summary
import org.rknown.backend.core.models.Hash.Provider.Uni
import org.rknown.backend.core.models.data.Tag

import java.time.Instant

case class GraphChatSession(id: Id.UUID, graph: Id.Name, editedAt: Instant, createdAt: Instant, summary: Summary, qaIds: Vector[Short]) extends GraphChatSession.Simple {
  lazy val graphId: Long = graph.toNumber[Hash.Type.Uni].get.number
}

object GraphChatSession {

  sealed trait Simple {
    def id: Id.UUID
    def graph: Id.Name
    def editedAt: Instant
    def createdAt: Instant
    def summary: Summary
  }

  case class Summary(title: String, contentStyle: String, context: Map[Tag.Semantic, Int])

  case class Question(text: String, displayedText: String, createdAt: Instant)

  case class Answer(text: String, createdAt: Instant)

  case class Attachment(sessionId: Id.UUID, realName: String, name: String)

  def create(graph: Id.Name, summary: Summary): GraphChatSession = {
    val now = Instant.now()
    GraphChatSession(Id.uuid, graph, now, now, summary, Vector.empty)
  }

}
