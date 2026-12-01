package org.rknown.backend.api.operations.remote

import org.apache.pekko.NotUsed
import org.apache.pekko.http.scaladsl.model.MediaTypes
import org.apache.pekko.stream.scaladsl.Source
import org.rknown.backend.api.models.GraphChatStreamingItem.InputOutput
import org.rknown.backend.api.models.{GraphChatStreamingItem, Services}
import org.rknown.backend.api.operations.GraphChatSessionOps
import org.rknown.backend.api.utils.Files
import org.rknown.backend.core.models.GraphChatSession
import org.rknown.backend.core.models.GraphChatSession.Attachment
import org.rknown.backend.core.util.BasicExceptions.ValidationException

import java.time.Instant
import scala.concurrent.{ExecutionContext, Future}

class DefaultGraphChatSessionOps(graphChatSession: GraphChatSession)(implicit services: Services, ec: ExecutionContext) extends GraphChatSessionOps {

  def addQa(source: Source[GraphChatStreamingItem.QuestionAnswer, _], afterIndex: Option[Int]): Future[GraphChatSession] = {
    Files.Paths.graphChatSessionFolderPath(graphChatSession).flatMap { folder =>
      val nextId = graphChatSession.qaIds.maxOption.map(_ + 1).getOrElse(0).toShort
      val jsonSource = source.zipWithIndex.take(2).map {
        case (q: GraphChatStreamingItem.Input.Question, 0L) => q
        case (a: GraphChatStreamingItem.Input.Answer, 1L) => a
        case _ => throw ValidationException("GraphChatSessionFailed", "Invalid state during adding data")
      }.via(GraphChatStreamingItem.FromInputToJsonFlow)
      services.files.upload(s"$folder/$nextId.json", MediaTypes.`application/json`, -1, None, jsonSource).map(_ =>
        graphChatSession.copy(editedAt = Instant.now(), qaIds = graphChatSession.qaIds.patch(afterIndex.getOrElse(graphChatSession.qaIds.length - 1) + 1, Iterator(nextId), 0))
      )
    }.flatMap(services.metaStorage.updateGraphChatSessionWith(graphChatSession, _))
  }

  def removeQa(index: Int): Future[GraphChatSession] = {
    graphChatSession.qaIds.lift(index) match {
      case Some(fileId) => Files.Paths.graphChatSessionFolderPath(graphChatSession).flatMap { folder =>
        services.files.deleteFile(s"$folder/$fileId.json").flatMap {
          case Some(_) => services.metaStorage.updateGraphChatSessionWith(graphChatSession, graphChatSession.copy(editedAt = Instant.now(), qaIds = graphChatSession.qaIds.patch(index, Nil, 1)))
          case None => Future.successful(graphChatSession)
        }
      }
      case None => Future.successful(graphChatSession)
    }
  }

  def getQas: Future[Source[GraphChatStreamingItem.Output, _]] = {
    Files.Paths.graphChatSessionFolderPath(graphChatSession).map { folder =>
      Source.lazyFutureSource(() => {
          services.files.downloadOpt(s"$folder/context.json", None).map {
            case Some(value) => value._2.via(GraphChatStreamingItem.FromJsonToContextFlow)
            case None => Source.empty
          }
        }).concat(Source.lazySource(() => this.getAttachments))
        .concat(Source(graphChatSession.qaIds).flatMapConcat(id => Source.futureSource(services.files.downloadOpt(s"$folder/$id.json", None).map {
          case Some(value) => value._2.via(GraphChatStreamingItem.FromJsonToQuestionAnswerFlow)
          case None => Source.empty
        })))
    }
  }

  def addAttachments(source: Source[InputOutput.Attachment, _]): Future[GraphChatSession] = {
    services.metaStorage.addGraphChatAttachments(
      source.map(x => Attachment(graphChatSession.id, x.realName, x.name))
        .mapMaterializedValue(_ => NotUsed)
    ).flatMap(_ => services.metaStorage.updateGraphChatSessionWith(graphChatSession, graphChatSession.copy(editedAt = Instant.now())))
  }

  def removeAttachment(realName: String): Future[GraphChatSession] = {
    services.metaStorage.removeGraphChatAttachment(graphChatSession.id, realName)
      .flatMap(_ => services.metaStorage.updateGraphChatSessionWith(graphChatSession, graphChatSession.copy(editedAt = Instant.now())))
  }

  def getAttachments: Source[InputOutput.Attachment, _] = {
    services.metaStorage.getGraphChatAttachments(graphChatSession.id).map(x => InputOutput.Attachment(x.realName, x.name))
  }

  def delete(): Future[_] = {
    val deletedFiles = Files.Paths.graphChatSessionFolderPath(graphChatSession).flatMap(services.files.deleteFolder)
    val deletedMetadata = services.metaStorage.deleteGraphChatSession(graphChatSession)
    deletedFiles.flatMap(_ => deletedMetadata)
  }

}
