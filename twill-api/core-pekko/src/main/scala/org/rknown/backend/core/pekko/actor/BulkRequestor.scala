package org.rknown.backend.core.pekko.actor

import org.apache.pekko.Done
import org.apache.pekko.actor.typed.{ActorRef, Behavior}
import org.apache.pekko.actor.typed.scaladsl.Behaviors
import org.apache.pekko.stream.scaladsl.{Flow, Keep, Sink}

import scala.concurrent.duration.FiniteDuration
import scala.concurrent.{ExecutionContext, Future}

/**
  * Created by Vaclav Zeman on 21. 9. 2020.
  */
object BulkRequestor {

  sealed trait Command[+T]

  case class AddMsg[T](value: T) extends Command[T]

  case class CreateSink[T](replyTo: ActorRef[Sink[T, Future[Done]]]) extends Command[T]

  case object Perform extends Command[Nothing]

  private class MessageContainer[T](interval: FiniteDuration, capacity: Int, performBulk: collection.Seq[T] => Future[_])(implicit ec: ExecutionContext) {
    def newMessages: Behavior[Command[T]] = {
      val messages = collection.mutable.ArrayBuffer.empty[T]

      def perform(): Behavior[Command[T]] = {
        if (messages.nonEmpty) {
          Future {
            performBulk(messages)
          }
        }
        newMessages
      }

      Behaviors.withTimers[Command[T]] { timer =>
        timer.startSingleTimer(Perform, interval)
        Behaviors.receive[Command[T]] {
          case (_, AddMsg(value)) =>
            messages += value
            if (messages.size >= capacity) {
              perform()
            } else {
              Behaviors.same
            }
          case (_, CreateSink(replyTo)) =>
            val res = Flow[T].grouped(capacity).toMat(Sink.foreachAsync(1)(x => Future {
              performBulk(x)
            }.flatten.map(_ => ())))(Keep.right)
            replyTo ! res
            Behaviors.same
          case (_, Perform) =>
            perform()
        }
      }
    }
  }

  def apply[T](interval: FiniteDuration, capacity: Int)(performBulk: collection.Seq[T] => Future[_])(implicit ec: ExecutionContext): Behavior[Command[T]] = {
    new MessageContainer[T](interval, capacity, performBulk).newMessages
  }

}