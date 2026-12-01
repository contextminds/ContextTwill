package org.rknown.backend.files.storage

import org.apache.pekko.NotUsed
import org.apache.pekko.http.scaladsl.model.DateTime
import org.apache.pekko.stream.scaladsl.Source
import org.apache.pekko.util.ByteString
import org.rknown.backend.files.storage.Downloader.DownloadPart

import scala.collection.immutable.NumericRange

trait Downloader {
  def downloading(key: String, range: Option[NumericRange[Long]]): Source[DownloadPart, NotUsed]
}

object Downloader {
  sealed trait DownloadPart

  object DownloadPart {
    case class Header(contentType: String, size: Long, lastModified: DateTime, etag: String) extends DownloadPart

    case class Data(data: ByteString) extends DownloadPart
  }
}