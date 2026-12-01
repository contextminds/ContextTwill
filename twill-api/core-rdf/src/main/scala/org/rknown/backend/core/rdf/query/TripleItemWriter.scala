package org.rknown.backend.core.rdf.query

import org.rknown.backend.core.rdf.TripleItem

trait TripleItemWriter[-T] {
  def write(x: T): TripleItem
}