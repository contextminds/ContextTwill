package org.rknown.backend.api.s3

import org.apache.pekko.stream.UniqueKillSwitch

import java.util.concurrent.Semaphore
import java.util.concurrent.atomic.AtomicBoolean
import scala.collection.mutable
import scala.concurrent.{ExecutionContext, Future}

final class S3Transfer private[s3](releasePermit: () => Unit) {
  private val released = new AtomicBoolean(false)
  private var canceled = false
  private var stream: Option[UniqueKillSwitch] = None
  def attach(killSwitch: UniqueKillSwitch): Unit = synchronized {
    stream = Some(killSwitch)
    if (canceled) killSwitch.abort(S3Protocol.operationAborted)
  }
  def cancel(): Unit = synchronized {
    canceled = true
    stream.foreach(_.abort(S3Protocol.operationAborted))
  }
  def check(): Unit = synchronized { if (canceled) throw S3Protocol.operationAborted }
  def release(): Unit = if (released.compareAndSet(false, true)) releasePermit()
}

final class S3Transfers(maximum: Int) {
  private val permits = new Semaphore(maximum)
  private val active = mutable.Set.empty[S3Transfer]
  private var stopping = false
  def acquire(): S3Transfer = synchronized {
    if (stopping) throw S3Error(503, "ServiceUnavailable", "S3 is shutting down")
    if (!permits.tryAcquire()) throw S3Error(503, "SlowDown", "Too many concurrent transfers")
    var transfer: S3Transfer = null
    transfer = new S3Transfer(() => synchronized { active.remove(transfer); permits.release(); () })
    active.add(transfer)
    transfer
  }
  def use[A](operation: S3Transfer => Future[A])(implicit ec: ExecutionContext): Future[A] = {
    val transfer = acquire()
    val result = try operation(transfer) catch { case scala.util.control.NonFatal(e) => Future.failed(e) }
    result.andThen {
      case scala.util.Failure(_) => transfer.cancel(); transfer.release()
      case _ => transfer.release()
    }
  }
  def stop(): Unit = synchronized { stopping = true; active.foreach(_.cancel()) }
  def activeCount: Int = synchronized { active.size }
}
