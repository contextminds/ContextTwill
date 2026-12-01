package org.rknown.backend.core.pekko

import org.apache.pekko
import org.apache.pekko.actor.typed.ActorSystem
import org.apache.pekko.pattern.AskTimeoutException
import org.rknown.backend.core.util.SerialProcessor

import scala.concurrent.duration.FiniteDuration
import scala.concurrent.{ExecutionContext, Future}

class LocalSerialProcessor(implicit ec: ExecutionContext, system: ActorSystem[_]) extends SerialProcessor {
  private val performingProcesses = collection.mutable.HashMap.empty[String, Future[_]]

  def enqueue[T](id: String, timeout: Option[FiniteDuration], f: => Future[T]): Future[T] = this.synchronized {
    val currentProcess = performingProcesses.getOrElse(id, Future.unit)
    lazy val timeoutFailedRes = Future.failed[T](new AskTimeoutException("Serial process timeout"))
    val (timeoutChecker, timeoutRes) = timeout match {
      case Some(timeout) =>
        val start = System.currentTimeMillis()
        (() => System.currentTimeMillis() - start < timeout.toMillis) -> pekko.pattern.after(timeout)(timeoutFailedRes)
      case None => (() => true) -> Future.never
    }
    val chainedProcess = currentProcess.transformWith { _ =>
      if (timeoutChecker()) {
        f
      } else {
        timeoutFailedRes
      }
    }
    performingProcesses.put(id, chainedProcess)
    chainedProcess.onComplete { _ =>
      this.synchronized {
        if (performingProcesses.get(id).contains(chainedProcess)) {
          performingProcesses.remove(id)
        }
      }
    }
    Future.firstCompletedOf(Iterator(chainedProcess, timeoutRes))
  }
}