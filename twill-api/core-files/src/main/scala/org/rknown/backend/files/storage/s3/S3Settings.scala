package org.rknown.backend.files.storage.s3

import org.apache.pekko.stream.Materializer

import scala.concurrent.ExecutionContext

trait S3Settings {
  val bucket: String
  implicit protected def mat: Materializer
  implicit protected def ec: ExecutionContext
}
