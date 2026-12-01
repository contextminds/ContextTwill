package org.rknown.backend.core.node.msg

import org.rknown.backend.core.models.{Graph => CGraph, Id, Workspace => COrganization, PermissionLevel, Team => CTeam, User => CUser}
import org.rknown.backend.core.node.Msg
import org.rknown.backend.core.models.{Folder => CFolder}

/**
  * Created by Vaclav Zeman on 4. 7. 2019.
  */
object Folder {

  case class Create(organization: COrganization, name: String, parent: Option[CFolder]) extends Msg

  case class Update(folder: CFolder, name: Option[String], parent: Option[Option[CFolder]]) extends Msg

  case class AddViewer(folder: CFolder, organization: COrganization) extends Msg

  case class RemoveViewer(folder: CFolder, organization: COrganization) extends Msg

  case class AddTeamToFolder(folder: CFolder, team: CTeam, rights: Set[PermissionLevel]) extends Msg

  case class RemoveTeamFromFolder(folder: CFolder, team: CTeam) extends Msg

  case class GetWorkspaceSharedFolders(organization: COrganization) extends Msg

  case class Delete(folder: CFolder) extends Msg

  case class GetWorkspaceFolders(user: CUser, organization: COrganization) extends Msg

  case class GetUserFolders(user: CUser) extends Msg

  case class GetOne(user: CUser, workspace: COrganization, id: Id) extends Msg

  case class AddGraphToFolder(graph: CGraph, folder: CFolder) extends Msg

  case class RemoveGraphFromFolder(graph: CGraph, folder: CFolder) extends Msg

  case class GetGraphFolders(user: CUser, graph: CGraph) extends Msg

}
