package org.rknown.backend.core.models.data

import org.rknown.backend.core.models.data.StatusFilter.GroupCondition

case class StatusFilter(groups: Map[String, Set[GroupCondition]])

object StatusFilter {

  type SingleStatusFilter = (String, GroupCondition)

  sealed trait GroupCondition {
    def inc: Boolean
  }

  case class HasGroup(inc: Boolean) extends GroupCondition

  case class HasValue(value: String, inc: Boolean) extends GroupCondition

  def apply(groupConditions: SingleStatusFilter*): StatusFilter = {
    new StatusFilter(groupConditions.groupBy(_._1).view.mapValues(_.iterator.map(_._2).toSet).toMap)
  }

}