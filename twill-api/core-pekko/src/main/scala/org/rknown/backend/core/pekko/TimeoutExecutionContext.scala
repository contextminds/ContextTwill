package org.rknown.backend.core.pekko

import org.apache.pekko.actor.Cancellable
import org.apache.pekko.actor.typed.Scheduler
import org.apache.pekko.util.Timeout
import com.typesafe.scalalogging.Logger

import java.util.concurrent._
import java.util.concurrent.atomic.AtomicInteger
import scala.annotation.tailrec
import scala.concurrent.duration.FiniteDuration
import scala.concurrent.{ExecutionContext, Future, Promise}
import scala.util.control.NonFatal

class TimeoutExecutionContext private(maxIdleThreads: Int, timeout: Timeout)(implicit scheduler: Scheduler, executionContext: ExecutionContext) extends ExecutionContext {
  private val logger = Logger[TimeoutExecutionContext]

  private val idle = new LinkedBlockingDeque[(ThreadTask, Thread)](maxIdleThreads)

  private val createdThreads = new AtomicInteger(0)
  private val stoppedThreads = new AtomicInteger(0)
  @volatile private var closed = false

  private class ThreadTask extends Runnable {
    @volatile private var stopped = false
    @volatile private var task = new CompletableFuture[(Runnable, Cancellable)]()
    @volatile private var idleTime = System.currentTimeMillis()

    def putTask(job: Runnable, watcher: Cancellable): Unit = task.complete(job -> watcher)

    def isValid: Boolean = idleTime + timeout.duration.toMillis > System.currentTimeMillis()

    def stop(): Unit = {
      stopped = true
      task.complete(new Runnable {
        def run(): Unit = ()
      } -> new Cancellable {
        def cancel(): Boolean = true

        def isCancelled: Boolean = true
      })
    }

    def run(): Unit = {
      try {
        while (!stopped && !closed) {
          val (job, watcher) = task.get()
          try {
            job.run()
          } catch {
            case NonFatal(e) => logger.error("Task exception", e)
          } finally {
            watcher.cancel()
          }
          task = new CompletableFuture()
          idleTime = System.currentTimeMillis()
          if (Thread.interrupted()) stopped = true
          if (!stopped && !closed) {
            val enqueued = idle.offerFirst(this -> Thread.currentThread())
            if (!enqueued) {
              stopped = true
            }
          }
        }
      } finally {
        stoppedThreads.incrementAndGet()
      }
    }
  }

  private val cron = scheduler.scheduleWithFixedDelay(timeout.duration, timeout.duration)(() => {
    @tailrec
    def checkPeek(): Unit = {
      Option(idle.peekLast()).filter(!_._1.isValid).flatMap(_ => Option(idle.pollLast())) match {
        case Some(t@(tt, _)) => if (!tt.isValid || !idle.offerLast(t)) {
          tt.stop()
          checkPeek()
        }
        case None =>
      }
    }

    checkPeek()
    logStatus()
  })

  def logStatus(): Unit = {
    val ct = createdThreads.get()
    val st = stoppedThreads.get()
    logger.info(s"TimeoutExecutionContext: #createdThreads = $ct, #stoppedThreads = $st, #activeThreads = ${ct - st}, #idleQueue = ${idle.size()}).")
  }

  def execute(runnable: Runnable): Unit = {
    val (threadTask, thread) = Iterator.continually(Option(idle.pollFirst())).find {
      case Some((tt, thread)) => if (tt.isValid && thread.isAlive) true else {
        tt.stop()
        false
      }
      case None => true
    }.flatten.getOrElse {
      val threadTask = new ThreadTask
      val thread = new Thread(threadTask)
      thread.start()
      createdThreads.incrementAndGet()
      threadTask -> thread
    }
    val watcher = scheduler.scheduleOnce(timeout.duration, () => {
      if (thread.isAlive) {
        thread.interrupt()
        logger.warn(s"Timeout [${timeout.duration}] for an executing task. The thread should be interrupted.")
      }
    })
    threadTask.putTask(runnable, watcher)
  }

  def reportFailure(cause: Throwable): Unit = logger.error("Error in a task", cause)

  def shutdown(): Unit = {
    cron.cancel()
    closed = true
    while (!idle.isEmpty) Option(idle.poll()).foreach(_._1.stop())
    logStatus()
  }
}

object TimeoutExecutionContext {
  def apply(maxIdleThreads: Int, timeout: Timeout)(implicit scheduler: Scheduler, executionContext: ExecutionContext): TimeoutExecutionContext = new TimeoutExecutionContext(maxIdleThreads, timeout)(scheduler, executionContext)

  implicit class PimpedFutureForTimeout[T](val future: Future[T]) extends AnyVal {
    def withTimeout(finiteDuration: FiniteDuration)(implicit scheduler: Scheduler, ec: ExecutionContext): Future[T] = {
      val timeout = Promise[T]()
      val cron = scheduler.scheduleOnce(finiteDuration, () => {
        timeout.failure(new TimeoutException(s"Future task timeout, after $timeout."))
      })
      future.onComplete(x => {
        cron.cancel()
        timeout.tryComplete(x)
      })
      Future.firstCompletedOf(List(future, timeout.future))
    }
  }
}