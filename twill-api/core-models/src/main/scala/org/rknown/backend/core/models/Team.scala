package org.rknown.backend.core.models

import org.rknown.backend.core.models.Id.IdVariants.{MustHave, OneOf2}
import org.rknown.backend.core.rdf.Prefix

/**
  * Created by Vaclav Zeman on 21. 2. 2019.
  */
case class Team(id: Id, workspace: Id, name: String, isPrimary: Boolean) extends OneOf2[Id.Name, Id.Uri] with MustHave[Id.Uri] {
  def fixedId: Id.Uri = optId2.orElse(optId1.map(_.toUri(Prefix.cmm))).getOrElse(Id.anonymousIdUri)
}

object Team {

  sealed trait Member {
    val user: User
    val isEditor: Boolean
  }

  object Member {

    case class Simple(user: User, isEditor: Boolean) extends Member

    case class Resolved(user: User, isEditor: Boolean, exists: Boolean, isMemberOfTheWorkspace: Boolean, newlyCreated: Boolean = false) extends Member

    final case class Detailed(user: User, isEditor: Boolean, firstLoginCode: Option[String]) extends Member {
      override def toString: String = s"Detailed($user,$isEditor)"
    }

  }

  case class TeamWithFolders(team: Team, folders: IndexedSeq[Id])

}
