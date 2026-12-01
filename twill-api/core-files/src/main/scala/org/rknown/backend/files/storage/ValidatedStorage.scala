package org.rknown.backend.files.storage

import org.apache.pekko.NotUsed
import org.apache.pekko.actor.typed.ActorSystem
import org.apache.pekko.http.scaladsl.model.ContentType
import org.apache.pekko.stream.scaladsl.{Sink, Source}
import org.rknown.backend.core.util.BasicExceptions.{ServiceException, ValidationException}
import org.rknown.backend.core.util.FutureOps
import org.rknown.backend.core.util.FutureOps.NoData
import org.rknown.backend.core.validators.CommonValidators.{GreaterThanOrEqualsTo, LowerThanOrEqualsTo, NonEmpty, NonEmptyMaxLength}
import org.rknown.backend.core.validators.Validator
import org.rknown.backend.core.validators.Validator.PimpedAnyColl
import org.rknown.backend.files.{maxFileSize, maxKeyLength}
import org.rknown.backend.files.models.FileInfo
import org.rknown.backend.core.util.FutureOps.AutoFuture.tryFutureToFuture

import scala.collection.immutable.NumericRange
import scala.concurrent.{ExecutionContext, Future}
import scala.util.{Failure, Success, Try}

class ValidatedStorage(storage: Storage)(implicit ec: ExecutionContext, system: ActorSystem[_]) extends Storage {

  private def validatePath(path: String): Try[String] = {
    path.split('/').view.map(_.trim).filter(_.nonEmpty).validateItems(NonEmptyMaxLength(maxKeyLength)).flatMap { path =>
      Validator.validate(path.mkString("/"))(NonEmpty())
    }
  }

  private def validateContentType(contentType: String): Try[ContentType] = {
    ContentType.parse(contentType).fold(x => Failure(ValidationException("InvalidContentType", x.headOption.map(_.detail).getOrElse("Unspecified error"))), Success(_))
  }

  private def validateFileSize(size: Long): Try[Long] = {
    Validator.validate(size)(LowerThanOrEqualsTo(maxFileSize, msg = s"Max allowed file size is $maxFileSize bytes"))
  }

  def listFiles(key: String): Future[IndexedSeq[FileInfo]] = {
    Future.fromTry(validatePath(key)).flatMap(storage.listFiles)
  }

  def fileInfo(key: String): Future[Option[FileInfo]] = {
    Future.fromTry(validatePath(key)).flatMap(storage.fileInfo)
  }

  def copy(source: String, target: String, contentType: ContentType): Future[FutureOps.NoData] = {
    for {
      source <- validatePath(source)
      target <- validatePath(target)
    } yield {
      fileInfo(source).flatMap {
        case Some(fileInfo) => Future.fromTry(validateContentType(fileInfo.contentType.getOrElse("")))
          .flatMap(contentType => storage.copy(source, target, contentType))
        case None => Future.failed(ServiceException("CopyError", "FileNotFound", s"The source file was not found.", 404))
      }
    }
  }

  def copy(source: String, target: String): Future[NoData] = for {
    source <- validatePath(source)
    target <- validatePath(target)
  } yield {
    storage.copy(source, target)
  }

  def delete(key: String): Future[FutureOps.NoData] = Future.fromTry(validatePath(key)).flatMap(storage.delete)

  def deleteFolder(key: String): Future[FutureOps.NoData] = Future.fromTry(validatePath(key)).flatMap(storage.deleteFolder)

  def downloading(key: String, range: Option[NumericRange[Long]]): Source[Downloader.DownloadPart, NotUsed] = {
    validatePath(key) match {
      case Failure(th) => Source.failed(th)
      case Success(key) => storage.downloading(key, range.flatMap(x => if (x.end >= x.start && x.start >= 0) Some(x) else None))
    }
  }

  def uploading: Sink[Uploader.UploadPart, Future[FileInfo]] = storage.uploading

  def upload(source: Source[Uploader.UploadPart, _]): Future[FileInfo] = source.statefulMap(() => 0L -> 0L)({
    case (_, header: Uploader.UploadPart.Header) =>
      (for {
        key <- validatePath(header.key)
        size <- validateFileSize(header.size)
      } yield {
        (size -> 0L) -> Some(Uploader.UploadPart.Header(key, header.contentType, size, header.etag))
      }).get
    case ((maxSize, totalBytes), data: Uploader.UploadPart.Data) =>
      val nextTotalBytes = totalBytes + data.data.length
      if (maxSize >= 0 && nextTotalBytes > maxSize) throw ServiceException("UploadingError", "InvalidFileSize", s"The file size is greater than the declared size: $maxSize bytes.", 413)
      (maxSize -> nextTotalBytes) -> Some(Uploader.UploadPart.Data(data.data))
    case (meta, _) => meta -> None
  }, _ => None).collect {
    case Some(x) => x
  }.runWith(uploading)

}