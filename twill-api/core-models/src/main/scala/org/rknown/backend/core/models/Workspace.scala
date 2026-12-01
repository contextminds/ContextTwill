package org.rknown.backend.core.models

import org.rknown.backend.core.models.Id.IdVariants.{MustHave, OneOf2}
import org.rknown.backend.core.rdf.Prefix

/**
  * Created by Vaclav Zeman on 21. 2. 2019.
  */
case class Workspace(id: Id, name: String, owner: Id) extends OneOf2[Id.Name, Id.Uri] with MustHave[Id.Uri] {
  def fixedId: Id.Uri = optId2.orElse(optId1.map(_.toUri(Prefix.cmr))).getOrElse(Id.anonymousIdUri)
}

object Workspace {

  case class WorkspaceWithRole(workspace: Workspace, role: Role)

  object SecondaryOwner {
    case class Resolved(user: User, exists: Boolean)
  }

}
