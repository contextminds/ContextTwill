package org.rknown.backend.core.pekko.actor

import org.apache.pekko.actor.typed.ActorRef
import org.apache.pekko.pattern.StatusReply

import scala.concurrent.{ExecutionContext, Future}
import scala.util.{Failure, Success}

object ActorRefOps {

  implicit class PimpedActorRefWithStatusSender[T](val actor: ActorRef[StatusReply[T]]) extends AnyVal {
    final def completeWith(fut: Future[T])(implicit ec: ExecutionContext): Unit = fut.onComplete {
      case Failure(exception) => actor ! StatusReply.error(exception)
      case Success(value) => actor ! StatusReply.success(value)
    }
  }

}
