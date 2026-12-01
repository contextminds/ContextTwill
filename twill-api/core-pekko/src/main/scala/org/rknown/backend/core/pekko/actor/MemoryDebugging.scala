package org.rknown.backend.core.pekko.actor

import org.apache.pekko.actor.typed.ActorSystem
import com.typesafe.scalalogging.Logger
import org.rknown.backend.core.util.PrettyPrinters

import java.util.concurrent.atomic.AtomicLong
import scala.concurrent.ExecutionContext
import scala.concurrent.duration.{DurationInt, FiniteDuration}
import scala.language.postfixOps

object MemoryDebugging {

  private val logger = Logger[MemoryDebugging.type]
  private val lastMemoryDump = new AtomicLong(0L)

  private def fetchMemory(): Long = {
    Runtime.getRuntime.gc()
    Runtime.getRuntime.totalMemory() - Runtime.getRuntime.freeMemory()
  }

  def start(interval: FiniteDuration = 2 minutes)(implicit system: ActorSystem[_], ec: ExecutionContext): Unit = {
    system.scheduler.scheduleWithFixedDelay(30 seconds, interval)(() => {
      val mem = fetchMemory()
      val oldMem = lastMemoryDump.get()
      if (math.abs(mem - oldMem) >= 10_000_000L) {
        lastMemoryDump.set(mem)
        logger.info(s"""[MemoryFootprint] $mem "${PrettyPrinters.prettyByteSize(mem)}"""")
      }
    })
  }

}
