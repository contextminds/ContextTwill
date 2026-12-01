package org.rknown.backend.core.util

import scala.concurrent.Future
import scala.concurrent.duration.{Duration, FiniteDuration}

trait SerialProcessor {
  def enqueue[T](id: String, timeout: Option[FiniteDuration], f: => Future[T]): Future[T]
}

object SerialProcessor {
  def apply[T](id: String, timeout: Duration = Duration.Inf)(f: => Future[T])(implicit sp: SerialProcessor): Future[T] = sp.enqueue(
    id,
    timeout match {
      case x: FiniteDuration => Some(x)
      case _ => None
    },
    f
  )
}