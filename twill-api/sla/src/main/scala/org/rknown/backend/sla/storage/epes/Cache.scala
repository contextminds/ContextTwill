package org.rknown.backend.sla.storage.epes

import org.apache.pekko.Done
import org.apache.pekko.actor.typed.scaladsl.AskPattern._
import org.apache.pekko.actor.typed.scaladsl.Behaviors
import org.apache.pekko.actor.typed.{ActorRef, ActorSystem, Behavior}
import org.apache.pekko.pattern.StatusReply
import org.apache.pekko.stream.scaladsl.Source
import org.apache.pekko.util.Timeout
import org.rknown.backend.core.models.sla.Entity
import org.rknown.backend.core.pekko.actor.ActorRefOps.PimpedActorRefWithStatusSender
import org.rknown.backend.core.util.FutureOps.PimpedFuture
import org.rknown.backend.sla.storage.{EntityCountersDump, SlaMetadataProvider}
import org.rknown.backend.sla.EntityCountersStorage

import scala.annotation.tailrec
import scala.concurrent.{ExecutionContext, Future}
import scala.language.postfixOps
import scala.util.Success

private[epes] object Cache {
  sealed trait Command

  private case class GetEntityData(entity: Entity, sender: ActorRef[ActorRef[EntityData.Command]]) extends Command

  private case class RemoveEntityData(entity: Entity) extends Command

  private case class PersistAll(sender: ActorRef[StatusReply[Done]]) extends Command

  private case class ChildStopped(entity: Entity, child: ActorRef[EntityData.Command]) extends Command

  def get(entity: Entity)(implicit actorRef: ActorRef[Command], timeout: Timeout, system: ActorSystem[_]): Future[ActorRef[EntityData.Command]] = actorRef.ask(GetEntityData(entity, _))

  def remove(entity: Entity)(implicit actorRef: ActorRef[Command]): Unit = actorRef ! RemoveEntityData(entity)

  def persistAll()(implicit actorRef: ActorRef[Command], timeout: Timeout, system: ActorSystem[_]): Future[Done] = actorRef.askWithStatus(PersistAll(_))

  def apply()(implicit ec: ExecutionContext,
              system: ActorSystem[_],
              metadataProvider: SlaMetadataProvider,
              timeout: Timeout,
              ecd: EntityCountersDump,
              storage: EntityCountersStorage): Behavior[Command] = Behaviors.setup { context =>
    val cache = collection.mutable.HashMap.empty[Entity, ActorRef[EntityData.Command]]
    Behaviors.receiveMessage[Command] {
      //Get cached entity data
      //If it is not occured then load a new entity data cache from disk lazily
      //Each entity data is a watched actor. If the actor is stopped, it is removed from the cache and data are persisted.
      case GetEntityData(entity, sender) =>
        cache.get(entity) match {
          case Some(entityData) =>
            sender ! entityData
          case None =>
            implicit val selfActor: ActorRef[Command] = context.self
            val actorName = s"entitydata-${
              entity match {
                case Entity.Ip(_) => "IP"
                case Entity.Workspace(id) => s"workspace-${id.name}"
                case Entity.User(id) => s"user-${id.name}"
                case Entity.Graph(id) => s"graph-${id.name}"
              }
            }"

            @tailrec def spawnWithUniqueName(c: Int): ActorRef[EntityData.Command] = {
              val nameSuggestion = if (c == 0) actorName else s"$actorName-$c"
              context.child(nameSuggestion) match {
                case Some(_) => spawnWithUniqueName(c + 1) // already taken, try next
                case None => context.spawn(EntityData(entity), nameSuggestion)
              }
            }

            val entityData = spawnWithUniqueName(0)
            cache.put(entity, entityData)
            context.watchWith(entityData, ChildStopped(entity, entityData))
            sender ! entityData
        }
        Behaviors.same
      //If a user purchase a new subscription or a subscription is deleted or there are any changes, then entity data should be revalidated
      //We simply remove data from the cache. Once data are loaded again to the cache it should have new revalidated information.
      case RemoveEntityData(entity) =>
        for (entityData <- cache.get(entity)) {
          entityData ! EntityData.Timeout
          //context.stop(entityData)
          cache.remove(entity)
        }
        Behaviors.same
      //When any child actor (entity data) is stopped - it is persisted. Therefore we can remove the entity from the cache.
      //After 5 minutes all persisted data are sync onto disk.
      //The sync op is very time-consuming operation, therefore, it is not called once the actor is stopped.
      case ChildStopped(entity, childActor) =>
        cache.get(entity).filter(_ == childActor).foreach(_ => cache.remove(entity))
        Behaviors.same
      //If any entity data were persisted, after 5 minutes the sync op is executed.
      case PersistAll(sender) =>
        val persisted = Source(cache.valuesIterator.toList).mapAsyncUnordered(64) { implicit child =>
          EntityData.persistAndStop.transform(Success(_))
        }.runFold(0 -> 0) { case ((success, failure), res) =>
          (success + res.map(_ => 1).getOrElse(0)) -> (failure + res.map(_ => 0).getOrElse(1))
        }.tap(x => println(s"Persisted ${x._1} (failed: ${x._2})"))
        sender.completeWith(persisted.map(_ => Done))
        Behaviors.same
    }
  }
}
