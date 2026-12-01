package org.rknown.backend.api.models

import org.apache.pekko.actor.typed.ActorSystem
import org.apache.pekko.util.Timeout
import org.rknown.backend.api.utils.{MetaStorage, LocalRevisioning, Revisioning}
import org.rknown.backend.core.pekko.actor.ActorBuilder
import org.rknown.backend.core.models.Id

import scala.concurrent.ExecutionContext
import scala.concurrent.duration.DurationInt
import scala.language.{implicitConversions, postfixOps}

object GraphsRevisions {

  private implicit def idNameToString(id: Id.Name): String = id.name

  def apply(cache: MetaStorage)(implicit ec: ExecutionContext, system: ActorSystem[_], actorBuilder: ActorBuilder): Revisioning[Id.Name] = {
    implicit val timeout: Timeout = 2 minutes;
    Revisioning.serialized[Id.Name](new LocalRevisioning[Id.Name](cache), 100)
  }

}
