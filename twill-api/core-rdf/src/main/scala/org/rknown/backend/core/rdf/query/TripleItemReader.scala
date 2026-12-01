package org.rknown.backend.core.rdf.query

import org.rknown.backend.core.rdf.TripleItem

trait TripleItemReader[+T] {
  def read(x: TripleItem): T
}