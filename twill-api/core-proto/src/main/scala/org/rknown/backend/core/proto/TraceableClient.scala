package org.rknown.backend.core.proto

import org.apache.pekko.grpc.GrpcSingleResponse
import org.apache.pekko.grpc.scaladsl.SingleResponseRequestBuilder
import org.apache.pekko.util.ByteString
import org.rknown.backend.core.util.BasicExceptions.ServiceException

import java.lang.reflect.{Method, Proxy}
import scala.concurrent.{ExecutionContext, Future}
import scala.reflect.ClassTag

object TraceableClient {

  private def trace[T](x: Future[T])(implicit ec: ExecutionContext): Future[T] = {
    val tr = new ServiceException("client", "ClientError", "Client returned an error.", 500)
    x.recoverWith {
      case th: Throwable =>
        th.addSuppressed(tr)
        Future.failed(th)
    }
  }

  private class Builder[Req, Res](x: SingleResponseRequestBuilder[Req, Res])(implicit ec: ExecutionContext) extends SingleResponseRequestBuilder[Req, Res] {
    def addHeader(key: String, value: String): SingleResponseRequestBuilder[Req, Res] = new Builder(x.addHeader(key, value))

    def addHeader(key: String, value: ByteString): SingleResponseRequestBuilder[Req, Res] = new Builder(x.addHeader(key, value))

    def invoke(request: Req): Future[Res] = trace(x.invoke(request))

    def invokeWithMetadata(request: Req): Future[GrpcSingleResponse[Res]] = trace(x.invokeWithMetadata(request))
  }

  def apply[T](x: T)(implicit tag: ClassTag[T], ec: ExecutionContext): T = {
    val _class = tag.runtimeClass
    Proxy.newProxyInstance(_class.getClassLoader, Array[Class[_]](_class), (_: Any, method: Method, objects: Array[AnyRef]) => {
      val res = method.invoke(x, objects: _*)
      res match {
        case x: Future[_] => trace(x)
        case x: SingleResponseRequestBuilder[_, _] => new Builder(x)
        case x => x
      }
    }).asInstanceOf[T]
  }

}