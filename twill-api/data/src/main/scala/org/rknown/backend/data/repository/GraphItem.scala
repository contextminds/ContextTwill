package org.rknown.backend.data.repository

import org.rknown.backend.core.models.Hash.Provider.Uni
import org.rknown.backend.core.models.{Email, Graph, Id, Permissions, Role, Scope, User}

import java.time.Instant

/**
  * Created by Vaclav Zeman on 27. 9. 2018.
  */
case class GraphItem(id: Id.Name)(val isPrivate: Boolean, val owner: Id.Name, val viewers: Set[Email], val workspace: Option[Id.Name], val folders: Set[Id.Name], val name: String, val createdAt: Instant, val lastModified: Instant) {
  lazy val idNumber: Long = id.toNumber.map(_.number).get

  //def canRead(user: User): Boolean = !isPrivate || isOwnerOrViewer(user)

  //def isOwner(user: User): Boolean = owner.hasSameIdAs(user.id)

  //def isOwnerOrViewer(user: User): Boolean = isOwner(user) || viewers(user.email)

  def withOwner(x: Id.Name): GraphItem = GraphItem(id)(isPrivate, x, viewers, workspace, folders, name, createdAt, lastModified)

  def withIsPrivate(x: Boolean): GraphItem = GraphItem(id)(x, owner, viewers, workspace, folders, name, createdAt, lastModified)

  def withViewers(x: Set[Email]): GraphItem = GraphItem(id)(isPrivate, owner, x, workspace, folders, name, createdAt, lastModified)

  def withName(x: String): GraphItem = GraphItem(id)(isPrivate, owner, viewers, workspace, folders, x, createdAt, lastModified)

  def withoutWorkspace: GraphItem = GraphItem(id)(isPrivate, owner, viewers, None, Set.empty, name, createdAt, lastModified)

  def withAddedFolder(folder: Id.Name): GraphItem = GraphItem(id)(isPrivate, owner, viewers, workspace, folders + folder, name, createdAt, lastModified)

  def withRemovedFolder(folder: Id.Name): GraphItem = GraphItem(id)(isPrivate, owner, viewers, workspace, folders - folder, name, createdAt, lastModified)

  def withLastModified(x: Instant): GraphItem = GraphItem(id)(isPrivate, owner, viewers, workspace, folders, name, createdAt, x)

  def accessibleScopes(user: User, permissions: Permissions, scopes: Set[Scope]): Set[Scope] = {
    scopes.filter {
      case Scope.Public => !isPrivate
      case Scope.User => user.id.hasSameIdAs(owner) || viewers(user.email)
      case Scope.Folder(workspaceId, folderId) => folders(folderId) && workspace.exists(id => id == workspaceId && permissions.workspaces.get(id).exists(w => w.role >= Role.Admin || w.folders.contains(folderId)))
      case Scope.Workspace(workspaceId) => workspace.exists(id => id == workspaceId && permissions.workspaces.get(id).exists(w => w.role >= Role.Admin || (w.role >= Role.Member && folders.exists(w.folders.contains))))
    }
  }
}

object GraphItem {

  def apply(id: Id.Name, isPrivate: Boolean, owner: Id.Name, viewers: Set[Email], workspace: Option[Id.Name], folders: Set[Id.Name], name: String): GraphItem = {
    val now = Instant.now()
    GraphItem(id)(isPrivate, owner, viewers, workspace, folders, name, now, now)
  }

  def apply(graph: Graph, viewers: Set[Email]): Option[GraphItem] = {
    for {
      graphId <- graph.optId1
      ownerId <- graph.user.extract[Id.Name]
    } yield {
      GraphItem(graphId)(graph.isPrivate, ownerId, viewers, graph.workspace.flatMap(_.extract[Id.Name]), Set.empty, graph.name, graph.created, graph.lastEdit)
    }
  }

  //def fromName(id: Id.Name): GraphItem = GraphItem(id)(false, Id.Name(""), Set.empty)

}
