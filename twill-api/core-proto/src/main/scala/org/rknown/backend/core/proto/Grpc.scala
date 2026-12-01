package org.rknown.backend.core.proto

import configs.ConfigMemorySize
import io.grpc.Status
import org.apache.pekko.Done
import org.apache.pekko.actor.CoordinatedShutdown
import org.apache.pekko.actor.typed.{ActorRef, ActorSystem}
import org.apache.pekko.grpc.internal.GrpcResponseHelpers
import org.apache.pekko.grpc.scaladsl.ServiceHandler
import org.apache.pekko.grpc.{GrpcClientSettings, GrpcProtocol, GrpcServiceException, Trailers}
import org.apache.pekko.http.scaladsl.Http
import org.apache.pekko.http.scaladsl.model.{HttpRequest, HttpResponse}
import org.apache.pekko.http.scaladsl.server.{Route, RouteResult}
import org.rknown.backend.core.Conf
import org.rknown.backend.core.proto.Grpc._
import org.rknown.backend.core.util.FutureOps.PimpedFuture

import java.io.File
import java.util.concurrent.ForkJoinPool
import scala.concurrent.duration.{Duration, DurationInt, FiniteDuration, SECONDS}
import scala.concurrent.{Await, ExecutionContext, Future, Promise}
import scala.io.StdIn
import scala.language.postfixOps
import scala.util.{Failure, Success}

class Grpc private(actor: ActorRef[Command], handler: PartialFunction[HttpRequest, Future[HttpResponse]], route: Option[Route], settings: GrpcSettings)(implicit system: ActorSystem[_]) {

  private implicit val ec: ExecutionContext = system.executionContext

  def bind(): Future[Unit] = try {
    val mergedHandler = route.map(route => ServiceHandler.concatOrNotFound(handler, PartialFunction.fromFunction(RouteResult.routeToFunction(route)))).getOrElse(handler)
    val timeoutHandler: HttpRequest => Future[HttpResponse] = request => {
      val res = mergedHandler(request)
      val requestTimeout = request.headers.view.flatMap(header => if (header.is("request-timeout")) header.value().toLongOption.map(Duration(_, SECONDS)) else None).headOption.getOrElse(settings.requestTimeout)
      requestTimeout match {
        case requestTimeout: FiniteDuration =>
          val timeoutError = Promise[HttpResponse]()
          val timeoutScheduler = system.scheduler.scheduleOnce(requestTimeout, () => {
            GrpcProtocol.negotiate(request) match {
              case Some((_, writer)) => timeoutError.success(GrpcResponseHelpers.status(Trailers(Status.DEADLINE_EXCEEDED))(writer))
              case None => timeoutError.failure(new GrpcServiceException(Status.DEADLINE_EXCEEDED))
            }
          })
          Future.firstCompletedOf(List(res.tap(_ => timeoutScheduler.cancel()), timeoutError.future))
        case _ => res
      }
    }
    val bindingFuture = Http().newServerAt(settings.host, settings.port)
      .bind(timeoutHandler)
      .map(_.addToCoordinatedShutdown(hardTerminationDeadline = 30 seconds))
    bindingFuture.logFailed().onComplete {
      case Success(_) =>
        println(s"gRPC server online at http://${settings.host}:${settings.port}/")
        actor ! Command.Started(timeoutHandler)
      case Failure(_) =>
        actor ! Command.Stop
    }
    bindingFuture.map(_ => ())
  } catch {
    case th: Throwable =>
      actor ! Command.Stop
      throw th
  }

}

object Grpc {

  case class GrpcSettings(host: String, port: Int, requestTimeout: Duration)

  object GrpcSettings {
    def fromSettings: GrpcSettings = GrpcSettings(
      Conf[String]("cm.grpc.host").value,
      Conf[Int]("cm.grpc.port").value,
      Conf[Duration]("cm.grpc.request-timeout").valueOrElse(Duration.Inf)
    )

    def fromSettings(clientName: String): GrpcSettings = GrpcSettings(
      Conf[String](s"pekko.grpc.client.$clientName.host").value,
      Conf[Int](s"pekko.grpc.client.$clientName.port").value,
      Duration.Inf
    )
  }

  sealed trait Command

  object Command {

    case object Stop extends Command

    case class Started(handler: HttpRequest => Future[HttpResponse]) extends Command

  }

  private lazy val maxMessageSize: Int = Conf[ConfigMemorySize]("cm.grpc.max-message-size").value.toBytes.toInt
  //private lazy val port: Int = Conf[Int]("cm.grpc.port").value
  //private lazy val useHttps: Boolean = Conf[Boolean]("cm.grpc.use-https").valueOrElse(true)

  def apply(actor: ActorRef[Command], handler: HttpRequest => Future[HttpResponse], settings: GrpcSettings)(implicit system: ActorSystem[_]): Grpc = new Grpc(actor, PartialFunction.fromFunction(handler), None, settings)

  def apply(actor: ActorRef[Command], handler: PartialFunction[HttpRequest, Future[HttpResponse]], route: Route, settings: GrpcSettings)(implicit system: ActorSystem[_]): Grpc = new Grpc(actor, handler, Some(route), settings)

  def conf(serviceName: String)(implicit system: ActorSystem[_]): GrpcClientSettings = GrpcClientSettings.fromConfig(serviceName).withChannelBuilderOverrides(_.maxInboundMessageSize(maxMessageSize))

  def stopOnPress(system: ActorSystem[Grpc.Command]): Unit = {
    if (Conf[Boolean]("cm.grpc.stop-on-press").value) {
      println("Press enter to stop the server.")
      StdIn.readLine()
      system ! Grpc.Command.Stop
    } else {
      CoordinatedShutdown(system).addTask(
        CoordinatedShutdown.PhaseBeforeServiceUnbind, "http_shutdown") { () =>
        println("GRPC Server shutting down started.")
        Future.successful(Done)
      }
    }
  }

  def updateAsync(id: String, version: Int, force: Boolean = false, backgroundUpdate: Boolean = false)(f: ExecutionContext => Future[_]): Unit = {
    val backupDir = Conf[File]("cm.backup.dir").value
    if (!backupDir.isDirectory) backupDir.mkdirs()
    val updatedFile = new File(backupDir, s"$id-$version.updated")
    if (!updatedFile.exists() || force) {
      val pool = new ForkJoinPool()
      implicit val ec: ExecutionContext = ExecutionContext.fromExecutor(pool)
      val result = Future(f(ec)).flatten
      if (backgroundUpdate) {
        println("ASYNC UPDATE STARTED")
        result.logFailed().onComplete { _ =>
          println("ASYNC UPDATE COMPLETED")
          updatedFile.createNewFile()
          pool.shutdown()
        }
      } else {
        println("SYNC UPDATE STARTED")
        Await.result(result, Duration.Inf)
        println("SYNC UPDATE COMPLETED")
        updatedFile.createNewFile()
        pool.shutdown()
      }
    }
  }

  def update(id: String, version: Int, force: Boolean = false)(f: () => Unit): Unit = updateAsync(id, version, force)(_ => Future.successful[Unit](f()))

}