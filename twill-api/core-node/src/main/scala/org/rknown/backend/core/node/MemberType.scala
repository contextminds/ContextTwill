package org.rknown.backend.core.node

/**
  * Created by Vaclav Zeman on 20. 2. 2020.
  */
sealed trait MemberType

object MemberType {

  def apply(string: String): Option[MemberType] = Some(string).collect {
    case "user" => User
    case "data" => Data
  }

  object User extends MemberType {
    override def toString: String = "user"
  }

  object Data extends MemberType {
    override def toString: String = "data"
  }

}