package org.rknown.backend.files.storage.s3

import org.apache.pekko.actor.typed.ActorSystem
import org.apache.pekko.stream.Materializer
import org.rknown.backend.files.storage.Storage

import scala.concurrent.ExecutionContext

class S3Storage private(val bucket: String)(implicit system: ActorSystem[_], protected val ec: ExecutionContext) extends Storage with S3Uploader with S3Downloader with S3Deleter with S3Browser with S3Copier with S3Settings {
  protected def mat: Materializer = {
    implicitly[Materializer]
  }
}

object S3Storage {
  def apply(bucket: String)(implicit system: ActorSystem[_], ec: ExecutionContext): S3Storage = new S3Storage(bucket)
}