package org.rknown.backend.files.storage.s3

import org.apache.pekko.stream.connectors.s3.S3Headers
import org.apache.pekko.stream.connectors.s3.scaladsl.S3
import org.rknown.backend.core.util.FutureOps
import org.rknown.backend.files.storage.Deleter

import scala.concurrent.Future

trait S3Deleter extends Deleter with S3Settings {
  def delete(key: String): Future[FutureOps.NoData] = {
    S3.deleteObject(bucket, key).run().map(_ => FutureOps.NoData)
  }

  def deleteFolder(key: String): Future[FutureOps.NoData] = {
    S3.deleteObjectsByPrefix(bucket, Some(s"$key/")).run().map(_ => FutureOps.NoData)
  }
}
