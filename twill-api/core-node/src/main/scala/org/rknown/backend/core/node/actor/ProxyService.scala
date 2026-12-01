package org.rknown.backend.core.node.actor

import org.apache.pekko.actor.typed.{ActorRef, Scheduler}
import org.apache.pekko.util.Timeout
import com.typesafe.scalalogging.Logger
import org.rknown.backend.core.pekko.actor.Cache
import org.rknown.backend.core.node._
import org.rknown.backend.core.util.BasicExceptions.ValidationException

import scala.concurrent.{ExecutionContext, Future}
import scala.language.implicitConversions
import scala.util.{Failure, Success}

/**
  * Created by Vaclav Zeman on 19. 11. 2017.
  */
trait ProxyService[T <: MemberType] {

  val selfNode: TypedMember[T]

  def receiveNodeRequest: PartialFunction[Msg, Future[Any]]

  val receiveOthers: PartialFunction[Any, Future[Any]] = PartialFunction.empty

}

object ProxyService {

  private implicit def anyToMsgWithSender(x: Any)(implicit proxyService: ProxyService[_]): NodeMsg = NodeMsg(x)(proxyService.selfNode.actor)

  private implicit class ReplyablePimpedFuture(future: Future[Any])(implicit proxyService: ProxyService[_]) {
    private def resolveReply(x: Any, sender: ActorRef[NodeMsg]): Unit = x match {
      case Success(x) => sender ! x
      case Failure(x) =>
        if (!x.isInstanceOf[ValidationException]) {
          Logger[ProxyService[_]].error(x.getMessage, x)
        }
        sender ! Failure(x)
      case x => sender ! x
    }

    def reply(sender: Option[ActorRef[NodeMsg]])(implicit ec: ExecutionContext): Future[Any] = {
      sender.foreach(sender => future.onComplete {
        case Success(x) => resolveReply(x, sender)
        case x@Failure(_) => resolveReply(x, sender)
      })
      future
    }
  }

  final private[node] def forward(message: NodeMsg)(implicit ec: ExecutionContext, scheduler: Scheduler, timeout: Timeout, proxyService: ProxyService[_], system: ActorRef[Node.Message], cache: Cache[Msg, Any]): Future[Any] = {
    val sender = message.sender
    try {
      message.msg match {
        case Msg.Cached(x, key, lifetime, refreshLifetime) =>
          val ckey = key.map(Msg.CacheKey).getOrElse(x)
          cache.get(ckey, refreshLifetime) match {
            case Some(res) => Future.successful(res).reply(sender)
            case None =>
              val res = forward(x, sender)
              res.foreach(cache.put(ckey, _, lifetime))
              res
          }
        case Msg.Revalidated(x, keys) =>
          cache.cleanMore(keys.map(Msg.CacheKey))
          forward(x, sender)
        case x: Msg if proxyService.receiveNodeRequest.isDefinedAt(x) => proxyService.receiveNodeRequest(x).reply(sender)
        case ShutDown =>
          system ! Node.Message.Stop
          Future.successful(true)
        case x if proxyService.receiveOthers.isDefinedAt(x) => proxyService.receiveOthers(x).reply(sender)
        case _ =>
          sender.foreach(_ ! Msg.NoAction)
          Future.successful(Msg.NoAction)
      }
    } catch {
      case th: Throwable =>
        sender.foreach(_ ! Failure(th))
        Future.failed(th)
    }
  }

  case object ShutDown

}