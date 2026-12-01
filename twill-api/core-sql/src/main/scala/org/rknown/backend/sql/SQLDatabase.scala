package org.rknown.backend.sql

import com.typesafe.scalalogging.Logger
import org.apache.pekko.actor.CoordinatedShutdown
import org.apache.pekko.actor.typed.ActorSystem
import org.apache.pekko.actor.typed.scaladsl.adapter.TypedSchedulerOps
import org.apache.pekko.pattern.CircuitBreaker
import org.apache.pekko.stream.scaladsl.Source
import org.apache.pekko.{Done, NotUsed}
import org.rknown.backend.core.Conf
import org.rknown.backend.core.pekko.TraceableCircuitBreaker.PimpedCircuitBreaker
import org.rknown.backend.core.util.PrettyPrinters.PimpedDuration
import slick.basic.DatabaseConfig
import slick.dbio.{DBIOAction, NoStream, Streaming}
import slick.jdbc.JdbcProfile
import slick.util.TreePrinter

import scala.concurrent.duration.{DurationInt, FiniteDuration, NANOSECONDS}
import scala.concurrent.{ExecutionContext, Future}
import scala.language.postfixOps
import scala.util.Try
import scala.util.control.NonFatal

trait SQLDatabase[T <: JdbcProfile] {
  val profile: T

  def run[R](a: DBIOAction[R, NoStream, _]): Future[R]

  def stream[R](a: DBIOAction[_, Streaming[R], _], fetchSize: Int = 1000): Source[R, NotUsed]
}

object SQLDatabase {

  trait Settings[T <: JdbcProfile] {
    def profileName: String

    def profile: T

    def initializeSchema: DBIOAction[Unit, NoStream, _]

    def preparedStreamedQuery[R](a: DBIOAction[_, Streaming[R], _], fetchSize: Int, db: SQLDatabase[T]): DBIOAction[_, Streaming[R], _]
  }

  def create[T <: JdbcProfile](settings: Settings[T])(implicit system: ActorSystem[_], ec: ExecutionContext): Future[SQLDatabase[T]] = Future {
    val thresholdPath = s"${settings.profileName}.slow-action-threshold"
    val slowActionThresholdNanos = Conf[FiniteDuration](thresholdPath).toOption.map(_.toNanos)
    slowActionThresholdNanos.foreach(threshold => require(threshold >= 0, s"$thresholdPath must be non-negative"))
    val db = DatabaseConfig.forConfig[JdbcProfile](settings.profileName)
    val logger = Logger(getClass)
    val breaker = new CircuitBreaker(
      system.scheduler.toClassic,
      10,
      5 seconds,
      5 seconds
    ).traceable("SQLDatabase")
    CoordinatedShutdown(system).addTask(CoordinatedShutdown.PhaseBeforeActorSystemTerminate, "SQLDatabase close") { () =>
      Future {
        db.db.close()
        println("SQLDatabase closed")
        Done
      }
    }
    logger.info("Initializing SQLDatabase schema.")
    Future.fromTry(Try(settings.initializeSchema)).flatMap(action => db.db.run(action))(ExecutionContext.parasitic).map { _ =>
      logger.info("SQLDatabase schema is ready.")
      new SQLDatabase[T] {
        val profile: T = settings.profile

        def run[R](a: DBIOAction[R, NoStream, _]): Future[R] = slowActionThresholdNanos match {
          case None => breaker.withTraceableCircuitBreaker(db.db.run(a))
          case Some(thresholdNanos) =>
            val ex = new SlowActionThresholdException
            val started = System.nanoTime()
            val result = breaker.withTraceableCircuitBreaker(db.db.run(a))
            result.onComplete { _ =>
              val elapsedNanos = System.nanoTime() - started
              if (elapsedNanos > thresholdNanos) {
                logger.warn(s"Slow Slick action (${FiniteDuration(elapsedNanos, NANOSECONDS).pretty}, threshold " +
                  s"${FiniteDuration(thresholdNanos, NANOSECONDS).pretty}): ${TreePrinter().get(a)}", ex)
              }
            }(ExecutionContext.parasitic)
            result
        }

        def stream[R](a: DBIOAction[_, Streaming[R], _], fetchSize: Int): Source[R, NotUsed] = {
          //we need these settings for postgres streaming
          val streamingStmt = settings.preparedStreamedQuery(a, fetchSize, this)
          breaker.withTraceableCircuitBreakerInStream(Source.fromPublisher(db.db.stream(streamingStmt))).mapMaterializedValue(_ => NotUsed)
        }
      }
    }(ExecutionContext.parasitic).recoverWith {
      case NonFatal(error) =>
        logger.error("SQLDatabase schema initialization failed.", error)
        Future {
          try db.db.close()
          catch { case NonFatal(closeError) => error.addSuppressed(closeError) }
          throw error
        }
    }
  }.flatMap(identity)(ExecutionContext.parasitic)

  private class SlowActionThresholdException extends Exception("Slow action threshold exceeded")

}
