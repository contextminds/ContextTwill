package org.rknown.backend.core.node.msg

import org.rknown.backend.core.models.{Email, Id, Folder => CFolder, User => CUser, Workspace => COrganization}
import org.rknown.backend.core.node.Msg

/**
  * Created by Vaclav Zeman on 4. 7. 2019.
  */
object Workspace {

  case class Create(user: CUser, name: String) extends Msg

  case class ChangeName(organization: COrganization, name: String) extends Msg

  case class TransferOwnership(organization: COrganization, owner: CUser) extends Msg

  case class GetAllByUser(user: CUser) extends Msg

  case class GetOne(user: Option[CUser], id: Id) extends Msg

  case class Delete(organization: COrganization) extends Msg

  case class AddSecondaryOwner(organization: COrganization, email: Email, firstLoginCode: Option[String]) extends Msg

  case class RemoveSecondaryOwner(organization: COrganization, email: Email) extends Msg

  case class GetFolderViewers(folder: CFolder) extends Msg

  case class GetTeamsFolders(organization: COrganization) extends Msg

}
