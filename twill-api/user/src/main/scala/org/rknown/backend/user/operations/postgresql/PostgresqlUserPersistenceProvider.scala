package org.rknown.backend.user.operations.postgresql

import org.rknown.backend.core.models._
import org.rknown.backend.core.util.FutureOps.NoData
import org.rknown.backend.sql.postgresql.PgDatabase
import org.rknown.backend.user.operations.persistence.UserPersistenceProvider
import org.rknown.backend.user.operations.postgresql.PostgresqlUserPersistenceProvider.UnsupportedPostgresqlKnowledgeBaseOps
import org.rknown.backend.user.operations.{FolderOps, GraphOps, KnowledgeBaseOps, TeamOps, UserOps, WorkspaceOps}

import scala.concurrent.{ExecutionContext, Future}

final class PostgresqlUserPersistenceProvider(database: PgDatabase)(implicit ec: ExecutionContext)
  extends UserPersistenceProvider {

  override def userOps(user: User): UserOps = new PostgresqlUserOps(user, database)

  override def workspaceOps(workspace: Workspace): WorkspaceOps = new PostgresqlWorkspaceOps(workspace, database)

  override def teamOps(team: Team): TeamOps = new PostgresqlTeamOps(team, database)

  override def folderOps(folder: Folder): FolderOps = new PostgresqlFolderOps(folder, database)

  override def graphOps(graph: Graph): GraphOps = new PostgresqlGraphOps(graph, database)

  override def knowledgeBaseOps(knowledgeBase: KnowledgeBase): KnowledgeBaseOps =
    new UnsupportedPostgresqlKnowledgeBaseOps

  override val userFactory: UserOps.Factory = new PostgresqlUserOps.Factory(database)

  override val workspaceFactory: WorkspaceOps.Factory = new PostgresqlWorkspaceOps.Factory(database)

  override val teamFactory: TeamOps.Factory = new PostgresqlTeamOps.Factory

  override val folderFactory: FolderOps.Factory = new PostgresqlFolderOps.Factory

  override val graphFactory: GraphOps.Factory = new PostgresqlGraphOps.Factory

  override val knowledgeBaseFactory: KnowledgeBaseOps.Factory = new UnsupportedPostgresqlKnowledgeBaseOps.Factory

  override val knowledgeBaseIdFactory: KnowledgeBaseOps.IdFactory = new UnsupportedPostgresqlKnowledgeBaseOps.IdFactory
}

object PostgresqlUserPersistenceProvider {

  private final class UnsupportedPostgresqlKnowledgeBaseOps extends KnowledgeBaseOps {
    override def update(name: Option[String], isPrivate: Option[Boolean]): Future[NoData] =
      PostgresqlSupport.unsupported("KnowledgeBase persistence")

    override def delete(): Future[NoData] = PostgresqlSupport.unsupported("KnowledgeBase persistence")
  }

  private object UnsupportedPostgresqlKnowledgeBaseOps {

    final class Factory extends KnowledgeBaseOps.Factory {
      override def createKnowledgeBase(owner: Either[TypedId.Name[User], TypedId.Name[Workspace]],
                                       name: String,
                                       isPrivate: Boolean): Future[KnowledgeBase] =
        PostgresqlSupport.unsupported("KnowledgeBase persistence")

      override def getKnowledgeBase(id: TypedId.Name[KnowledgeBase],
                                    user: Option[TypedId.Name[User]],
                                    workspace: Option[TypedId.Name[Workspace]]): Future[Option[KnowledgeBase]] =
        PostgresqlSupport.unsupported("KnowledgeBase persistence")
    }

    final class IdFactory extends KnowledgeBaseOps.IdFactory {
      override def getMaxId: Future[Long] = PostgresqlSupport.unsupported("KnowledgeBase persistence")
    }
  }

}