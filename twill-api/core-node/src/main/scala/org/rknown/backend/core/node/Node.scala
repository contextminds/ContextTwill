package org.rknown.backend.core.node

import org.apache.pekko.actor.CoordinatedShutdown
import org.apache.pekko.actor.typed.scaladsl.Behaviors
import org.apache.pekko.actor.typed.{Behavior, PostStop, Terminated}

/**
  * Created by Vaclav Zeman on 20. 2. 2020.
  */
object Node {

  sealed trait Message

  object Message {

    case object Stop extends Message

  }

  def apply(postStop: () => Unit): Behavior[Message] = Behaviors.setup[Message] { context =>
    Behaviors.receiveMessage[Message] {
      case Message.Stop =>
        CoordinatedShutdown(context.system).run(CoordinatedShutdown.UnknownReason)
        Behaviors.same
    }.receiveSignal {
      case (_, Terminated(_)) =>
        context.self ! Message.Stop
        Behaviors.same
      case (_, PostStop) =>
        postStop()
        Behaviors.same
    }
  }

}