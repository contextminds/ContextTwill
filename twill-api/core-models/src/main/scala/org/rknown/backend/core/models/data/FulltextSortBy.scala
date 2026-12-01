package org.rknown.backend.core.models.data

case class FulltextSortBy(`type`: FulltextSortBy.Type.Value, desc: Boolean)

object FulltextSortBy {
  object Type extends Enumeration {
    val SCORE, RELEVANCE, CREATED, MODIFIED = Value
  }
}
