package org.rknown.backend.sla.storage.epes

import org.apache.pekko.actor.typed.Behavior
import org.apache.pekko.actor.typed.scaladsl.{AbstractBehavior, ActorContext, Behaviors}
import org.apache.pekko.pattern.StatusReply
import org.rknown.backend.core.models.sla.{Entity, EntityCounters}
import org.rknown.backend.sla.EntityCountersStorage
import org.rknown.backend.sla.storage.EntityCountersDump
import org.rknown.backend.sla.storage.epes.EntityData._

import scala.concurrent.ExecutionContext

private[epes] class Free(entity: Entity, entityCounters: EntityCounters)(implicit context: ActorContext[Command], ecd: EntityCountersDump, storage: EntityCountersStorage, ec: ExecutionContext) extends AbstractBehavior[Command](context) {

  def onMessage(msg: Command): Behavior[Command] = msg match {
    case Timeout => persisted(entity, entityCounters.counters)
    case EntityData.DeleteEntity => deleted(entity)
    case GetEntityCounters(sender) =>
      sender ! StatusReply.success(entityCounters)
      this
    case GetSale(sender) =>
      sender ! StatusReply.success(None)
      this
    case GetSubUsers(sender) =>
      sender ! StatusReply.success(Set.empty)
      this
    case GetSuperEntity(sender) =>
      sender ! StatusReply.success(None)
      this
    case Accumulate(oldData, newData, sharedOnly, sender) =>
      if (sharedOnly) {
        sender ! StatusReply.success(None)
        this
      } else {
        if (oldData == entityCounters) {
          sender ! StatusReply.success(None)
          ecd.log(entity, newData)
          new Free(entity, newData)
        } else {
          sender ! StatusReply.success(Some(entityCounters))
          this
        }
      }
    case x: EntityData.PersistAndStop =>
      context.self ! x
      persisted(entity, entityCounters.counters)
    case _ => Behaviors.unhandled
  }

}