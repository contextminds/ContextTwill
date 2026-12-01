package org.rknown.backend.api.operations.sla

import org.apache.pekko.http.scaladsl.model.ContentType
import org.apache.pekko.http.scaladsl.model.headers.ByteRange
import org.apache.pekko.stream.scaladsl.Source
import org.apache.pekko.util.ByteString
import org.rknown.backend.api.models.{GraphChatStreamingItem, Services}
import org.rknown.backend.api.operations.GraphOps
import org.rknown.backend.api.utils.Files
import org.rknown.backend.core.models._
import org.rknown.backend.core.models.sla.{Entity, Event}
import org.rknown.backend.core.util.FutureOps
import org.rknown.backend.files.models.FileInfo

import scala.concurrent.{ExecutionContext, Future}

class SlaGraphOps(graph: Graph, graphOps: GraphOps)(implicit services: Services, ec: ExecutionContext) extends GraphOps {
  private def graphOwnerEntity = Entity.User(graph.user.forcedExtract[Id.Name])

  private def entity: Entity = graph.workspace.map(x => Entity.Workspace(x.forcedExtract[Id.Name])).getOrElse(graphOwnerEntity)

  def getViewers: Future[IndexedSeq[GraphViewer]] = graphOps.getViewers

  def update(name: Option[String], isPrivate: Option[Boolean], linkSharing: Option[Boolean], newLinkSharingId: Boolean, viewers: Option[IndexedSeq[GraphViewer]], comment: Option[String], tags: Option[Set[String]]): Future[FutureOps.NoData] = {
    isPrivate match {
      case Some(x) if x != graph.isPrivate =>
        if (x) {
          services.sla(Event("privateGraphChange", entity))(_ => graphOps.update(name, isPrivate, linkSharing, newLinkSharingId, viewers, comment, tags))
        } else {
          services.sla(Event("privateGraphChange", entity, -1), forced = true)(_ => graphOps.update(name, isPrivate, linkSharing, newLinkSharingId, viewers, comment, tags))
        }
      case _ => graphOps.update(name, isPrivate, linkSharing, newLinkSharingId, viewers, comment, tags)
    }
  }

  def delete(): Future[FutureOps.NoData] = {
    def deleteUsage() = {
      if (graph.isPrivate) {
        services.sla(Event("privateGraphChange", entity, -1), forced = true)(_ => Future.successful(FutureOps.NoData))
      } else {
        Future.successful(FutureOps.NoData)
      }
    }

    val deleted = for {
      files <- getFiles
      _ <- Files.Paths.graphFilesFolderPath(graph).flatMap(services.files.deleteFolder)
      totalSize = files.iterator.foldLeft(0L)(_ + _.size)
      _ <- if (totalSize > 0L) {
        services.sla(Event("fileSystemChange", graphOwnerEntity, -totalSize / 1000000.0), forced = true)(_ => Future.successful(()))
      } else {
        Future.successful(())
      }
      _ <- deleteUsage()
      _ <- services.sla.deleteEntity(graph)
      _ <- graphOps.delete()
    } yield FutureOps.NoData
    for {
      _ <- deleted
      idName <- graph.id.extractFuture[Id.Name]
    } {
      services.graphsRevisions.reset(idName)
    }
    deleted
  }

  def transferOwnership(user: User): Future[FutureOps.NoData] = {
    val originalEntity = entity
    val targetEntity = Entity.User(user.id.forcedExtract[Id.Name])

    def performTransferOwnership() = if (graph.isPrivate && originalEntity.isInstanceOf[Entity.User]) {
      services.sla(Event("privateGraphChange", targetEntity))(_ => services.sla(Event("privateGraphChange", originalEntity, -1), forced = true)(_ => graphOps.transferOwnership(user)))
    } else {
      graphOps.transferOwnership(user)
    }

    getFiles.flatMap { files =>
      val totalSize = files.foldLeft(0L)(_ + _.size)
      if (totalSize > 0L) {
        services.sla(Event("fileSystemChange", targetEntity, totalSize / 1000000.0))(_ =>
          services.sla(Event("fileSystemChange", graphOwnerEntity, -totalSize / 1000000.0), forced = true)(_ => performTransferOwnership())
        )
      } else {
        performTransferOwnership()
      }
    }
  }

  def getFolders(user: User): Future[IndexedSeq[Folder]] = graphOps.getFolders(user)

  def getFiles: Future[Seq[FileInfo]] = graphOps.getFiles

  def getFileInfo(fileName: String): Future[Option[FileInfo]] = graphOps.getFileInfo(fileName)

  def getOptimizedPdfFiles(fileName: String): Future[Seq[FileInfo]] = graphOps.getOptimizedPdfFiles(fileName)

  def optimizeFileToPdf(fileName: String, maxDocSize: Long, maxPages: Int, overlappingPages: Option[Int]): Future[Seq[FileInfo]] = graphOps.optimizeFileToPdf(fileName, maxDocSize, maxPages, overlappingPages)

  def uploadFile(fileName: String, contentType: ContentType, contentSize: Long, data: Source[ByteString, _]): Future[FileInfo] = {
    services.sla(Event("fileSystemChange", graphOwnerEntity, contentSize / 1000000.0))(_ => graphOps.uploadFile(fileName, contentType, contentSize, data))
  }

  def downloadFile(fileName: String, range: Option[ByteRange.Slice]): Future[(FileInfo, Source[ByteString, Any])] = graphOps.downloadFile(fileName, range)

  def deleteFile(fileName: String): Future[Option[FileInfo]] = {
    graphOps.deleteFile(fileName).flatMap {
      case Some(fileInfo) => services.sla(Event("fileSystemChange", graphOwnerEntity, -fileInfo.size / 1000000.0), forced = true)(_ => Future.successful(Some(fileInfo)))
      case None => Future.successful(None)
    }
  }

  def deleteAllOptimizedFiles(fileName: String): Future[Seq[FileInfo]] = graphOps.deleteAllOptimizedFiles(fileName)

  def getCompressedFile(fileName: String): Future[Option[FileInfo]] = graphOps.getCompressedFile(fileName)

  def compressFile(fileName: String, maxOutputTokens: Int, maxOutputTokensPerChunk: Int, options: String): Future[FileInfo] = graphOps.compressFile(fileName, maxOutputTokens, maxOutputTokensPerChunk, options)

  def deleteCompressedFile(fileName: String): Future[Option[FileInfo]] = graphOps.deleteCompressedFile(fileName)

  def getChatSessions(limit: Int): Future[Source[GraphChatSession, _]] = graphOps.getChatSessions(if (limit < 0) 0 else limit)

  def getChatSession(id: Id.UUID): Future[Option[GraphChatSession]] = graphOps.getChatSession(id)

  def createChatSession(source: Source[GraphChatStreamingItem.Input, _]): Future[GraphChatSession] = {
    graph.futureId1.flatMap { graphId =>
      services.sla(Event("graphChatSessionsChange", Entity.Graph(graphId), 1))(_ => graphOps.createChatSession(source))
    }
  }

  def createGraphFromFile(user: User, fileName: String, scopes: Set[Scope], mapping: Boolean, options: String): Future[String] = graphOps.createGraphFromFile(user, fileName, scopes, mapping, options)
}
