package org.rknown.backend.core.models

sealed trait GraphRole {
  def canEditContent: Boolean = false

  def canEditMetadata: Boolean = false
}

object GraphRole {
  case object Viewer extends GraphRole

  case object ContentEditor extends GraphRole {
    override def canEditContent: Boolean = true
  }

  case object MetadataEditor extends GraphRole {
    override def canEditContent: Boolean = true

    override def canEditMetadata: Boolean = true
  }

  def apply(value: String): Option[GraphRole] = value match {
    case "viewer" => Some(Viewer)
    case "contentEditor" => Some(ContentEditor)
    case "metadataEditor" => Some(MetadataEditor)
    case "editor" => Some(ContentEditor)
    case _ => None
  }

  def fromPriority(priority: Int): GraphRole = priority match {
    case x if x >= 2 => MetadataEditor
    case 1 => ContentEditor
    case _ => Viewer
  }
}
