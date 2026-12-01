package org.rknown.backend.sla.storage

import org.apache.pekko.actor.typed.Behavior
import org.apache.pekko.actor.typed.scaladsl.Behaviors
import org.rknown.backend.core.Conf
import org.rknown.backend.core.pekko.actor.ActorBuilder
import org.rknown.backend.core.models.sla.{Entity, EntityCounters, UsedUnits}
import spray.json.{JsNumber, JsObject, JsString, JsValue}

import scala.concurrent.duration.FiniteDuration

trait EntityCountersDump {
  def log(entity: Entity, entityCounters: EntityCounters): Unit
}

object EntityCountersDump {

  //private val logger = Logger[EntityCountersDump.type].info()

  private sealed trait Command

  private final case class Log(entity: Entity, entityCounters: EntityCounters) extends Command

  private case object Flush extends Command

  private def dumpRate = Conf[FiniteDuration]("cm.sla.logging-dump-rate").value

  private def extractUsedUnits(usedUnits: UsedUnits): Double = usedUnits match {
    case UsedUnits.Credit(value) => value
    case UsedUnits.Time(start) => start.toEpochMilli.toDouble
    case UsedUnits.TimeCredit(value, _) => value
  }

  private def behavior: Behavior[Command] = {
    val data = collection.mutable.Map.empty[Entity, EntityCounters]
    Behaviors.withTimers[Command] { timer =>
      val rate = dumpRate
      timer.startTimerAtFixedRate(Flush, rate, rate)
      Behaviors.receiveMessage {
        case Log(entity, entityCounters) =>
          data.put(entity, entityCounters)
          Behaviors.same
        case Flush =>
          for ((Entity.User(id), entityCounters) <- data) {
            val jsonLog = JsObject(("eventType" -> JsString("EntityCountersDump")) :: ("user" -> JsString(id.name)) :: ("subscription" -> JsString(entityCounters.subscription.id.primary.toString)) :: entityCounters.counters.iterator.map[(String, JsValue)](x => x._1.toString -> JsNumber(extractUsedUnits(x._2))).toList: _*).compactPrint
            println(jsonLog)
            //logger.info(s"[EntityCountersDump] [${id.name}] [${entityCounters.subscription.id.primary.toString}] [EntityCounters=${entityCounters.counters.iterator.map(x => s"${x._1.toString}:${stringifyUsedUnits(x._2)}").mkString(";")}]")
          }
          data.clear()
          Behaviors.same
      }
    }
  }

  def apply()(implicit actorBuilder: ActorBuilder): EntityCountersDump = {
    val actor = actorBuilder.spawn(behavior, "EntityCountersDump")
    (entity: Entity, entityCounters: EntityCounters) => actor ! Log(entity, entityCounters)
  }

}
