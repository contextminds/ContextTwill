package org.rknown.backend.core.proto

import org.apache.pekko.grpc.GrpcServiceException
import org.apache.pekko.grpc.scaladsl.Metadata
import org.apache.pekko.stream.BufferOverflowException
import com.typesafe.scalalogging.Logger
import io.grpc.Status
import org.rknown.backend.core.http.util.BasicExceptions.ValidationException
import org.rknown.backend.core.util.BasicExceptions
import org.rknown.backend.core.util.BasicExceptions.{NotImplementedException, QuotaExceeded, ServiceUnavailable}

import scala.concurrent.{ExecutionContext, Future}
import scala.util.{Failure, Success, Try}

object GrpcStatus {

  private val logger = Logger[GrpcStatus.type]

  private def mapError(status: Status, throwable: Throwable, metadata: Option[Metadata]) = {
    val finalStatus = if (throwable.isInstanceOf[ValidationException] || throwable.isInstanceOf[BasicExceptions.ValidationException]) {
      logger.warn(throwable.getMessage, throwable)
      Status.INVALID_ARGUMENT
    } else throwable match {
      case _: QuotaExceeded =>
        logger.warn(throwable.getMessage, throwable)
        Status.RESOURCE_EXHAUSTED
      case _: ServiceUnavailable | _: BufferOverflowException =>
        logger.error(throwable.getMessage, throwable)
        Status.UNAVAILABLE
      case _: NotImplementedException =>
        logger.warn(throwable.getMessage, throwable)
        Status.UNIMPLEMENTED
      case _ =>
        logger.error(throwable.getMessage, throwable)
        status
    }
    val enhancedStatus = Option(finalStatus.getDescription)
      .filter(_.nonEmpty)
      .map(_ => finalStatus)
      .getOrElse(finalStatus.withDescription(throwable.getMessage))
      .withCause(throwable)
    metadata.map(metadata => new GrpcServiceException(enhancedStatus, metadata)).getOrElse(new GrpcServiceException(enhancedStatus))
  }

  private def handleError[T](status: Status, metadata: Option[Metadata])(f: => T): T = try {
    f
  } catch {
    case th: Throwable if !th.isInstanceOf[GrpcServiceException] => throw mapError(status, th, metadata)
  }

  private def handleTryError[T](status: Status, metadata: Option[Metadata])(f: => Try[T]): T = handleError(status, metadata)(f) match {
    case Success(x) => x
    case Failure(th) => if (th.isInstanceOf[GrpcServiceException]) throw th else throw mapError(status, th, metadata)
  }

  private def handleFutureError[T](status: Status, metadata: Option[Metadata])(f: => Future[T])(implicit ec: ExecutionContext): Future[T] = handleError(status, metadata)(f).recover {
    case th if !th.isInstanceOf[GrpcServiceException] => throw mapError(status, th, metadata)
  }

  implicit class PimpedStatus(val status: Status) extends AnyVal {
    def handle[T](f: => T): T = handleError(status, None)(f)

    def handle[T](metadata: Metadata)(f: => T): T = handleError(status, Some(metadata))(f)

    def handle[T](f: => Future[T])(implicit ec: ExecutionContext): Future[T] = handleFutureError(status, None)(f)

    def handle[T](metadata: Metadata)(f: => Future[T])(implicit ec: ExecutionContext): Future[T] = handleFutureError(status, Some(metadata))(f)

    def handleTry[T](f: => Try[T]): T = handleTryError(status, None)(f)

    def handleTry[T](metadata: Metadata)(f: => Try[T]): T = handleTryError(status, Some(metadata))(f)

    def mapError(th: Throwable): Throwable = if (th.isInstanceOf[GrpcServiceException]) th else GrpcStatus.mapError(status, th, None)

    def mapError(th: Throwable, metadata: Metadata): Throwable = if (th.isInstanceOf[GrpcServiceException]) th else GrpcStatus.mapError(status, th, Some(metadata))

    def asGrpcException: Throwable = new GrpcServiceException(status)

    def asGrpcException(metadata: Metadata): Throwable = new GrpcServiceException(status, metadata)
  }

}
