package org.rknown.backend.files.storage.s3

import org.apache.pekko.stream.OverflowStrategy
import org.apache.pekko.stream.connectors.s3.scaladsl.S3
import org.apache.pekko.stream.connectors.s3.{MultipartUploadResult, S3Exception, S3Headers}
import org.apache.pekko.stream.scaladsl.{Keep, Sink, Source, SourceQueueWithComplete}
import org.apache.pekko.util.ByteString
import org.rknown.backend.core.util.BasicExceptions.{Conflict, ServiceException}
import org.rknown.backend.files.models.FileInfo
import org.rknown.backend.files.storage.Uploader

import java.time.Instant
import scala.concurrent.Future

trait S3Uploader extends Uploader with S3Settings {

  self: S3Browser =>

  private sealed trait UploadingState

  private case object Start extends UploadingState

  private case class Receiving(source: SourceQueueWithComplete[ByteString], result: Future[MultipartUploadResult], header: Uploader.UploadPart.Header) extends UploadingState

  def uploading: Sink[Uploader.UploadPart, Future[FileInfo]] = {
    Sink.foldAsync[UploadingState, Uploader.UploadPart](Start) {
      case (Start, header: Uploader.UploadPart.Header) => Future {
        val headers = header.etag.map(x => S3Headers.empty.withCustomHeaders(Map("If-Match" -> x))).getOrElse(S3Headers.empty)
        val (queue, res) = Source.queue(3, OverflowStrategy.backpressure).toMat(S3.multipartUploadWithHeaders(bucket, header.key, header.contentType, s3Headers = headers))(Keep.both).run()
        Receiving(queue, res, header)
      }
      case (msg@Receiving(source, _, _), Uploader.UploadPart.Data(data)) =>
        if (data.isEmpty) {
          Future.successful(msg)
          //source.complete()
          //source.watchCompletion().map(_ => msg)
        } else {
          source.offer(data).flatMap(x => if (x.isEnqueued) {
            Future.successful(msg)
          } else {
            val error = ServiceException("UploadingError", "EnqueueError", "The chunk could not be buffered.")
            source.fail(error)
            Future.failed(error)
          })
        }
      case (Receiving(source, _, _), _) =>
        val error = ServiceException("UploadingError", "InvalidState", "Invalid state.")
        source.fail(error)
        Future.failed(error)
      case _ => Future.failed(ServiceException("UploadingError", "InvalidStartState", "Invalid start state."))
    }.mapMaterializedValue(_.flatMap[FileInfo] {
      case Receiving(source, result, header) =>
        source.complete()
        result.map(x => FileInfo(x.key, header.size, Instant.now(), Some(header.contentType.toString()), x.eTag)).recoverWith {
          case th: S3Exception if Iterator(412, 409).contains(th.statusCode.intValue()) => self.fileInfo(header.key).flatMap(x => Future.failed(Conflict("uploading file", header.etag.getOrElse("None"), x.map(_.etag).getOrElse(""))))
        }
      case Start => Future.failed(ServiceException("UploadingError", "InvalidResultState", "Invalid result state."))
    })
  }

  def upload(source: Source[Uploader.UploadPart, _]): Future[FileInfo] = {
    source.runWith(uploading)
  }
}
