package org.rknown.backend.core.rdf.query

import org.rknown.backend.core.rdf.Triple.RdfTriple
import org.rknown.backend.core.rdf.TripleItem
import org.rknown.backend.core.rdf.query.TriplePattern.{ResourcePattern, Variable}

import scala.language.implicitConversions

case class TriplePattern(s: ResourcePattern, p: ResourcePattern, o: ResourcePattern) {
  def resourcePatterns: Iterator[ResourcePattern] = Iterator(s, p, o)

  def matchTriple(triple: RdfTriple): Boolean = s.matchResource(triple.subject) && p.matchResource(triple.predicate) && o.matchResource(triple.`object`) &&
    (s != p || triple.subject == triple.predicate) && (s != o || triple.subject == triple.`object`) && (p != o || triple.predicate == triple.`object`)

  def mappedVariables(triple: RdfTriple): Map[Variable, TripleItem] = Iterator(s -> triple.subject, p -> triple.predicate, o -> triple.`object`).collect {
    case (v: Variable, x) => v -> x
  }.toMap

  /*def constant(variable: Variable, triple: RdfTriple): TripleItem = if (variable == s) triple.subject else if (variable == p) triple.predicate else triple.`object`

  def withoutVariable(variable: Variable, triple: RdfTriple): Seq[TripleItem] = {
    val x = collection.mutable.ListBuffer.empty[TripleItem]
    if (variable != s) x += triple.subject
    if (variable != p) x += triple.predicate
    if (variable != o) x += triple.`object`
    x.toList
  }*/

  lazy val variables: Set[Variable] = resourcePatterns.collect {
    case x: Variable => x
  }.toSet
}

object TriplePattern {

  sealed trait ResourcePattern {
    def matchResource(tripleItem: TripleItem): Boolean
  }

  sealed trait ResourceMappingPattern

  case class Variable(symbol: Char) extends ResourcePattern with ResourceMappingPattern {
    def matchResource(tripleItem: TripleItem): Boolean = true
  }

  case class Constant(tripleItem: TripleItem) extends ResourcePattern with ResourceMappingPattern {
    def matchResource(_tripleItem: TripleItem): Boolean = tripleItem == _tripleItem
  }

  case object Any extends ResourcePattern {
    def matchResource(tripleItem: TripleItem): Boolean = true
  }

  implicit def tripleItemToConstant(tripleItem: TripleItem): Constant = Constant(tripleItem)

  implicit def charToVariable(variable: Char): Variable = Variable(variable)

}