package org.rknown.backend.sql

import com.typesafe.scalalogging.Logger
import org.rknown.backend.core.util.PrettyPrinters.PimpedDuration
import org.slf4j.LoggerFactory
import slick.compiler.{CompilerState, Phase, QueryCompiler}
import slick.util.{SlickLogger, TreePrinter}

import scala.concurrent.duration.{FiniteDuration, NANOSECONDS}

private[sql] final class SlowQueryCompilation(underlying: QueryCompiler, threshold: FiniteDuration)
  extends QueryCompiler(underlying.phases) {

  // Preserve Slick logger names so existing compiler and benchmark settings still apply.
  override protected[this] lazy val logger =
    new SlickLogger(LoggerFactory.getLogger("slick.compiler.QueryCompiler"))

  override protected[this] lazy val benchmarkLogger =
    new SlickLogger(LoggerFactory.getLogger("slick.compiler.QueryCompilerBenchmark"))

  private val slowLogger = Logger[SlowQueryCompilation]
  private val thresholdNanos = threshold.toNanos

  override protected[this] def runPhases(it: Iterator[Phase], state: CompilerState): CompilerState = {
    val started = System.nanoTime()
    val result = super.runPhases(it, state)
    val elapsedNanos = System.nanoTime() - started
    if (elapsedNanos > thresholdNanos) {
      // Compilation is synchronous, so the caller is still on the stack here.
      slowLogger.warn(s"Slow Slick compilation (${FiniteDuration(elapsedNanos, NANOSECONDS).pretty}, threshold " +
        s"${threshold.pretty}):\n${TreePrinter().get(result.tree)}", new SlowQueryCompilationException)
    }
    result
  }

  private class SlowQueryCompilationException extends Exception("Slow Slick compilation threshold exceeded")
}
