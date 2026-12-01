package org.rknown.backend.core.models

import org.rknown.backend.core.models.Id.IdVariants.{MustHave, OneOf2}
import org.rknown.backend.core.rdf.Prefix

import java.time.Instant
import scala.language.implicitConversions

/**
  * Created by Vaclav Zeman on 29. 5. 2019.
  */
case class KnowledgeBase(id: Id, name: String, isPrivate: Boolean, created: Instant, updated: Instant, owner: Either[TypedId.Name[User], TypedId.Name[Workspace]]) extends OneOf2[Id.Name, Id.Uri] with MustHave[Id.Uri] {
  def fixedId: Id.Uri = optId2.orElse(optId1.map(_.toUri[KnowledgeBase])).getOrElse(Id.anonymousIdUri)
}
