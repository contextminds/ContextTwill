package org.rknown.backend.core.node.msg

import org.rknown.backend.core.models.{Email, Id, Workspace => COrganization, User => CUser}
import org.rknown.backend.core.node.Msg
import org.rknown.backend.core.models.{Team => CTeam}
import org.rknown.backend.core.models.{Folder => CFolder}

/**
  * Created by Vaclav Zeman on 4. 7. 2019.
  */
object Team {

  case class Create(organization: COrganization, name: String) extends Msg

  case class ChangeName(team: CTeam, name: String) extends Msg

  case class Delete(team: CTeam) extends Msg

  case class GetAllMembers(team: CTeam) extends Msg

  case class AddMembers(team: CTeam, users: Seq[CTeam.Member], invitationCodes: Map[Email, String] = Map.empty) extends Msg

  case class RemoveMembers(team: CTeam, users: Seq[CUser]) extends Msg

  case class GetWorkspaceTeams(user: CUser, organization: COrganization) extends Msg

  case class GetOne(user: CUser, workspace: COrganization, id: Id) extends Msg

  case class GetTeamsOfFolder(user: CUser, tag: CFolder) extends Msg

}
