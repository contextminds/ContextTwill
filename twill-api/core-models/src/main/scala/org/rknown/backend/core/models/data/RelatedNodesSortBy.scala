package org.rknown.backend.core.models.data

case class RelatedNodesSortBy(`type`: RelatedNodesSortBy.Type.Value, desc: Boolean)

object RelatedNodesSortBy {
  object Type extends Enumeration {
    val SCORE, CREATED, MODIFIED = Value
  }
}
