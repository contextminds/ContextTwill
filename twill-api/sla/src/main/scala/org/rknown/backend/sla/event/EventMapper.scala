package org.rknown.backend.sla.event

import org.rknown.backend.core.models.sla

case class EventMapper(restrictions: Seq[EventMapper.Restriction])

object EventMapper {

  case class Restriction(id: sla.Restriction.Id, deltaIndex: Int)

  def apply(restrictions: Iterable[String]): EventMapper = new EventMapper(restrictions.iterator.map { strRestriction =>
    val (deltaIndex, restriction) = strRestriction.span(_ == '!')
    Restriction(restriction, deltaIndex.length - 1)
  }.toSeq)

}