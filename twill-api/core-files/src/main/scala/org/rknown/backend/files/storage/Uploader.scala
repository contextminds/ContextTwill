package org.rknown.backend.files.storage

import org.apache.pekko.http.scaladsl.model.ContentType
import org.apache.pekko.stream.scaladsl.{Sink, Source}
import org.apache.pekko.util.ByteString
import org.rknown.backend.core.util.FutureOps.NoData
import org.rknown.backend.files.models.FileInfo
import org.rknown.backend.files.storage.Uploader.UploadPart

import scala.concurrent.Future

trait Uploader {
  def uploading: Sink[UploadPart, Future[FileInfo]]

  def upload(source: Source[UploadPart, _]): Future[FileInfo]
}

object Uploader {
  sealed trait UploadPart

  object UploadPart {
    case class Header(key: String, contentType: ContentType, size: Long, etag: Option[String]) extends UploadPart

    case class Data(data: ByteString) extends UploadPart
  }
}
