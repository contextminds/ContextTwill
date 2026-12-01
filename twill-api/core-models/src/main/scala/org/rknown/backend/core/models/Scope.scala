package org.rknown.backend.core.models

import org.rknown.backend.core.models.Scope.ScopeType

import scala.language.implicitConversions

/**
  * Created by Vaclav Zeman on 30. 7. 2020.
  */
sealed trait Scope {
  def value: String

  def scopeType: ScopeType
}

object Scope {

  sealed trait LocalScope extends Scope

  sealed trait ScopeType

  case object Public extends LocalScope with ScopeType {
    def value: String = "public"

    def scopeType: ScopeType = this
  }

  case object User extends LocalScope with ScopeType {
    def value: String = "user"

    def scopeType: ScopeType = this
  }

  case class Workspace(id: Id.Name) extends LocalScope {
    def value: String = s"workspace:${id.name}"

    def scopeType: ScopeType = Workspace
  }

  case object Workspace extends ScopeType

  case class Folder(workspace: Id.Name, id: Id.Name) extends LocalScope {
    def value: String = s"folder:${workspace.name}:${id.name}"

    def scopeType: ScopeType = Folder
  }

  case object Folder extends ScopeType

  def apply(x: String): Option[Scope] = {
    val WorkspaceMatcher = "workspace:(.+)".r
    val FolderMatcher = "folder:(.+?):(.+)".r
    x match {
      case "public" => Some(Public)
      case "user" => Some(User)
      case WorkspaceMatcher(id) => Some(Workspace(Id.Name(id)))
      case FolderMatcher(workspace, id) => Some(Folder(Id.Name(workspace), Id.Name(id)))
      case _ => None
    }
  }

  private def scopeTypeToNumber(scopeType: ScopeType): Int = scopeType match {
    case User => 0
    case Folder => 1
    case Workspace => 2
    case Public => 3
  }

  implicit def scopeToScopeType(x: Scope): ScopeType = x.scopeType

  implicit val scopeTypeOrdering: Ordering[ScopeType] = Ordering.by[ScopeType, Int](scopeTypeToNumber)

//  implicit val scopeSerializer: Serializer[Scope] = (v: Scope) => {
//    val baos = new ByteArrayOutputStream()
//    baos.write(scopeTypeToNumber(v))
//    v match {
//      case Scope.Workspace(id) => baos.write(Serializer.serialize(id.name))
//      case Scope.Folder(id) => baos.write(Serializer.serialize(id.name))
//      case _ =>
//    }
//    baos.toByteArray
//  }
//
//  implicit val scopeDeserializer: Deserializer[Scope] = (v: Array[Byte]) => {
//    val bais = new ByteArrayInputStream(v)
//    bais.read() match {
//      case 0 => Scope.User
//      case 1 => Scope.Workspace(Id.Name(Deserializer.deserialize[String](bais)))
//      case 2 => Scope.Public
//      case 3 => Scope.Dbpedia
//      case x => throw new Deserializer.DeserializationException(s"Invalid type of scope $x.")
//    }
//  }

  implicit class PimpedScopes(val scopes: Set[Scope]) extends AnyVal {
    def toLocalScopes: Set[LocalScope] = scopes.collect { case x: LocalScope => x }
  }

}