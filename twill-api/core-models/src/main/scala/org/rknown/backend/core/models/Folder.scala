package org.rknown.backend.core.models

import org.rknown.backend.core.models.Id.IdVariants.{MustHave, OneOf2}
import org.rknown.backend.core.rdf.Prefix

/**
  * Created by Vaclav Zeman on 21. 2. 2019.
  */
case class Folder(id: Id, name: String, workspace: Id, parent: Option[Id]) extends OneOf2[Id.Name, Id.Uri] with MustHave[Id.Uri] {
  def fixedId: Id.Uri = optId2.orElse(optId1.map(_.toUri(Prefix.cms))).getOrElse(Id.anonymousIdUri)
}

object Folder