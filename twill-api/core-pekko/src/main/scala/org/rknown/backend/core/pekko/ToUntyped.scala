package org.rknown.backend.core.pekko

import org.apache.pekko
import org.apache.pekko.actor.typed.ActorSystem
import org.apache.pekko.actor.typed.scaladsl.adapter._

/**
  * Created by Vaclav Zeman on 24. 2. 2020.
  */
trait ToUntyped {

  implicit def untypedActorSystem(implicit actorSystem: ActorSystem[_]): pekko.actor.ActorSystem = actorSystem.toClassic

}

object ToUntyped extends ToUntyped