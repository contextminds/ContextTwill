package org.rknown.backend.core.http.client

import org.apache.pekko.actor.typed.scaladsl.AskPattern.{Askable, schedulerFromActorSystem}
import org.apache.pekko.actor.typed.scaladsl.Behaviors
import org.apache.pekko.actor.typed.{ActorRef, ActorSystem, Behavior, Scheduler}
import org.apache.pekko.http.scaladsl.Http
import org.apache.pekko.http.scaladsl.model.{HttpRequest, HttpResponse}
import org.apache.pekko.pattern.StatusReply
import org.apache.pekko.stream.BufferOverflowException
import org.apache.pekko.util.Timeout
import org.rknown.backend.core.pekko.actor.{ActorBuilder, ActorHub}

import scala.collection.mutable
import scala.concurrent.duration.{DurationInt, DurationLong, FiniteDuration}
import scala.concurrent.{ExecutionContext, Future}
import scala.language.postfixOps

trait RequestRateLimiter extends Requestor

object RequestRateLimiter {

  private sealed trait Command

  private case class Request(request: HttpRequest, replyTo: ActorRef[StatusReply[HttpResponse]]) extends Command

  private case object Stop extends Command

  private case object TryRequest extends Command

  case class HostActorBuildingSettings(rate: FiniteDuration, capacity: Int)

  private type Hub = ActorRef[ActorHub.Command[HostActorBuildingSettings, Command]]

  private class PerHostActorBasedRequestRateLimiter(actor: ActorRef[Command])(implicit timeout: Timeout, scheduler: Scheduler) extends RequestRateLimiter {
    def request(request: HttpRequest): Future[HttpResponse] = actor.askWithStatus(Request(request, _))
  }

  private class PerHostActorBasedRequestRateLimiterHub(hub: Hub, settings: Map[String, HostActorBuildingSettings], defaultSettings: HostActorBuildingSettings)(implicit scheduler: Scheduler, timeout: Timeout, ec: ExecutionContext) extends RequestRateLimiter {
    def request(request: HttpRequest): Future[HttpResponse] = {
      val host = request.uri.authority.toString()
      val actor = hub.askWithStatus(ActorHub.Command.getOrCreate[HostActorBuildingSettings, Command](host, settings.getOrElse(host, defaultSettings)))
      actor.flatMap(new PerHostActorBasedRequestRateLimiter(_).request(request))
    }
  }

  object PerHostActorBased {

    private def behavior(settings: HostActorBuildingSettings, receiveTimeout: Option[FiniteDuration])(implicit system: ActorSystem[_], ec: ExecutionContext): Behavior[Command] = Behaviors.setup[Command] { context =>
      receiveTimeout.foreach(context.setReceiveTimeout(_, Stop))

      def doRequest(request: Request): Unit = {
        Http().singleRequest(request.request).onComplete { x =>
          context.self ! TryRequest
          x match {
            case scala.util.Success(response) => request.replyTo ! StatusReply.success(response)
            case scala.util.Failure(ex) => request.replyTo ! StatusReply.error(ex)
          }
        }
      }

      Behaviors.withTimers { timer =>
        val queue = mutable.Queue.empty[Request]

        def occupied(lastRequestStart: Long): Behavior[Command] = Behaviors.receiveMessage[Command] {
          case request: Request =>
            if (queue.length >= settings.capacity) {
              request.replyTo ! StatusReply.error(BufferOverflowException(s"Request queue capacity [${settings.capacity}] reached."))
            } else {
              queue.enqueue(request)
            }
            Behaviors.same
          case Stop => Behaviors.stopped
          case TryRequest =>
            val now = System.currentTimeMillis()
            val elapsedTime = now - lastRequestStart
            if (elapsedTime >= settings.rate.toMillis) {
              if (queue.isEmpty) {
                free
              } else {
                doRequest(queue.dequeue())
                occupied(now)
              }
            } else {
              timer.startSingleTimer(TryRequest, settings.rate - elapsedTime.millis)
              Behaviors.same
            }
        }

        def free: Behavior[Command] = Behaviors.receiveMessage[Command] {
          case request: Request =>
            doRequest(request)
            occupied(System.currentTimeMillis())
          case Stop => Behaviors.stopped
          case TryRequest => Behaviors.same
        }

        free
      }
    }

    def apply(settings: HostActorBuildingSettings)(implicit actorBuilder: ActorBuilder, requestTimeout: Timeout, ec: ExecutionContext, system: ActorSystem[_]): RequestRateLimiter = {
      new PerHostActorBasedRequestRateLimiter(actorBuilder.spawn(behavior(settings, None)))
    }

    def hub(defaultSettings: HostActorBuildingSettings, settings: (String, HostActorBuildingSettings)*)(implicit actorBuilder: ActorBuilder, requestTimeout: Timeout, ec: ExecutionContext, system: ActorSystem[_]): RequestRateLimiter = {
      val hub = actorBuilder.spawn(ActorHub[HostActorBuildingSettings, Command](p => behavior(p, Some(1 hour))))
      new PerHostActorBasedRequestRateLimiterHub(hub, settings.toMap, defaultSettings)
    }

  }

}