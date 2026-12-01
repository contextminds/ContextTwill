package org.rknown.backend.core.proto

import org.apache.pekko.grpc.GrpcServiceException
import io.grpc.Status
import org.rknown.backend.core.proto.GrpcStatus.PimpedStatus
import org.rknown.backend.core.protobuf.models
import org.rknown.backend.core.util.BasicExceptions.ServiceException

import scala.concurrent.{ExecutionContext, Future}
import scala.language.reflectiveCalls

object ProtoConversions {

  trait ProtoWriter[S, T] {
    def write(model: S): T
  }

  trait ProtoReader[S, T] {
    def read(proto: S): T
  }

  trait Empty[T] {
    def empty: T
  }

  trait ProtoFormat[P, M] extends ProtoReader[P, M] with ProtoWriter[M, P]

  trait Conform[T] extends ProtoFormat[T, T] {
    final def read(proto: T): T = proto

    final def write(model: T): T = model
  }

  implicit class PimpedModelForProto[T](val x: T) extends AnyVal {
    def toProto[A](implicit protoWriter: ProtoWriter[T, A]): A = Status.INVALID_ARGUMENT.handle(protoWriter.write(x))

    def fromProto[A](implicit protoReader: ProtoReader[T, A]): A = Status.INVALID_ARGUMENT.handle(protoReader.read(x))
  }

  implicit class PimpedFutureModelForProto[T](val x: Future[T]) extends AnyVal {
    def toProtoIn[A](f: T => A)(implicit ec: ExecutionContext): Future[A] = Status.INTERNAL.handle(x).map(x => Status.INTERNAL.handle(f(x)))
  }

  private type ResponseWithStatus[T] = {
    def ok: Option[T]
    def error: Option[models.Error]
  }

  private type ResponseWithStatusOneOf[T] = {
    def response: ResponseWithStatus[T]
  }

  implicit class PimpedResponseWithStatus[T](val x: Future[ResponseWithStatusOneOf[T]]) extends AnyVal {
    def flatResponse(implicit ec: ExecutionContext): Future[T] = {
      val sourceEx = new ServiceException("client", "ClientError", "Client returned an error.", 500)

      def traceableException(th: Exception): Future[T] = {
        th.addSuppressed(sourceEx)
        Future.failed(th)
      }

      x.flatMap { x =>
        x.response.ok
          .map(Future.successful)
          .orElse(x.response.error.map(err => traceableException(new GrpcServiceException(Status.fromCodeValue(err.code).withDescription(err.msg)))))
          .getOrElse(traceableException(new GrpcServiceException(Status.UNKNOWN.withDescription("Invalid state of response with status."))))
      }
    }
  }

  //implicit def noDataToProtoEmpty(x: Future[NoData])(implicit ec: ExecutionContext): Future[com.google.protobuf.empty.Empty] = x.map(_ => com.google.protobuf.empty.Empty())

}