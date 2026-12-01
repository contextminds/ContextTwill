package org.rknown.backend.user.operations.persistence

import org.rknown.backend.core.models.{Folder, Graph, KnowledgeBase, Team, User, Workspace}
import org.rknown.backend.user.operations.{FolderOps, GraphOps, KnowledgeBaseOps, TeamOps, UserOps, WorkspaceOps}

/**
  * Creates storage-specific operation implementations while keeping validation,
  * reactions, and public message handling independent of the selected store.
  */
trait UserPersistenceProvider {
  def userOps(user: User): UserOps

  def workspaceOps(workspace: Workspace): WorkspaceOps

  def teamOps(team: Team): TeamOps

  def folderOps(folder: Folder): FolderOps

  def graphOps(graph: Graph): GraphOps

  def knowledgeBaseOps(knowledgeBase: KnowledgeBase): KnowledgeBaseOps

  def userFactory: UserOps.Factory

  def workspaceFactory: WorkspaceOps.Factory

  def teamFactory: TeamOps.Factory

  def folderFactory: FolderOps.Factory

  def graphFactory: GraphOps.Factory

  def knowledgeBaseFactory: KnowledgeBaseOps.Factory

  def knowledgeBaseIdFactory: KnowledgeBaseOps.IdFactory
}
