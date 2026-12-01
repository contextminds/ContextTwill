package org.rknown.backend.core.models

/**
  * Created by Vaclav Zeman on 30. 3. 2020.
  */
sealed trait Role

object Role {

  case object Owner extends Role {
    override def toString: String = "owner"
  }

  case object Admin extends Role {
    override def toString: String = "admin"
  }

  case object Editor extends Role {
    override def toString: String = "editor"
  }

  case object Member extends Role {
    override def toString: String = "member"
  }

  case object Viewer extends Role {
    override def toString: String = "viewer"
  }

  implicit val roleOrdering: Ordering[Role] = {
    val orderedRoles = List(Owner, Admin, Editor, Member, Viewer)
    (x: Role, y: Role) => orderedRoles.indexOf(y) - orderedRoles.indexOf(x)
  }

  implicit class PimpedRole(x: Role) extends roleOrdering.OrderingOps(x)

  def apply(name: String): Option[Role] = name match {
    case "owner" => Some(Owner)
    case "admin" => Some(Admin)
    case "editor" => Some(Editor)
    case "member" => Some(Member)
    case "viewer" => Some(Viewer)
    case _ => None
  }

}