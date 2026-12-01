package org.rknown.backend.api.operations

import org.apache.pekko.http.scaladsl.model.ContentType
import org.apache.pekko.http.scaladsl.model.headers.ByteRange
import org.apache.pekko.stream.scaladsl.Source
import org.apache.pekko.util.ByteString
import org.rknown.backend.api.models.GraphChatStreamingItem
import org.rknown.backend.core.models._
import org.rknown.backend.core.util.FutureOps.NoData
import org.rknown.backend.files.models.FileInfo

import scala.concurrent.Future

/**
  * Created by Vaclav Zeman on 15. 11. 2017.
  */
trait GraphOps {
  def getViewers: Future[IndexedSeq[GraphViewer]]

  def update(name: Option[String], isPrivate: Option[Boolean], linkSharing: Option[Boolean], newLinkSharingId: Boolean, viewers: Option[IndexedSeq[GraphViewer]], comment: Option[String], tags: Option[Set[String]]): Future[NoData]

  def delete(): Future[NoData]

  def transferOwnership(user: User): Future[NoData]

  def getFolders(user: User): Future[IndexedSeq[Folder]]

  def getFiles: Future[Seq[FileInfo]]

  def getFileInfo(fileName: String): Future[Option[FileInfo]]

  def getOptimizedPdfFiles(fileName: String): Future[Seq[FileInfo]]

  def optimizeFileToPdf(fileName: String, maxDocSize: Long, maxPages: Int, overlappingPages: Option[Int]): Future[Seq[FileInfo]]

  def uploadFile(fileName: String, contentType: ContentType, contentSize: Long, data: Source[ByteString, _]): Future[FileInfo]

  def createGraphFromFile(user: User, fileName: String, scopes: Set[Scope], mapping: Boolean, options: String): Future[String]

  def downloadFile(fileName: String, range: Option[ByteRange.Slice]): Future[(FileInfo, Source[ByteString, _])]

  def deleteFile(fileName: String): Future[Option[FileInfo]]

  def deleteAllOptimizedFiles(fileName: String): Future[Seq[FileInfo]]

  def getCompressedFile(fileName: String): Future[Option[FileInfo]]

  def compressFile(fileName: String, maxOutputTokens: Int, maxOutputTokensPerChunk: Int, options: String): Future[FileInfo]

  def deleteCompressedFile(fileName: String): Future[Option[FileInfo]]

  def getChatSessions(limit: Int): Future[Source[GraphChatSession, _]]

  def getChatSession(id: Id.UUID): Future[Option[GraphChatSession]]

  def createChatSession(source: Source[GraphChatStreamingItem.Input, _]): Future[GraphChatSession]
}

object GraphOps {

  trait Factory {
    def fulltext(text: String, locale: Locale, limit: Int, scopes: Set[Scope]): Future[Iterable[Graph.Fulltext]]

    def fulltext(user: User, text: String, locale: Locale, limit: Int, scopes: Set[Scope]): Future[Iterable[Graph.Fulltext]]
  }

}
