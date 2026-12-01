package org.rknown.backend.user.operations

import org.apache.pekko.actor.typed.ActorSystem
import org.rknown.backend.core.http.client.ExclusiveConnectionPool.ExclusiveRequestor
import org.rknown.backend.core.models._
import org.rknown.backend.user.operations.persistence.UserPersistenceProvider
import org.rknown.backend.user.operations.persistent.PersistentFulltextOps
import org.rknown.backend.user.operations.react.{ReactFolderOps, ReactGraphOps, ReactUserOps, ReactWorkspaceOps}
import org.rknown.backend.user.operations.validation._
import org.rknown.backend.user.{ElasticSearchReader, ElasticSearchWriter}

import scala.concurrent.ExecutionContext
import scala.language.implicitConversions

/**
  * Created by Vaclav Zeman on 18. 2. 2020.
  */
object OpsBuilder {

  implicit def graphToGraphOps(graph: Graph)(implicit actorSystem: ActorSystem[_],
                                             ec: ExecutionContext,
                                             persistenceProvider: UserPersistenceProvider,
                                             elasticSearchWriter: ExclusiveRequestor[ElasticSearchWriter]): GraphOps = {
    new ValidationGraphOps(graph, new ReactGraphOps(graph, persistenceProvider.graphOps(graph)))
  }

  implicit def folderToFolderOps(folder: Folder)(implicit actorSystem: ActorSystem[_],
                                                 ec: ExecutionContext,
                                                 persistenceProvider: UserPersistenceProvider,
                                                 elasticSearchWriter: ExclusiveRequestor[ElasticSearchWriter]): FolderOps = {
    val reacted = new ReactFolderOps(folder, persistenceProvider.folderOps(folder))
    new ValidationFolderOps(folder, reacted)
  }

  implicit def teamToTeamOps(team: Team)(implicit ec: ExecutionContext,
                                         persistenceProvider: UserPersistenceProvider): TeamOps = {
    new ValidationTeamOps(team, persistenceProvider.teamOps(team))
  }

  implicit def workspaceToWorkspaceOps(workspace: Workspace)(implicit actorSystem: ActorSystem[_],
                                                             ec: ExecutionContext,
                                                             persistenceProvider: UserPersistenceProvider,
                                                             elasticSearchWriter: ExclusiveRequestor[ElasticSearchWriter]): WorkspaceOps = {
    val persisted = persistenceProvider.workspaceOps(workspace)
    val reacted = new ReactWorkspaceOps(workspace, persisted)
    new ValidationWorkspaceOps(workspace, reacted)
  }

  implicit def userToUserOps(user: User)(implicit actorSystem: ActorSystem[_],
                                         ec: ExecutionContext,
                                         persistenceProvider: UserPersistenceProvider,
                                         elasticSearchWriter: ExclusiveRequestor[ElasticSearchWriter]): UserOps = {
    val persisted = persistenceProvider.userOps(user)
    val reacted = new ReactUserOps(user, persisted)
    new ValidationUserOps(user, reacted)
  }

  implicit def knowledgeBaseToKnowledgeBaseOps(knowledgeBase: KnowledgeBase)(implicit persistenceProvider: UserPersistenceProvider): KnowledgeBaseOps = {
    new ValidationKnowledgeBaseOps(persistenceProvider.knowledgeBaseOps(knowledgeBase))
  }

  implicit def graphToFactoryOps(graph: Graph.type)(implicit persistenceProvider: UserPersistenceProvider): GraphOps.Factory = persistenceProvider.graphFactory

  implicit def folderToFactoryOps(folder: Folder.type)(implicit persistenceProvider: UserPersistenceProvider): FolderOps.Factory = persistenceProvider.folderFactory

  implicit def teamToFactoryOps(team: Team.type)(implicit persistenceProvider: UserPersistenceProvider): TeamOps.Factory = persistenceProvider.teamFactory

  implicit def workspaceToFactoryOps(workspace: Workspace.type)(implicit persistenceProvider: UserPersistenceProvider): WorkspaceOps.Factory = persistenceProvider.workspaceFactory

  implicit def userToFactoryOps(user: User.type)(implicit persistenceProvider: UserPersistenceProvider): UserOps.Factory = {
    new ValidationUserOps.Factory(persistenceProvider.userFactory)
  }

  implicit def knowledgeBaseToFactoryOps(knowledgeBase: KnowledgeBase.type)(implicit persistenceProvider: UserPersistenceProvider): KnowledgeBaseOps.Factory = persistenceProvider.knowledgeBaseFactory

  implicit def knowledgeBaseToIdFactoryOps(knowledgeBase: KnowledgeBase.type)(implicit persistenceProvider: UserPersistenceProvider): KnowledgeBaseOps.IdFactory = persistenceProvider.knowledgeBaseIdFactory

  def fulltextOps(implicit ec: ExecutionContext,
                  system: ActorSystem[_],
                  elasticSearchReader: ExclusiveRequestor[ElasticSearchReader]): FulltextOps = new ValidationFulltextOps(new PersistentFulltextOps)

}
