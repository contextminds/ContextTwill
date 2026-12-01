package org.rknown.backend.core.models

/**
  * Created by Vaclav Zeman on 21. 2. 2019.
  */
sealed trait PermissionLevel

object PermissionLevel {

  case object CanRead extends PermissionLevel

  case object CanAdd extends PermissionLevel

  case object CanRemove extends PermissionLevel

  /*case object CanAddMember extends PermissionLevel

  case object CanRemoveMember extends PermissionLevel*/

}
