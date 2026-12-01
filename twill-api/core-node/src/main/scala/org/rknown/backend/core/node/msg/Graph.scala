package org.rknown.backend.core.node.msg

import org.rknown.backend.core.models.{Email, GraphViewer, Id, Locale, Scope, Folder => CFolder, Graph => CGraph, User => CUser, Workspace => CWorkspace}
import org.rknown.backend.core.node.Msg

/**
  * Created by Vaclav Zeman on 4. 7. 2019.
  */
object Graph {

  case class GetAll(user: CUser) extends Msg

  case class GetAllForWorkspace(user: Option[CUser], workspace: CWorkspace) extends Msg

  case class GetAllInFolder(user: CUser, folder: CFolder) extends Msg

  case class GetOne(user: CUser, graph: Id) extends Msg

  case class GetViewers(graph: CGraph) extends Msg

  case class Fulltext(text: String, locale: Locale, limit: Int, user: Option[CUser], scopes: Set[Scope], fromCache: Boolean = true) extends Msg

  case class Create(user: CUser, workspace: Option[Id], name: String, isPrivate: Boolean, linkSharing: Boolean, comment: String, tags: Set[String]) extends Msg

  case class Delete(graph: CGraph) extends Msg

  case class Update(graph: CGraph, name: Option[String], isPrivate: Option[Boolean], linkSharing: Option[Boolean], newLinkSharingId: Boolean, viewers: Option[IndexedSeq[GraphViewer]], comment: Option[String], tags: Option[Set[String]], invitationCodes: Map[Email, String] = Map.empty) extends Msg

  case class TransferOwnership(graph: CGraph, user: CUser) extends Msg

  case class CopyTo(user: CUser, graphs: Set[Id], target: Option[Either[CWorkspace, CFolder]]) extends Msg

}
