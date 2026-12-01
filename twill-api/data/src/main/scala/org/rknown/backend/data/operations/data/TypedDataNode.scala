package org.rknown.backend.data.operations.data

import org.rknown.backend.core.models.Hash.Provider.Uni
import org.rknown.backend.core.models.Id
import org.rknown.backend.core.models.data.TripleOps.PimpedTripleItemPrefixedUri
import org.rknown.backend.core.rdf.{Prefix, TripleItem}
import org.rknown.backend.data.repository.GraphItem

sealed trait TypedDataNode {
  def uri: TripleItem.PrefixedUri
}

object TypedDataNode {

  case class Resource(uri: TripleItem.PrefixedUri) extends TypedDataNode

  sealed trait Graph extends TypedDataNode {
    def id: Long

    def uri: TripleItem.PrefixedUri

    override def hashCode(): Int = id.hashCode()

    override def equals(obj: Any): Boolean = obj match {
      case x: Graph => (this eq x) || id == x.id
      case _ => false
    }

    override def toString: String = s"Graph($id)"
  }

  private class IdGraph(val id: Long) extends Graph {
    lazy val uri: TripleItem.PrefixedUri = Prefix.cmg :+ Id.Number(id).toName.name
  }

  private class UriAndIdGraph(val id: Long, val uri: TripleItem.PrefixedUri) extends Graph

  def apply(uri: TripleItem.PrefixedUri): TypedDataNode = uri.graphId match {
    case Some(value) => new UriAndIdGraph(value, uri)
    case None => Resource(uri)
  }

  def apply(graphId: Long): Graph = new IdGraph(graphId)

  def apply(graphItem: GraphItem): Graph = new UriAndIdGraph(graphItem.idNumber, Prefix.cmg :+ graphItem.id.name)

}