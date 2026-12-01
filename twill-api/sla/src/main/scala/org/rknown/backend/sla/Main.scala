package org.rknown.backend.sla

import org.apache.pekko.actor.CoordinatedShutdown
import org.apache.pekko.actor.typed.scaladsl.Behaviors
import org.apache.pekko.actor.typed.{ActorSystem, Behavior}
import org.rknown.backend.core.models.sla.{Entity, Restriction, UsedUnits}
import org.rknown.backend.core.pekko.ExecutionContexts
import org.rknown.backend.core.pekko.ExecutionContexts.Background
import org.rknown.backend.core.pekko.actor.ActorBuilder
import org.rknown.backend.core.proto.Grpc
import org.rknown.backend.core.protobuf.services.{SlaServicePowerApi, SlaServicePowerApiHandler}
import org.rknown.backend.sla.storage.epes.EventuallyPersistentEntityStorage
import org.rknown.backend.sla.storage.{EntityCountersDump, EntityStorage, PostgreSqlSlaMetadataProvider, SlaMetadataProvider}
import org.rknown.backend.sql.SQLDatabase
import org.rknown.backend.sql.postgresql.{PgDatabase, PgKVStore, PgSettings}

import scala.concurrent.duration.DurationInt
import scala.concurrent.{Await, ExecutionContext}
import scala.language.postfixOps

/**
  * Created by Vaclav Zeman on 1. 9. 2017.
  */
object Main {

  def createService()(implicit ecs: ExecutionContexts, system: ActorSystem[_], actorBuilder: ActorBuilder, db: PgDatabase): SlaServicePowerApi = {
    implicit val ec: ExecutionContext = ecs[Background]
    implicit val metadataProvider: SlaMetadataProvider = new PostgreSqlSlaMetadataProvider(db)
    implicit val entityCountersDump: EntityCountersDump = EntityCountersDump()
    implicit val storage: EntityCountersStorage = Await.result(PgKVStore[Entity, Map[Restriction.Id, UsedUnits]]("sla", "entity_counters", createIfMissing = false), 1 minute)._1
    implicit val entityStorage: EntityStorage = new EventuallyPersistentEntityStorage
    CoordinatedShutdown.get(system).addTask(CoordinatedShutdown.PhaseBeforeServiceUnbind, "persist entity counters")(() => entityStorage.persistAll())
    new Service
  }

  def behavior: Behavior[Grpc.Command] = {
    Behaviors.setup[Grpc.Command] { implicit context =>
      implicit val system: ActorSystem[_] = context.system
      implicit val ecs: ExecutionContexts = new ExecutionContexts(system.dispatchers)
      implicit val ec: ExecutionContext = ecs[Background]
      implicit val db: PgDatabase = Await.result(SQLDatabase.create(PgSettings), 1.minute)
      Grpc(context.self, SlaServicePowerApiHandler(createService()), Grpc.GrpcSettings.fromSettings).bind()
      Behaviors.receiveMessage[Grpc.Command] {
        case Grpc.Command.Stop =>
          CoordinatedShutdown(context.system).run(CoordinatedShutdown.UnknownReason)
          Behaviors.same
        case Grpc.Command.Started(_) => Behaviors.same
      }
    }
  }

  def main(args: Array[String]): Unit = {
    //implicit val ec: ExecutionContext = ExecutionContext.fromExecutor((runnable: Runnable) => new Thread(runnable).start())
    val system = ActorSystem[Grpc.Command](behavior, "ContextMindsSla")
    Grpc.stopOnPress(system)
  }

}
