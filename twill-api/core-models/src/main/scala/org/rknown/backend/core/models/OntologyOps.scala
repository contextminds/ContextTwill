package org.rknown.backend.core.models

import org.rknown.backend.core.rdf.Prefix.cml
import org.rknown.backend.core.rdf.{Ontology, TripleItem}

object OntologyOps {

  implicit class PimpedOntology(val ontology: Ontology.type) extends AnyVal {
    def `cm:permissionLevel`(permissionLevel: PermissionLevel): TripleItem.PrefixedUri = {
      val localName = permissionLevel match {
        case PermissionLevel.CanRead => "canRead"
        case PermissionLevel.CanAdd => "canAdd"
        case PermissionLevel.CanRemove => "canRemove"
      }
      cml :+ localName
    }
  }

}