package org.rknown.backend.api.operations.remote

import org.apache.pekko.Done
import org.apache.pekko.actor.typed.ActorSystem
import org.apache.pekko.http.scaladsl.model.headers.ByteRange
import org.apache.pekko.http.scaladsl.model.{ContentType, MediaTypes}
import org.apache.pekko.stream.scaladsl.{Keep, Sink, Source}
import org.apache.pekko.util.ByteString
import org.rknown.backend.api.models.GraphSourceFile.PimpedFileInfo
import org.rknown.backend.api.models.{GraphChatStreamingItem, GraphSourceFile, Services}
import org.rknown.backend.api.operations.{GraphOps, UserOps}
import org.rknown.backend.api.operations.remote.DefaultUserOps.testInvitationCode
import org.rknown.backend.api.utils.EmailTemplates.NewGraphNoExistingViewer
import org.rknown.backend.api.utils.Files
import org.rknown.backend.core.email.Email._
import org.rknown.backend.core.http.util.GlobalTimeout.timeout
import org.rknown.backend.core.models.Hash.Provider.Uni
import org.rknown.backend.core.models._
import org.rknown.backend.core.node.msg
import org.rknown.backend.core.pekko.isTest
import org.rknown.backend.core.proto.CommonFormats._
import org.rknown.backend.core.proto.ModelFormats._
import org.rknown.backend.core.proto.ProtoConversions.PimpedModelForProto
import org.rknown.backend.core.protobuf.services.{DocToGraphRequest, GraphTransferOwnershipRequest, GraphUpdateRequest}
import org.rknown.backend.core.util.BasicExceptions.{NotImplementedException, ValidationException}
import org.rknown.backend.core.util.BasicFunctions
import org.rknown.backend.core.util.FutureOps.{NoData, PimpedFuture}
import org.rknown.backend.files.models.FileInfo

import scala.concurrent.{ExecutionContext, Future}

/**
 * Created by Vaclav Zeman on 21. 11. 2017.
 */
class DefaultGraphOps(graph: Graph)(implicit system: ActorSystem[_], ec: ExecutionContext, services: Services, userToUserOps: User => UserOps) extends GraphOps {

  implicit private def filesOps: Files = services.files

  def getViewers: Future[IndexedSeq[GraphViewer]] = {
    (services.userNode ? msg.Graph.GetViewers(graph)).mapMsg[IndexedSeq[GraphViewer]]
  }

  def update(name: Option[String], isPrivate: Option[Boolean], linkSharing: Option[Boolean], newLinkSharingId: Boolean, viewers: Option[IndexedSeq[GraphViewer]], comment: Option[String], tags: Option[Set[String]]): Future[NoData] = {
    validatePostgreSqlUpdate(isPrivate, newLinkSharingId, viewers).flatMap { _ =>
      val invitationCodes = viewers.iterator
        .flatMap(_.iterator)
        .map(_.email)
        .filterNot(_.isWildcard)
        .map(email => email -> (if (isTest) testInvitationCode(email) else BasicFunctions.randomString(32)))
        .toMap
      val dataRes = services.data.graphUpdate(GraphUpdateRequest(Option(graph).toProto, isPrivate.isDefined, isPrivate.getOrElse(false), viewers.isDefined, viewers.getOrElse(IndexedSeq.empty[GraphViewer]).toProto, name.isDefined, name.getOrElse("")))
      val userRes = (services.userNode ? msg.Graph.Update(graph, name, isPrivate, linkSharing, newLinkSharingId, viewers, comment, tags, invitationCodes)).mapMsg[IndexedSeq[GraphViewer.Resolved]]
      dataRes.flatMap(_ => userRes).flatMap { resolvedViewers =>
        Source(resolvedViewers.filter(_.newlyCreated))
          .mapAsync(3) { resolvedViewer =>
            val email = resolvedViewer.user.email
            Future {
              NewGraphNoExistingViewer(graph.name, invitationCodes(email), email.email)
                .sendEmail(Address.default, email.email)
            }.logFailed().recover(_ => ())
          }
          .runWith(Sink.ignore)
          .map(_ => NoData)
      }
    }
  }

  def delete(): Future[NoData] = {
    services.data.graphDelete(graph.toProto)
      .flatMap(_ => Files.Paths.graphChatsFolderPath(graph).flatMap(services.files.deleteFolderDirectly))
      .flatMap(_ => (services.userNode ? msg.Graph.Delete(graph)).map(_ => NoData))
      .flatMap(_ => deleteLegacyGraphChatSessions().map(_ => NoData))
  }

  private def validatePostgreSqlUpdate(isPrivate: Option[Boolean],
                                       newLinkSharingId: Boolean,
                                       viewers: Option[IndexedSeq[GraphViewer]]): Future[Unit] = {
    if (newLinkSharingId) {
      Future.failed(NotImplementedException("Persistent graph link-sharing ID rotation is not implemented by the PostgreSQL metadata provider."))
    } else if (isPrivate.contains(false)) {
      Future.failed(ValidationException("InvalidGraphPrivacy", "PostgreSQL metadata supports private graphs only."))
    } else if (viewers.exists(_.exists(_.email.isWildcard))) {
      Future.failed(ValidationException("WildcardGraphViewer", "Wildcard graph viewers are not supported."))
    } else {
      Future.successful(())
    }
  }

  private def deleteLegacyGraphChatSessions(): Future[Done] = Future.successful(Done)

  def transferOwnership(user: User): Future[NoData] = {
    val dataRes = services.data.graphTransferOwnership(GraphTransferOwnershipRequest(Option(graph).toProto, Option(user).toProto))
    val userRes = (services.userNode ? msg.Graph.TransferOwnership(graph, user)).map(_ => NoData)
    dataRes.flatMap(_ => userRes)
  }

  def getFolders(user: User): Future[IndexedSeq[Folder]] = {
    (services.userNode ? msg.Folder.GetGraphFolders(user, graph)).mapMsg[IndexedSeq[Folder]]
  }

  def getFiles: Future[Seq[FileInfo]] = GraphSourceFile.fromGraph(graph).map(_.map(_.source.withHiddenPath))

  def getFileInfo(fileName: String): Future[Option[FileInfo]] = GraphSourceFile.accessibleFilePath(fileName, graph).flatMap(path => services.files.fileInfo(path)).map(_.map(_.withHiddenPath))

  def getOptimizedPdfFiles(fileName: String): Future[Seq[FileInfo]] = loadSourceFile(fileName).map(_.fold[Seq[FileInfo]](Nil)(_.optimized.map(_.withHiddenPath)))

  /** Resolve the source separately from admission and artifact preparation. */
  protected def loadSourceFile(fileName: String): Future[Option[GraphSourceFile]] =
    GraphSourceFile.fromSourceFileName(fileName, graph)

  def optimizeFileToPdf(fileName: String, maxDocSize: Long, maxPages: Int, overlappingPages: Option[Int]): Future[Seq[FileInfo]] = {
    val validExtensions = List(".pdf", ".doc", ".docx", ".xls", ".xlsx", ".ppt", ".pptx")
    if (maxDocSize <= 0 || maxPages <= 0 || overlappingPages.exists(_ < 0)) {
      Future.failed(ValidationException("InvalidOptimizationLimits", "Optimization size and page limits must be positive and overlapping pages must not be negative."))
    } else if (validExtensions.exists(fileName.endsWith)) {
      for {
        sourceFile <- loadSourceFile(fileName).requiredSourceFile
        optimizedPaths <- services.doc2pdf.withConversionPermit(sourceFile.source.path, maxDocSize, maxPages, overlappingPages) { () =>
          sourceFile.deleteDerived().map(_ => ())
        }
        optimized <- if (optimizedPaths.isEmpty) Future.successful(Nil) else getOptimizedPdfFiles(fileName)
      } yield {
        optimized
      }
    } else {
      Future.failed(ValidationException("InvalidFileExtension", s"File extension is not valid: $fileName. Allowed extensions: ${validExtensions.mkString(", ")}"))
    }
  }

  def uploadFile(fileName: String, contentType: ContentType, contentSize: Long, data: Source[ByteString, _]): Future[FileInfo] = {
    GraphSourceFile.accessibleSourceFilePath(fileName, graph).flatMap(path => services.files.upload(path, contentType, contentSize, None, data))
  }

  def downloadFile(fileName: String, range: Option[ByteRange.Slice]): Future[(FileInfo, Source[ByteString, Any])] = {
    GraphSourceFile.accessibleFilePath(fileName, graph).flatMap(path => services.files.download(path, range))
  }

  def deleteFile(fileName: String): Future[Option[FileInfo]] = {
    loadSourceFile(fileName).flatMap {
      case Some(sourceFile) => sourceFile.delete().map(_.map(_.withHiddenPath))
      case None => Future.successful(None)
    }
  }

  def deleteAllOptimizedFiles(fileName: String): Future[Seq[FileInfo]] = {
    for {
      sourceFile <- loadSourceFile(fileName).requiredSourceFile
      deleted <- sourceFile.deleteDerived()
    } yield {
      deleted.map(_.withHiddenPath)
    }
  }

  def getCompressedFile(fileName: String): Future[Option[FileInfo]] = {
    loadSourceFile(fileName).map(_.flatMap(_.compressed.map(_.withHiddenPath)))
  }

  def compressFile(fileName: String, maxOutputTokens: Int, maxOutputTokensPerChunk: Int, options: String): Future[FileInfo] = {
     for {
      sourceFile <- loadSourceFile(fileName).requiredSourceFile
      compressed <- services.ml.compress(sourceFile, maxOutputTokens, maxOutputTokensPerChunk, options)
    } yield {
      compressed.withHiddenPath
    }
  }

  def deleteCompressedFile(fileName: String): Future[Option[FileInfo]] = {
    for {
      sourceFile <- loadSourceFile(fileName).requiredSourceFile
      deleted <- sourceFile.deleteCompressed()
    } yield {
      deleted.map(_.withHiddenPath)
    }
  }

  def createGraphFromFile(user: User, fileName: String, scopes: Set[Scope], mapping: Boolean, options: String): Future[String] = {
    user.getPermissions.flatMap { permissions =>
      GraphSourceFile.accessibleFilePath(fileName, graph).flatMap(path =>
        services.ml.api.docToGraph(DocToGraphRequest(
          DocToGraphRequest.Source.S3File(path),
          Option(user).toProto,
          Option(permissions).toProto,
          scopes.toProto,
          mapping,
          options
        )).map(_.taskId)
      )
    }
  }

  def getChatSessions(limit: Int): Future[Source[GraphChatSession, _]] = {
    graph.futureId1.map(_.toNumber[Hash.Type.Uni]).map {
      case Some(id) => services.metaStorage.getGraphChatSessions(id.number, limit)
      case None => Source.empty
    }
  }

  def getChatSession(id: Id.UUID): Future[Option[GraphChatSession]] = {
    graph.futureId1.map(_.toNumber[Hash.Type.Uni]).flatMap {
      case Some(graphId) => services.metaStorage.getGraphChatSession(graphId.number, id)
      case None => Future.successful(None)
    }
  }

  def createChatSession(source: Source[GraphChatStreamingItem.Input, _]): Future[GraphChatSession] = {
    (for {
      graphId <- graph.futureId1
      (head, tail) <- source.prefixAndTail(1).runWith(Sink.head)
    } yield {
      head match {
        case Seq(GraphChatStreamingItem.Input.Header(summary)) =>
          val graphChatSession = GraphChatSession.create(graphId, summary)
          val graphChatSessionOps = new DefaultGraphChatSessionOps(graphChatSession)
          val (((contextPublisher, qaPublisher), attBuffer), streamRes) = tail
            .divertToMat(Sink.asPublisher[GraphChatStreamingItem.InputOutput.Context](fanout = false).contramap(_.asInstanceOf[GraphChatStreamingItem.InputOutput.Context]), _.isInstanceOf[GraphChatStreamingItem.InputOutput.Context])(Keep.right)
            .divertToMat(Sink.asPublisher[GraphChatStreamingItem.QuestionAnswer](fanout = false).contramap(_.asInstanceOf[GraphChatStreamingItem.QuestionAnswer]), _.isInstanceOf[GraphChatStreamingItem.QuestionAnswer])(Keep.both)
            .divertToMat(Sink.fold(Vector.empty[GraphChatStreamingItem.InputOutput.Attachment])((res, x) => if (res.length >= 100) res else res :+ x.asInstanceOf[GraphChatStreamingItem.InputOutput.Attachment]), _.isInstanceOf[GraphChatStreamingItem.InputOutput.Attachment])(Keep.both)
            .toMat(Sink.ignore)(Keep.both)
            .run()
          val contextRes = Files.Paths.graphChatSessionFolderPath(graphChatSession)
            .flatMap { chatSessionFolder =>
              val jsonSource = Source.fromPublisher(contextPublisher).via(GraphChatStreamingItem.FromInputToJsonFlow)
              services.files.upload(s"$chatSessionFolder/context.json", MediaTypes.`application/json`, -1, None, jsonSource)
            }
          val fileRes = graphChatSessionOps.addQa(Source.fromPublisher(qaPublisher), None)
          streamRes.flatMap(_ => contextRes).flatMap(_ => fileRes).flatMap { chat =>
            val graphChatSessionOps = new DefaultGraphChatSessionOps(chat)
            attBuffer.flatMap(attachments => graphChatSessionOps.addAttachments(Source(attachments)))
          }.recoverWith {
            case th => graphChatSessionOps.delete().flatMap(_ => Future.failed(th))
          }
        case _ =>
          tail.runWith(Sink.ignore)
          Future.failed(ValidationException("GraphChatSessionCreationFailed", "Invalid header"))
      }
    }).flatten.logFailed()
  }
}

object DefaultGraphOps {

  class Factory(implicit system: ActorSystem[_], ec: ExecutionContext, services: Services) extends GraphOps.Factory {

    private def fulltext(user: Option[User], text: String, locale: Locale, limit: Int, scopes: Set[Scope]): Future[Iterable[Graph.Fulltext]] = {
      if (scopes.nonEmpty) {
        (services.userNode ? msg.Graph.Fulltext(text, locale, limit, user, scopes)).mapMsg[Iterable[Graph.Fulltext]]
      } else {
        Future.successful(Nil)
      }
    }

    def fulltext(text: String, locale: Locale, limit: Int, scopes: Set[Scope]): Future[Iterable[Graph.Fulltext]] = {
      fulltext(None, text, locale, limit, scopes)
    }

    def fulltext(user: User, text: String, locale: Locale, limit: Int, scopes: Set[Scope]): Future[Iterable[Graph.Fulltext]] = {
      fulltext(Some(user), text, locale, limit, scopes)
    }

  }

}
