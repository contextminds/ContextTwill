package org.rknown.backend.core.node.msg

import org.rknown.backend.core.http.util.ImmutableModel
import org.rknown.backend.core.models.{Id, Permissions, Scope, Folder => CFolder, Graph => CGraph, User => CUser}
import org.rknown.backend.core.node.Msg
import org.rknown.backend.core.rdf.Triple.StringTriple

/**
  * Created by Vaclav Zeman on 4. 7. 2019.
  */
object Data {

  case class Get(graph: CGraph) extends Msg

  case class DescribeResource(user: CUser, resource: String, scopes: Set[Scope], permissions: Permissions) extends Msg

  case class Fulltext(user: CUser, text: String, limit: Int, scopes: Set[Scope], tags: Set[String], permissions: Permissions) extends Msg

  case class RelatedNodes(user: CUser, resource: String, graphResources: Set[String], types: Set[String], limit: Int, scopes: Set[Scope], permissions: Permissions) extends Msg

  case class RelatedTypes(user: CUser, graphResources: Set[String], scopes: Set[Scope], permissions: Permissions) extends Msg

  case class GraphRelatedNodes(user: CUser, graphResources: Set[String], types: Set[String], limit: Int, scopes: Set[Scope], permissions: Permissions) extends Msg

  case class PathsBetween(user: CUser, resource: String, graphResources: Set[String], exclude: Set[StringTriple], limit: Int, directOnly: Boolean, scopes: Set[Scope], permissions: Permissions) extends Msg

  case class GraphPathsBetween(user: CUser, graphResources: Set[String], exclude: Set[StringTriple], limit: Int, directOnly: Boolean, scopes: Set[Scope], permissions: Permissions) extends Msg

  case class InsertGraphData(graph: CGraph, data: ImmutableModel) extends Msg

  case class CopyTo(user: CUser, graphs: Iterable[(Id, Id)], target: Option[CFolder]) extends Msg

}