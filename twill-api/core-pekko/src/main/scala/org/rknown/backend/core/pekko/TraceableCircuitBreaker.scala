package org.rknown.backend.core.pekko

import org.apache.pekko.pattern.CircuitBreaker
import org.apache.pekko.stream.scaladsl.Source
import org.rknown.backend.core.pekko.TraceableCircuitBreaker.TraceableCircuitBreakerException
import org.rknown.backend.core.util.HowLong
import org.rknown.backend.core.util.HowLong.Start

import scala.annotation.tailrec
import scala.concurrent.duration.{Duration, DurationInt}
import scala.concurrent.{Await, ExecutionContext, Future}
import scala.language.{implicitConversions, postfixOps}
import scala.util.control.NoStackTrace

class TraceableCircuitBreaker(val breaker: CircuitBreaker, name: String) {

  private val tracedExceptions = collection.concurrent.TrieMap.empty[String, Start]

  @tailrec
  private def shouldTraceException(name: String): Boolean = {
    tracedExceptions.get(name) match {
      case Some(value) =>
        if (value.duration > (5 minutes)) {
          tracedExceptions.remove(name, value)
          shouldTraceException(name)
        } else {
          false
        }
      case None =>
        tracedExceptions.putIfAbsent(name, HowLong.start) match {
          case Some(_) => shouldTraceException(name)
          case None => true
        }
    }
  }

  private def withTraceableCircuitBreakerAndThrowable[T](traceableTh: Throwable, body: => Future[T])(implicit ec: ExecutionContext): Future[T] = {
    breaker.withCircuitBreaker(body).recoverWith {
      case th: NoStackTrace =>
        if (shouldTraceException(th.getClass.getName)) {
          traceableTh.addSuppressed(th)
          Future.failed(traceableTh)
        } else {
          Future.failed(th)
        }
    }
  }

  def withTraceableCircuitBreaker[T](body: => Future[T])(implicit ec: ExecutionContext): Future[T] = {
    val traceableTh = new TraceableCircuitBreakerException(name)
    withTraceableCircuitBreakerAndThrowable(traceableTh, body)
  }

  def withTraceableCircuitBreakerInStream[T, M](source: Source[T, M])(implicit ec: ExecutionContext): Source[T, Future[M]] = {
    val traceableTh = new TraceableCircuitBreakerException(name)
    Source.lazyFutureSource(() => withTraceableCircuitBreakerAndThrowable(traceableTh, Future.successful(source))).mapError { th =>
      Await.result(withTraceableCircuitBreakerAndThrowable(traceableTh, Future.failed(th)), Duration.Inf)
    }
  }
}

object TraceableCircuitBreaker {

  implicit def traceableCircuitBreakerToCircuitBreaker(tcb: TraceableCircuitBreaker): CircuitBreaker = tcb.breaker

  implicit class PimpedCircuitBreaker(val breaker: CircuitBreaker) extends AnyVal {
    def traceable(name: String): TraceableCircuitBreaker = new TraceableCircuitBreaker(breaker, name)
  }

  class TraceableCircuitBreakerException(name: String) extends Exception(s"Circuit breaker traceable exception: $name")

}
