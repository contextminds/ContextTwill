package org.rknown.backend.api.actor

import org.apache.pekko.actor.typed.scaladsl.AskPattern.{Askable, schedulerFromActorSystem}
import org.apache.pekko.actor.typed.scaladsl.Behaviors
import org.apache.pekko.actor.typed.{ActorRef, ActorSystem, Behavior}
import org.apache.pekko.util.Timeout
import org.rknown.backend.core.pekko.actor.ActorHub
import org.rknown.backend.core.util.BasicFunctions

import scala.concurrent.duration.{DurationInt, FiniteDuration}
import scala.concurrent.{ExecutionContext, Future}
import scala.language.postfixOps

object Confirm {

  private type P[T] = (FiniteDuration, () => Future[T])
  private type HubT[T] = ActorHub.Command[P[T], Command[T]]
  type Hub[T] = ActorRef[HubT[T]]

  sealed trait Command[+T]

  private final case object Timeout extends Command[Nothing]

  private final case class Confirm[T](replyTo: ActorRef[Future[T]]) extends Command[T]

  def confirm[T](code: String)(implicit hub: Hub[T], timeout: Timeout, system: ActorSystem[_], ec: ExecutionContext): Future[Option[T]] = {
    (hub ? ActorHub.Command.get[P[T], Command[T]](code)).flatMap {
      case Some(actor) => (actor ? Confirm[T]).flatten.map(Some(_))
      case None => Future.successful(None)
    }
  }

  def register[T](codeLength: Int = 16, lifetime: FiniteDuration = 1 hour)(f: () => Future[T])(implicit hub: Hub[T], timeout: Timeout, system: ActorSystem[_], ec: ExecutionContext): Future[String] = {
    val key = BasicFunctions.randomString(codeLength)
    hub.askWithStatus(ActorHub.Command.create(key, lifetime -> f)).flatMap {
      case Some(_) => Future.successful(key)
      case None => register(codeLength, lifetime)(f)
    }
  }

  private def started[T](x: P[T]): Behavior[Command[T]] = Behaviors.setup[Command[T]] { context =>
    context.setReceiveTimeout(x._1, Timeout)
    Behaviors.receiveMessage[Command[T]] {
      case Confirm(replyTo) =>
        replyTo.asInstanceOf[ActorRef[Future[T]]] ! x._2()
        Behaviors.stopped
      case Timeout =>
        Behaviors.stopped
    }
  }

  def apply[T](): Behavior[HubT[T]] = ActorHub(started[T])

}
