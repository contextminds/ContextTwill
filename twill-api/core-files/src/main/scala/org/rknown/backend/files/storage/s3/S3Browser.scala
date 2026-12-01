package org.rknown.backend.files.storage.s3

import org.apache.pekko.stream.connectors.s3.ObjectMetadata
import org.apache.pekko.stream.connectors.s3.scaladsl.S3
import org.apache.pekko.stream.scaladsl.Sink
import org.rknown.backend.files.models.FileInfo
import org.rknown.backend.files.storage.Browser

import java.time.Instant
import scala.concurrent.Future

trait S3Browser extends Browser with S3Settings {
  def listFiles(key: String): Future[IndexedSeq[FileInfo]] = {
    S3.listBucket(bucket, Some(s"$key/")).runFold(Vector.empty[FileInfo])((res, file) => res :+ FileInfo(file.key, file.size, file.lastModified, None, file.eTag))
  }

  def fileInfo(key: String): Future[Option[FileInfo]] = {
    S3.getObjectMetadata(bucket, key).runWith(Sink.head[Option[ObjectMetadata]]).map(_.map(metadata => FileInfo(key, metadata.contentLength, Instant.ofEpochMilli(metadata.lastModified.clicks), metadata.contentType, metadata.eTag.getOrElse(""))))
  }
}
