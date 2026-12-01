package org.rknown.backend.core.http.util

import org.apache.pekko.event.Logging.LogLevel
import org.apache.pekko.event.{Logging, LoggingAdapter}
import org.apache.pekko.http.scaladsl.model.{AttributeKey, HttpRequest, RemoteAddress}
import org.apache.pekko.http.scaladsl.server.Directives._
import org.apache.pekko.http.scaladsl.server.RouteResult.{Complete, Rejected}
import org.apache.pekko.http.scaladsl.server.directives.BasicDirectives.mapRouteResult
import org.apache.pekko.http.scaladsl.server.directives.{LogEntry, LoggingMagnet}
import org.apache.pekko.http.scaladsl.server._
import org.rknown.backend.core.http.util.BasicExceptions.{ExclusiveAccessException, ValidationException}
import org.rknown.backend.core.util.KeyLock

import scala.concurrent.{ExecutionContext, Future}

/**
  * Created by Vaclav Zeman on 24. 8. 2017.
  */
object BasicDirectives {

  def exclusiveAccess(env: String, key: String, conflict: Option[Throwable] = None)(implicit ec: ExecutionContext): Directive0 = Directive { inner =>
    context => KeyLock.tryLockFuture(env, key)(inner(())(context)).flatMap {
      case Some(result) => Future.successful(result)
      case None => Future.failed(conflict.getOrElse(ExclusiveAccessException(env, key)))
    }
  }

  private def pekkoResponseTimeLoggingFunction(loggingAdapter: LoggingAdapter, requestTimestamp: Long, ip: RemoteAddress, crc: ConcurrentRequestsCounter, level: LogLevel = Logging.InfoLevel)(req: HttpRequest)(res: RouteResult): Unit = {
    val responseTimestamp: Long = System.nanoTime
    val elapsedTime: Long = (responseTimestamp - requestTimestamp) / 1000000
    val entry = res match {
      case Complete(resp) =>
        val namespace = resp.attribute(Namespace.key).getOrElse(Namespace.empty)
        val loggingString = s"""[Logged Request] ${ip.toOption.map(_.getHostAddress + " ").getOrElse("")} ${req.method.value} [${req.uri}] [${namespace.toString}] ${resp.status.intValue()} $elapsedTime ${crc.value + 1}"""
        LogEntry(loggingString, level)
      case Rejected(reason) =>
        LogEntry(s"""[Rejected Request] ${ip.toOption.map(_.getHostAddress + " ").getOrElse("")} ${req.method.value} [${req.uri}] $elapsedTime ${crc.value + 1} "${reason.mkString(",").replace('"', '\'')}"""", level)
    }
    entry.logTo(loggingAdapter)
  }

  private def printResponseTime(ip: RemoteAddress, crc: ConcurrentRequestsCounter)(log: LoggingAdapter) = {
    val requestTimestamp = System.nanoTime
    crc.start()
    pekkoResponseTimeLoggingFunction(log, requestTimestamp, ip, crc) _
  }

  def logResponseTime(ip: RemoteAddress, crc: ConcurrentRequestsCounter)(route: Route)(implicit ec: ExecutionContext): Route = logRequestResult(LoggingMagnet(printResponseTime(ip, crc))) {
    route.andThen { res =>
      res.onComplete(_ => crc.end())
      res
    }
  }

  def namedPathPrefix[L](pm: PathMatcher[L], name: String): Directive[L] = pathPrefix(pm) & namespace(name)

  def namedPath[L](pm: PathMatcher[L], name: String): Directive[L] = path(pm) & namespace(name)

  def namespace(name: String): Directive0 = mapResponse(x => x.addAttribute(Namespace.key, x.attribute(Namespace.key).getOrElse(Namespace.empty) + name))

  def exists[T](route: T => Route)(optFuture: Future[Option[T]]): Route = onSuccess(optFuture) {
    case Some(x) => route(x)
    case None => reject(BasicRejections.NotFoundRejection)
  }

  def exists[T](optFuture: Future[Option[T]])(route: T => Route): Route = exists(route)(optFuture)

  def rejectEmptyResponseWith404: Directive0 = mapRouteResult {
    case Complete(response) if response.entity.isKnownEmpty => Rejected(List(BasicRejections.NotFoundRejection))
    case x => x
  }

  def rejectEmptyResponseWith400(code: String, msg: String): Directive0 = mapRouteResult {
    case Complete(response) if response.entity.isKnownEmpty => Rejected(List(ValidationException(code, msg)))
    case x => x
  }

  def attributes[T1](implicit key1: AttributeKey[T1]): Directive1[T1] = attribute(key1)

  def attributes[T1, T2](implicit key1: AttributeKey[T1], key2: AttributeKey[T2]): Directive[(T1, T2)] = Directive { inner =>
      ctx => attribute(key1)(x1 => attribute(key2)(x2 => inner(x1, x2)))(ctx)
    }

  def attributes[T1, T2, T3](implicit key1: AttributeKey[T1], key2: AttributeKey[T2], key3: AttributeKey[T3]): Directive[(T1, T2, T3)] = Directive { inner =>
    ctx => attribute(key1)(x1 => attribute(key2)(x2 => attribute(key3)(x3 => inner(x1, x2, x3))))(ctx)
  }

  def withAttributes[T](value: T)(implicit key: AttributeKey[T]): Directive0 = mapRequest(r => r.addAttribute(key, value))

  def withAttributes[T1, T2](value1: T1, value2: T2)(implicit key1: AttributeKey[T1], key2: AttributeKey[T2]): Directive0 = mapRequest(r => r.addAttribute(key1, value1).addAttribute(key2, value2))

  def withAttributes[T1, T2, T3](value1: T1, value2: T2, value3: T3)(implicit key1: AttributeKey[T1], key2: AttributeKey[T2], key3: AttributeKey[T3]): Directive0 = mapRequest(r => r.addAttribute(key1, value1).addAttribute(key2, value2).addAttribute(key3, value3))

  def conditionalDirective[T](f: => Boolean)(d: => Directive0): Directive0 = if (f) d else pass
}
