package org.rknown.backend.core.models.sla

import org.rknown.backend.core.util.BasicExceptions

case class QuotaExceeded(restriction: (Restriction.Id, Restriction)) extends BasicExceptions.QuotaExceeded(s"Quota exceeded for following restriction: ${restriction._1} [${restriction._2}].")