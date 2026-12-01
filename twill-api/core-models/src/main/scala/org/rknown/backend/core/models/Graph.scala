package org.rknown.backend.core.models

import org.rknown.backend.core.models.Hash.Provider.{GraphLongHash, Uni}
import org.rknown.backend.core.models.Id.IdVariants.{MustHave, OneOf3}
import org.rknown.backend.core.rdf.Prefix

import java.time.Instant

/**
  * Created by Vaclav Zeman on 14. 8. 2017.
  */
case class Graph(id: Id,
                 user: Id,
                 workspace: Option[Id],
                 name: String,
                 isPrivate: Boolean,
                 linkSharing: Boolean,
                 lastEdit: Instant,
                 created: Instant,
                 comment: String,
                 tags: Set[String]) extends OneOf3[Id.Name, Id.Uri, Id.SharedName] with MustHave[Id.Uri] {
  def fixedId: Id.Uri = optId2
    .orElse(optId1.map(_.toUri(Prefix.cmg)))
    .orElse(optId3.flatMap(_.toTwoNumbers[Hash.Type.Graph]).map(_.toNumber.toName[Hash.Type.Uni].toUri(Prefix.cmg)))
    .getOrElse(Id.anonymousIdUri)
}

object Graph {

  case class Fulltext(graphId: Id.Name, name: String, comment: String, tags: Set[String], score: Double)

  case class GraphWithFolders(graph: GraphWithRole, folders: IndexedSeq[Id])

  case class GraphWithRole(graph: Graph, role: GraphRole)

  def apply(id: Id, user: Id): Graph = {
    val now = Instant.now()
    Graph(id, user, None, "", isPrivate = false, linkSharing = false, now, now, "", Set.empty)
  }

}
