package org.rknown.backend.core.rdf.query

trait PatternsReader[+T] {
  def read(mapped: Projection): T
}
