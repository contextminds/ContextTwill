package org.rknown.backend.core.pekko

import org.apache.pekko.Done
import org.apache.pekko.stream.QueueOfferResult
import org.apache.pekko.stream.scaladsl.SourceQueueWithComplete

import scala.concurrent.{ExecutionContext, Future}
import scala.util.{Failure, Success}

class SyncSourceQueue[T](sourceQueue: SourceQueueWithComplete[T])(implicit ec: ExecutionContext) {

  private var queuing: Future[Done] = Future.successful(Done)
  private var closed: Boolean = false

  def complete(): Unit = {
    this.synchronized {
      if (!closed) {
        closed = true
        queuing.onComplete(_ => sourceQueue.complete())
      }
    }
  }

  def fail(ex: Throwable): Unit = this.synchronized {
    if (!closed) {
      closed = true
      queuing.onComplete(_ => sourceQueue.fail(ex))
    }
  }

  def watchCompletion(): Future[Done] = sourceQueue.watchCompletion()

  def offer(elem: T): Future[Done] = {
    this.synchronized {
      if (closed) {
        Future.failed(new Exception("Already closed"))
      } else {
        queuing = queuing.flatMap { _ =>
          sourceQueue.offer(elem).transform(_.flatMap {
            case QueueOfferResult.Enqueued => Success(Done)
            case QueueOfferResult.Failure(th) => Failure(th)
            case _ => Failure(new Exception("Unknown error"))
          })
        }
        queuing
      }
    }
  }
}
