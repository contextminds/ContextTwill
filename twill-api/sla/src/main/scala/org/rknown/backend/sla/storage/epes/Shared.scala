package org.rknown.backend.sla.storage.epes

import org.apache.pekko.actor.typed._
import org.apache.pekko.actor.typed.scaladsl.{AbstractBehavior, ActorContext, Behaviors}
import org.apache.pekko.pattern.StatusReply
import org.apache.pekko.util.Timeout
import org.rknown.backend.core.models.Email
import org.rknown.backend.core.models.sla.{Entity, EntityCounters, Subscription}
import org.rknown.backend.core.util.FutureOps.{FutureOption, PimpedFuture}
import org.rknown.backend.sla.storage.{EntityCountersDump, SlaMetadataProvider}
import org.rknown.backend.sla.storage.epes.EntityData._
import org.rknown.backend.sla.EntityCountersStorage

import scala.concurrent.{ExecutionContext, Future}
import scala.util.{Failure, Success}

private[epes] class Shared(entity: Entity, superEntity: Entity, subscription: Subscription)
                          (implicit context: ActorContext[Command],
                           ec: ExecutionContext,
                           system: ActorSystem[_],
                           metadataProvider: SlaMetadataProvider,
                           timeout: Timeout,
                           cache: ActorRef[Cache.Command],
                           ecd: EntityCountersDump,
                           storage: EntityCountersStorage) extends AbstractBehavior[Command](context) {
  private var email: Option[Option[Email]] = None
  private var privateEntityCounters: Option[EntityCounters] = None

  private case class FetchedEmail(email: Option[Email]) extends StateCommand

  private case class SharedEntityIsNotValid(entityCounters: EntityCounters) extends StateCommand

  private case class FetchedPrivateEntityCounters(entityCounters: EntityCounters) extends StateCommand

  private def getSuperEntityData(email: Option[Option[Email]], privateEntityCounters: Option[EntityCounters]): Future[Option[ActorRef[Command]]] = Cache.get(superEntity).flatMap { implicit superEntityData =>
    getSubUsers.flatMap { subUsers =>
      val fetchedEmail = email match {
        case Some(email) => Future.successful(email)
        case None => metadataProvider.fetchEmail(entity).tap(context.self ! FetchedEmail(_))
      }
      fetchedEmail.flatMap { email =>
        if (email.exists(subUsers)) {
          //entity is in the subusers set we ge on the super entity counters fetching
          Future.successful(Some(superEntityData))
        } else {
          //entity is not in the subusers set (invalid shared subscription)
          //fetch current used units for the entity and go to the free state
          fetchUsedUnits(entity, subscription, Nil).map { x =>
            val merged = privateEntityCounters.iterator.flatMap(_.counters).foldLeft(x.counters) { case (res, (id, usedUnits)) =>
              res + (id -> usedUnits)
            }
            context.self ! SharedEntityIsNotValid(EntityCounters(x.subscription, merged))
            None
          }
        }
      }
    }
  }

  private def getPrivateAndSharedEntityCounters(email: Option[Option[Email]], privateEntityCounters: Option[EntityCounters]): Future[Option[EntityCountersData]] = {
    FutureOption(getSuperEntityData(email, privateEntityCounters)).flatMap { implicit superEntityData =>
      FutureOption(getEntityCounters.flatMap { x =>
        privateEntityCounters match {
          //we fetched the shared entity counters and the private/personal entity counter has been initialized
          //both counters private/shared are returned
          case Some(privateEntityCounters) => Future.successful(Some(EntityCountersData(privateEntityCounters, Some(x.shared))))
          //private entity counter has not been fetched yet
          //we fetch personal counters
          case None => fetchUsedUnits(entity, x.subscription, Nil).map { privateEntityCounters =>
            //for personal entity counters we filter (use) only such restrictions which are defined in the shared subscription
            val data = EntityCountersData(privateEntityCounters.nonShared, Some(x.shared))
            //we change the actor state with fetched personal entity counters
            context.self ! FetchedPrivateEntityCounters(data.privateEntityCounters)
            Some(data)
          }
        }
      })
    }.future
  }

  def onMessage(msg: Command): Behavior[Command] = msg match {
    case EntityData.Timeout =>
      privateEntityCounters match {
        case Some(x) => persisted(entity, x.counters)
        case None => Behaviors.stopped
      }
    case msg: EntityData.PersistAndStop =>
      privateEntityCounters match {
        case Some(x) =>
          context.self ! msg
          persisted(entity, x.counters)
        case None => Behaviors.stopped
      }
    case EntityData.DeleteEntity => deleted(entity)
    case m@GetSuperEntity(sender) =>
      getSuperEntityData(email, privateEntityCounters).logFailed().onComplete {
        case Success(Some(_)) => sender ! StatusReply.success(Some(superEntity))
        case Success(None) => context.self ! m
        case Failure(exception) => sender ! StatusReply.error(exception)
      }
      this
    //no sale for free-shared subscription
    case GetSale(sender) =>
      sender ! StatusReply.success(None)
      this
    //no subusers for free-shared subscription
    case GetSubUsers(sender) =>
      sender ! StatusReply.success(Set.empty)
      this
    case m@GetEntityCounters(sender) =>
      getPrivateAndSharedEntityCounters(email, privateEntityCounters).logFailed().onComplete {
        case Success(Some(data)) => sender ! StatusReply.success(data.merged)
        case Success(None) => context.self ! m
        case Failure(exception) => sender ! StatusReply.error(exception)
      }
      this
    case m@Accumulate(oldData, newData, false, sender) =>
      privateEntityCounters match {
        //while accumulating data the personal entity counters must be already fetched
        case Some(privateEntityCounters) =>
          //atomicity checking for personal entity counters
          if (privateEntityCounters == oldData.nonShared) {
            //it is atomic - go on to accumulate shared entity counters
            Cache.get(superEntity).flatMap { implicit superEntityData =>
              accumulate(oldData.shared, newData.shared, sharedOnly = true)
            }.onComplete {
              case Success(None) =>
                //everything was accumulated atomically
                sender ! StatusReply.success(None)
                //update personal entity counters - go to a new shared state
                val nonShared = newData.nonShared
                context.self ! FetchedPrivateEntityCounters(nonShared)
                //accumulation logging
                ecd.log(entity, nonShared)
              //shared entity counters update is not atomic - send back all changes
              case Success(x) => sender ! StatusReply.success(Some(EntityCountersData(privateEntityCounters, x).merged))
              case Failure(exception) => sender ! StatusReply.error(exception)
            }
          } else {
            //personal entity counters update is not atomic - send back changes for personal data only
            sender ! StatusReply.success(Some(EntityCountersData(privateEntityCounters, Some(oldData.shared)).merged))
          }
        //if personal entity counters are not fetched - we call fetching method and send the accumulating message again
        case None => getPrivateAndSharedEntityCounters(email, privateEntityCounters).logFailed().onComplete {
          case Success(_) => context.self ! m
          case Failure(exception) => sender ! StatusReply.error(exception)
        }
      }
      this
    case FetchedEmail(email) =>
      this.email = Some(email)
      this
    case FetchedPrivateEntityCounters(x) =>
      privateEntityCounters = Some(x)
      this
    case SharedEntityIsNotValid(entityCounters) => new Free(entity, entityCounters)
    case _ => Behaviors.unhandled
  }

}
