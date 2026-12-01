package org.rknown.backend.core.rdf

import org.apache.jena.graph
import org.apache.jena.graph.{Node, NodeFactory, Node_Triple}

import scala.language.implicitConversions

trait RdfItem

object RdfItem {

  trait Subject extends RdfItem

  implicit def rdfItemToJenaNode(rdfItem: RdfItem): Node = rdfItem match {
    case x: TripleItem => TripleItem.tripleItemToJenaNode(x)
    case Triple(s: RdfItem.Subject, p: TripleItem.Uri, o: RdfItem) => NodeFactory.createTripleTerm(rdfItemToJenaNode(s), TripleItem.tripleItemToJenaNode(p), rdfItemToJenaNode(o))
    case _ => throw new IllegalArgumentException("RDF item does not have a valid form.")
  }

}