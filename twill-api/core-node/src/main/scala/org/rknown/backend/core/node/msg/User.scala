package org.rknown.backend.core.node.msg

import org.rknown.backend.core.models.{Email, Id, Locale, User => CUser, Workspace => COrganization}
import org.rknown.backend.core.node.Msg

/**
  * Created by Vaclav Zeman on 4. 7. 2019.
  */
object User {
  /** Shown instead of a plain-text password whenever a message is logged, for example as a dead letter. */
  private def redacted(password: Option[String]): Option[String] = password.map(_ => "***")

  /** @param password plain-text password to check, or None to look the user up without a check */
  case class GetOne(id: Id, password: Option[String]) extends Msg {
    override def toString: String = s"GetOne($id,${redacted(password)})"
  }

  case class GetPermissions(user: CUser, fromCache: Boolean = true) extends Msg

  /** @param password plain-text password; the user node stores only its hash */
  case class Create(email: Email, nick: String, password: Option[String], locale: Locale, firstLoginCode: Option[String] = None) extends Msg {
    override def toString: String = s"Create($email,$nick,${redacted(password)},$locale,$firstLoginCode)"
  }

  /** @param password new plain-text password; the user node stores only its hash */
  case class Update(user: CUser, nick: Option[String], password: Option[String], locale: Option[Locale]) extends Msg {
    override def toString: String = s"Update($user,$nick,${redacted(password)},$locale)"
  }

  case class DeleteFirstLoginCode(user: CUser) extends Msg

  case class GetByFirstLoginCode(email: Email, code: String) extends Msg

  case class Delete(user: CUser) extends Msg

  case class GetWorkspaceSecondaryOwners(organization: COrganization) extends Msg

  case class PutSubUsers(user: CUser, emails: IndexedSeq[Email]) extends Msg

  case class GetSubUsers(user: CUser) extends Msg
}
