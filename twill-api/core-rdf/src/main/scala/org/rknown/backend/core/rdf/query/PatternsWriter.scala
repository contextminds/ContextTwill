package org.rknown.backend.core.rdf.query

trait PatternsWriter[-T] {
  def write(obj: T): Projection
}
