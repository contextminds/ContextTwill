package org.rknown.backend.core.models

/**
  * Created by Vaclav Zeman on 29. 7. 2020.
  */
case class Permissions(workspaces: Map[Id.Name, Permissions.Workspace])

object Permissions {

  case class Workspace(role: Role, folders: Map[Id.Name, Set[PermissionLevel]]) {
    def canReadSomething: Boolean = role >= Role.Admin || folders.nonEmpty
  }

  def empty: Permissions = Permissions(Map.empty)

}