package org.rknown.backend.core.models.sla

case class Event(id: String, entity: Entity, deltas: IndexedSeq[Double])

object Event {

  def apply(id: String, entity: Entity, delta: Double*): Event = new Event(id, entity, delta.toIndexedSeq)

}