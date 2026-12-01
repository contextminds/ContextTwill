package org.rknown.backend.user

import org.apache.pekko.actor.typed.scaladsl.Behaviors
import org.apache.pekko.actor.typed.{ActorRef, ActorSystem, Behavior, DispatcherSelector}
import org.rknown.backend.core.http.client.{ConnectionPoolBuilder, ExclusiveConnectionPool}
import org.rknown.backend.core.node.Node.Message
import org.rknown.backend.core.node.actor.NodeProxy
import org.rknown.backend.core.node.{MemberType, Node, NodeMsg, TypedMember}
import org.rknown.backend.core.util.BasicExceptions.NotImplementedException
import org.rknown.backend.sql.SQLDatabase
import org.rknown.backend.sql.postgresql.{PgDatabase, PgSettings}
import org.rknown.backend.user.actor.UsersCache
import org.rknown.backend.user.fulltext.Fulltext
import org.rknown.backend.user.operations.OpsBuilder
import org.rknown.backend.user.operations.persistence.{UserPersistenceProvider, UserPersistenceProviderAccess}
import org.rknown.backend.user.operations.postgresql.PostgresqlUserPersistenceProvider

import scala.concurrent.duration.DurationInt
import scala.concurrent.{Await, ExecutionContext, Future}
import scala.language.postfixOps

/**
  * Created by Vaclav Zeman on 13. 8. 2017.
  */
object Main {

  val confPrefix = "cm.user"

  def proxy(database: Option[PgDatabase] = None)(implicit node: ActorRef[Node.Message]): Behavior[NodeMsg] = NodeProxy { implicit context =>
    implicit val system: ActorSystem[_] = context.system
    implicit val ec: ExecutionContext = context.system.dispatchers.lookup(DispatcherSelector.fromConfig("node-proxy-dispatcher"))
    implicit val elasticSearchWriter: ExclusiveConnectionPool[ElasticSearchWriter] = ExclusiveConnectionPool(ConnectionPoolBuilder(Fulltext.endpoint).withSettings(_.withMaxConnections(1)).withComputedMaxOpenRequests)
    val elasticSearchReader: ExclusiveConnectionPool[ElasticSearchReader] = ExclusiveConnectionPool(
      ConnectionPoolBuilder(Fulltext.endpoint).withComputedMaxOpenRequests,
      ExclusiveConnectionPool.MaxRequestDurationStrategy(6 seconds)
    )
    implicit val elasticSearchWriterRequestor: ExclusiveConnectionPool.ExclusiveRequestor[ElasticSearchWriter] = elasticSearchWriter.unsafeRequestor
    Await.result(Fulltext.ensureIndex(), 30.seconds)

    val persistenceProviders = {
      val pgDatabase = database.getOrElse {
        throw new IllegalStateException("The PostgreSQL metadata provider requires a shared PgDatabase instance.")
      }
      val provider = new PostgresqlUserPersistenceProvider(pgDatabase)
      new UserPersistenceProviderAccess {
        def use[T](f: UserPersistenceProvider => Future[T]): Future[T] = f(provider)

        def update: Future[Boolean] = Future.failed(NotImplementedException("User metadata update is not implemented by the PostgreSQL provider."))
      }
    }

    val usersCache = UsersCache(
      x => context.spawn(x, "users-cache"),
      user => persistenceProviders.use { implicit persistenceProvider =>
        OpsBuilder.userToUserOps(user).getPermissions
      }
    )
    new MainService(TypedMember(MemberType.User, context.self), usersCache, elasticSearchReader, persistenceProviders)
  }

  def nodeBehavior: Behavior[Message] = Behaviors.setup[Message] { context =>
    implicit val main: ActorRef[Message] = context.self
    implicit val system: ActorSystem[_] = context.system
    implicit val ec: ExecutionContext = system.dispatchers.lookup(DispatcherSelector.fromConfig("background-dispatcher"))
    val database = Await.result(SQLDatabase.create(PgSettings), 1.minute)
    val userNode = context.spawn(proxy(Some(database)), "user-proxy")
    context.watch(userNode)
    Node(() => ())
  }

  def main(args: Array[String]): Unit = {
    ActorSystem(nodeBehavior, "TwillLocal")
  }
}
