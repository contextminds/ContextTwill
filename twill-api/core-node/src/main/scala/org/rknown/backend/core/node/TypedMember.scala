package org.rknown.backend.core.node

import org.apache.pekko.actor.typed.scaladsl.AskPattern._
import org.apache.pekko.actor.typed.{ActorRef, ActorSystem}
import org.apache.pekko.util.Timeout

import scala.concurrent.{ExecutionContext, Future}
import scala.language.implicitConversions
import scala.util.Failure

/**
  * Created by Vaclav Zeman on 26. 2. 2020.
  */
case class TypedMember[T <: MemberType](memberType: T, actor: ActorRef[NodeMsg]) {
  def !(msg: NodeMsg): Unit = actor.tell(msg)

  def !(msg: Msg): Unit = actor.tell(NodeMsg.withoutSender(msg))

  def ?(msg: Msg)(implicit timeout: Timeout, actorSystem: ActorSystem[_], ec: ExecutionContext): Future[NodeMsg] = {
    actor.ask[NodeMsg](NodeMsg(msg)(_)).flatMap {
      case NodeMsg(Failure(th), _) => Future.failed(th)
      case x => Future.successful(x)
    }
  }
}

object TypedMember {
  type UserNode = TypedMember[MemberType.User.type]
  type DataNode = TypedMember[MemberType.Data.type]

  implicit def typedMemberToActorRef(typedMember: TypedMember[_]): ActorRef[NodeMsg] = typedMember.actor
}