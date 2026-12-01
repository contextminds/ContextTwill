package org.rknown.backend.core.models

import org.rknown.backend.core.rdf.Prefix

sealed trait TypedPrefix[T] {
  def prefix: Prefix
}

object TypedPrefix {

  implicit object UserPrefix extends TypedPrefix[User] {
    def prefix: Prefix = Prefix.cmu
  }

  implicit object WorkspacePrefix extends TypedPrefix[Workspace] {
    def prefix: Prefix = Prefix.cmr
  }

  implicit object GraphPrefix extends TypedPrefix[Graph] {
    def prefix: Prefix = Prefix.cmg
  }

  implicit object TeamPrefix extends TypedPrefix[Team] {
    def prefix: Prefix = Prefix.cmm
  }

  implicit object FolderPrefix extends TypedPrefix[Folder] {
    def prefix: Prefix = Prefix.cms
  }

  implicit object KnowledgeBasePrefix extends TypedPrefix[KnowledgeBase] {
    def prefix: Prefix = Prefix.cmb
  }

}