package org.rknown.backend.core.rdf

import org.apache.jena.graph.Node
import org.apache.jena.sparql.core

import scala.language.implicitConversions

/**
  * Created by Vaclav Zeman on 27. 9. 2018.
  */
case class Quad[+S, +P, +O, +G](triple: Triple[S, P, O], graph: G) {
  override def toString: String = s"$triple $graph"
}

object Quad {

  private type RdfQuad = Quad[TripleItem.Identifier, TripleItem.Uri, TripleItem, TripleItem.Uri]

  private val defaultGraph: TripleItem.Uri = TripleItem.LongUri("")

  implicit def quadToJenaQuad(quad: RdfQuad): core.Quad = {
    val graphNode: Node = if (quad.graph.isSameAs(defaultGraph)) core.Quad.defaultGraphIRI else quad.graph
    new core.Quad(graphNode, quad.triple)
  }

}