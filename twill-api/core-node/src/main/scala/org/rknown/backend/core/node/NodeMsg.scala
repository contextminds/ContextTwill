package org.rknown.backend.core.node

import org.apache.pekko.actor.typed.ActorRef
import org.apache.pekko.actor.typed.scaladsl.ActorContext

import scala.concurrent.{ExecutionContext, Future}
import scala.language.implicitConversions

/**
  * Created by Vaclav Zeman on 21. 2. 2020.
  */
case class NodeMsg(msg: Any, sender: Option[ActorRef[NodeMsg]]) {
  def mapTo[T]: T = msg.asInstanceOf[T]
}

object NodeMsg {

  def withoutSender(msg: Any): NodeMsg = new NodeMsg(msg, None)

  def apply(msg: Any)(sender: ActorRef[NodeMsg]): NodeMsg = new NodeMsg(msg, Some(sender))

  implicit def anyToNodeMsg(msg: Any)(implicit sender: ActorRef[NodeMsg]): NodeMsg = apply(msg, Some(sender))

  implicit def anyToNodeMsgFromContext(msg: Any)(implicit context: ActorContext[NodeMsg]): NodeMsg = apply(msg)(context.self)

  implicit class PimpedFutureNodeMsg(fut: Future[NodeMsg]) {
    def mapMsg[T](implicit ec: ExecutionContext): Future[T] = fut.map(_.mapTo[T])

    def toMsg(implicit ec: ExecutionContext): Future[Any] = fut.map(_.msg)
  }

}