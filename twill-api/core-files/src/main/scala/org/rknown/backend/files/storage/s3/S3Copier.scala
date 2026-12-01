package org.rknown.backend.files.storage.s3

import org.apache.pekko.http.scaladsl.model.ContentType
import org.apache.pekko.stream.connectors.s3.scaladsl.S3
import org.rknown.backend.core.util.BasicExceptions.ServiceException
import org.rknown.backend.core.util.FutureOps.NoData
import org.rknown.backend.files.storage.Copier

import scala.concurrent.Future

trait S3Copier extends Copier with S3Settings {
  self: S3Browser =>

  def copy(source: String, target: String, contentType: ContentType): Future[NoData] = {
    S3.multipartCopy(bucket, source, bucket, target, contentType = contentType).run().map(_ => NoData)
  }

  def copy(source: String, target: String): Future[NoData] = self.fileInfo(source).flatMap {
    case Some(fileInfo) => fileInfo.contentTypeModel match {
      case Some(ct) => copy(source, target, ct)
      case None => Future.failed(ServiceException("CopyError", "InvalidContentType", "The source content file is not valid."))
    }
    case None => Future.failed(ServiceException("CopyError", "FileNotFound", "The source file was not found.", 404))
  }
}
