package org.rknown.backend.core.util

import com.typesafe.scalalogging.Logger
import org.rknown.backend.core.util.PrettyPrinters.PimpedDuration

import scala.concurrent.duration.{Duration, FiniteDuration, MILLISECONDS}
import scala.concurrent.{ExecutionContext, Future}

/**
  * Created by Vaclav Zeman on 6. 3. 2018.
  */
trait HowLong {

  private val logger = Logger[HowLong]

  case class Stats(count: Int, totalTime: Duration, maxTime: Duration) {
    lazy val averageTime: Duration = Duration.fromNanos(totalTime.toNanos / count.toDouble)

    def +(time: Duration): Stats = Stats(count + 1, totalTime + time, if (time > maxTime) time else maxTime)

    override def toString: String = s"(count: $count, totalTime: ${totalTime.pretty(true)}, averageTime: ${averageTime.pretty(true)})"
  }

  private val times = collection.mutable.HashMap.empty[String, Stats]

  def howLong[T](message: String, silent: Boolean = false)(f: => T): T = if (logger.underlying.isInfoEnabled) {
    val time = System.nanoTime()
    val x = f
    val runningTime = Duration.fromNanos(System.nanoTime() - time)
    times.synchronized {
      times.update(message, times.getOrElse(message, Stats(0, Duration.Zero, Duration.Zero)) + runningTime)
    }
    if (!silent) logger.info(message + ": " + runningTime.toMillis + " ms")
    x
  } else {
    f
  }

  def flushAllResults(): Unit = {
    for ((message, stats) <- times) {
      logger.info("TOTAL - " + message + ": " + stats)
    }
    times.clear()
  }

  case class Start(start: Long) {
    def duration: FiniteDuration = FiniteDuration(System.currentTimeMillis() - start, MILLISECONDS)
  }

  def start: Start = Start(System.currentTimeMillis())

  private def logMeasuredProcess(msg: String, logThreshold: FiniteDuration, start: Start): Unit = {
    val dur = start.duration
    if (dur >= logThreshold) logger.info(s"[Process measured in ${dur.pretty}] [${dur.toMillis}] $msg")
  }

  def measureProcess[T](msg: String, logThreshold: FiniteDuration = Duration.Zero)(p: => T): T = {
    val _start = start
    try {
      p
    } finally {
      logMeasuredProcess(msg, logThreshold, _start)
    }
  }

  def measureAsyncProcess[T](msg: String, logThreshold: FiniteDuration = Duration.Zero)(p: => Future[T])(implicit ec: ExecutionContext): Future[T] = {
    val _start = start
    p.andThen { _ =>
      logMeasuredProcess(msg, logThreshold, _start)
    }
  }

}

object HowLong extends HowLong
