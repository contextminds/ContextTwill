package org.rknown.backend.core.node.actor

import org.apache.pekko.actor.typed.scaladsl.AskPattern._
import org.apache.pekko.actor.typed.scaladsl.{ActorContext, Behaviors}
import org.apache.pekko.actor.typed.{ActorRef, ActorSystem, Behavior, DispatcherSelector}
import org.apache.pekko.util.Timeout
import org.rknown.backend.core.pekko.actor.Cache
import org.rknown.backend.core.node._

import scala.concurrent.duration._
import scala.concurrent.{ExecutionContext, Future}
import scala.language.{implicitConversions, postfixOps}

/**
  * Created by Vaclav Zeman on 18. 11. 2017.
  */
object NodeProxy {

  case object NodeIsNotAvailable extends Exception("Node is not available.")

  def apply[T <: MemberType](proxyServiceBuilder: ActorContext[NodeMsg] => ProxyService[T])(implicit system: ActorRef[Node.Message]): Behavior[NodeMsg] = {
    Behaviors.setup[NodeMsg] { implicit context =>
      implicit val proxyService: ProxyService[T] = proxyServiceBuilder(context)
      implicit val ec: ExecutionContext = context.system.dispatchers.lookup(DispatcherSelector.fromConfig(NodeExecutionContexts.NodeProxy.name))
      implicit val timeout: Timeout = 15 seconds
      implicit val cache: Cache[Msg, Any] = new Cache[Msg, Any]
      implicit val actorSystem: ActorSystem[_] = context.system
      Behaviors.receiveMessage[NodeMsg] { msg =>
          Future {
            ProxyService.forward(msg)
          }
          Behaviors.same
      }
    }
  }

}