package org.rknown.backend.files.storage.s3

import org.apache.pekko.NotUsed
import org.apache.pekko.http.scaladsl.model.headers.ByteRange
import org.apache.pekko.stream.connectors.s3.S3Exception
import org.apache.pekko.stream.connectors.s3.scaladsl.S3
import org.apache.pekko.stream.scaladsl.Source
import org.rknown.backend.core.util.BasicExceptions.ServiceException
import org.rknown.backend.files.storage.Downloader

import scala.collection.immutable.NumericRange

trait S3Downloader extends Downloader with S3Settings {

  def downloading(key: String, range: Option[NumericRange[Long]]): Source[Downloader.DownloadPart, NotUsed] = {
    Source.lazyFutureSource(() => {
      val (header, source) = S3.getObject(bucket, key, range.map(x => ByteRange(x.start, x.end))).preMaterialize()
      header.map { metadata =>
        Source.single[Downloader.DownloadPart](Downloader.DownloadPart.Header(metadata.contentType.getOrElse("application/octet-stream"), metadata.contentLength, metadata.lastModified, metadata.eTag.getOrElse("")))
          .concat(source.map(bytes => Downloader.DownloadPart.Data(bytes)))
      }
    }).mapMaterializedValue(_ => NotUsed).mapError {
      case s3: S3Exception if s3.statusCode.intValue() == 404 => ServiceException("DownloadingError", "FileNotFound", "The file was not found.", 404)
    }
  }

}