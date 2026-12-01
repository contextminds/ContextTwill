package org.rknown.backend

import org.rknown.backend.core.KVStore
import org.rknown.backend.core.models.sla.{Entity, Restriction, UsedUnits}
import org.rknown.backend.core.serialization.{Deserializer, Serializer}

package object sla {

  type EntityCountersStorage = KVStore[Entity, Map[Restriction.Id, UsedUnits]]

  implicit lazy val entityCountersSerializer: Serializer[Map[Restriction.Id, UsedUnits]] = (v: Map[Restriction.Id, UsedUnits]) => {
    Serializer.serialize(v.view.map(x => x._1.toString -> x._2).iterator)
  }

  implicit lazy val entityCountersDeserializer: Deserializer[Map[Restriction.Id, UsedUnits]] = (v: Array[Byte]) => {
    Deserializer.deserialize[Iterator[(String, UsedUnits)]](v).map(x => Restriction.Id(x._1) -> x._2).toMap
  }

}
