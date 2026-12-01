package org.rknown.backend.core.models.sla

import org.rknown.backend.core.models.sla.UsedUnitsValidator.PimpedUsedUnitsForValidation

case class EventRestriction(id: Restriction.Id, restriction: Restriction, usedUnits: Option[UsedUnits]) {
  def isValid: Boolean = usedUnits.forall(_.validate(restriction))
}