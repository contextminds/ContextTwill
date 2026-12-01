package org.rknown.backend.core.node.msg

import org.rknown.backend.core.models.{Email, Id, Locale, User => CUser, Workspace => COrganization}
import org.rknown.backend.core.node.Msg

/**
  * Created by Vaclav Zeman on 4. 7. 2019.
  */
object User {
  case class GetOne(id: Id, password: Option[String]) extends Msg

  case class GetPermissions(user: CUser, fromCache: Boolean = true) extends Msg

  case class Create(email: Email, nick: String, password: Option[String], locale: Locale, firstLoginCode: Option[String] = None) extends Msg

  case class Update(user: CUser, nick: Option[String], password: Option[String], locale: Option[Locale]) extends Msg

  case class DeleteFirstLoginCode(user: CUser) extends Msg

  case class GetByFirstLoginCode(email: Email, code: String) extends Msg

  case class Delete(user: CUser) extends Msg

  case class GetWorkspaceSecondaryOwners(organization: COrganization) extends Msg

  case class PutSubUsers(user: CUser, emails: IndexedSeq[Email]) extends Msg

  case class GetSubUsers(user: CUser) extends Msg
}
