package org.rknown.backend.sla.storage.epes

import org.apache.pekko.actor.typed._
import org.apache.pekko.actor.typed.scaladsl.{AbstractBehavior, ActorContext, Behaviors}
import org.apache.pekko.pattern.StatusReply
import org.apache.pekko.util.Timeout
import org.rknown.backend.core.models.Email
import org.rknown.backend.core.models.sla.{Entity, EntityCounters, Sale, Subscription}
import org.rknown.backend.core.util.FutureOps.PimpedFuture
import org.rknown.backend.core.util.TypedKeyMap
import org.rknown.backend.sla.EntityCountersStorage
import org.rknown.backend.sla.storage.{EntityCountersDump, SlaMetadataProvider}
import org.rknown.backend.sla.storage.epes.EntityData._

import scala.concurrent.{ExecutionContext, Future}
import scala.util.{Failure, Success}

private[epes] class Premium(entity: Entity,
                            subscription: Subscription,
                            sale: Option[Sale])(
                             implicit context: ActorContext[Command],
                             ec: ExecutionContext,
                             system: ActorSystem[_],
                             metadataProvider: SlaMetadataProvider,
                             timeout: Timeout,
                             ecd: EntityCountersDump,
                             storage: EntityCountersStorage
                           ) extends AbstractBehavior[Command](context) {
  private var data: TypedKeyMap[Data] = TypedKeyMap(sale.map(x => SaleData(Some(x))))

  private case class FetchedData(data: Data) extends StateCommand

  private def fetchSubUsers: Future[SubUsersData] = metadataProvider.fetchSubUsers(entity).map { x =>
    val data = SubUsersData(x.iterator.take(subscription.maxSubUsers).toSet)
    context.self ! FetchedData(data)
    data
  }.logFailed()

  private def fetchEntityCounters(subUsers: Iterable[Email]): Future[EntityCountersData] = fetchUsedUnits(entity, subscription, subUsers).map { entityCounters =>
    val data = if (subscription.maxSubUsers > 0) EntityCountersData(entityCounters.nonShared, Some(entityCounters.shared)) else EntityCountersData(entityCounters, None)
    context.self ! FetchedData(data)
    data
  }.logFailed()

  private def fetchSale: Future[SaleData] = EntityData.fetchSale(entity, subscription).map { x =>
    val data = SaleData(x)
    context.self ! FetchedData(data)
    data
  }.logFailed()

  def onMessage(msg: Command): Behavior[Command] = msg match {
    //remove after 1 day
    case EntityData.Timeout =>
      data.get(EntityCountersData) match {
        case Some(entityCounters) => persisted(entity, entityCounters.merged.counters)
        case None => Behaviors.stopped
      }
    case msg: EntityData.PersistAndStop =>
      data.get(EntityCountersData) match {
        case Some(entityCounters) =>
          context.self ! msg
          persisted(entity, entityCounters.merged.counters)
        case None => Behaviors.stopped
      }
    case EntityData.DeleteEntity => deleted(entity)
    //change the premium state of the actor - new data arrived
    case FetchedData(x) =>
      data = data + (x.companion -> x)
      this
    case GetSuperEntity(sender) =>
      sender ! StatusReply.success(None)
      this
    case m: GetSale =>
      data.get(SaleData) match {
        case Some(sale) => m.sender ! StatusReply.success(sale.sale)
        case None => fetchSale.onComplete {
          case Success(sale) => m.sender ! StatusReply.success(sale.sale)
          case Failure(exception) => m.sender ! StatusReply.error(exception)
        }
      }
      this
    case m: GetSubUsers =>
      data.get(SubUsersData) match {
        case Some(subUsers) => m.sender ! StatusReply.success(subUsers.subUsers)
        case None =>
          (if (subscription.maxSubUsers > 0) {
            fetchSubUsers
          } else {
            Future.successful(SubUsersData(Set.empty))
          }).onComplete {
            case Success(subUsers) => m.sender ! StatusReply.success(subUsers.subUsers)
            case Failure(exception) => m.sender ! StatusReply.error(exception)
          }
      }
      this
    case m: GetEntityCounters =>
      data.get(EntityCountersData) match {
        case Some(entityCounters) => m.sender ! StatusReply.success(entityCounters.merged)
        case None =>
          (if (subscription.maxSubUsers > 0) {
            fetchSubUsers.flatMap { subusers =>
              fetchEntityCounters(subusers.subUsers)
            }
          } else {
            fetchEntityCounters(Nil)
          }).onComplete {
            case Success(entityCounters) => m.sender ! StatusReply.success(entityCounters.merged)
            case Failure(exception) => m.sender ! StatusReply.error(exception)
          }
      }
      this
    //the data accumulation is performed atomically
    case Accumulate(oldData, newData, sharedOnly, sender) =>
      data.get(EntityCountersData) match {
        //entity counters must be already fetched
        case Some(entityCounters) =>
          if (sharedOnly) {
            //request to update only shared entity counters
            entityCounters.sharedEntityCounters match {
              case Some(sharedEntityCounters) =>
                //if shared entity counters are defined (maxSubUsers > 0) go on to the atomicity checking
                if (oldData == sharedEntityCounters) {
                  //it is atomic update - send success and update the actor state with new updated shared data
                  sender ! StatusReply.success(None)
                  val updatedData = EntityCountersData(entityCounters.privateEntityCounters, Some(newData))
                  context.self ! FetchedData(updatedData)
                  //logging
                  ecd.log(entity, updatedData.merged)
                } else {
                  //update is not atomic - send shared changes back
                  sender ! StatusReply.success(Some(sharedEntityCounters))
                }
              //shared entity counters are not defined - do nothing
              case None => sender ! StatusReply.success(None)
            }
          } else {
            //request to update all entity counters
            if (oldData == entityCounters.merged) {
              //it is atomic update - send success and update the actor state with new updated data (splitted to personal/shared for subscription with more subusers)
              sender ! StatusReply.success(None)
              val data = if (subscription.maxSubUsers > 0) EntityCountersData(newData.nonShared, Some(newData.shared)) else EntityCountersData(newData, None)
              context.self ! FetchedData(data)
              //logging
              ecd.log(entity, data.merged)
            } else {
              //update is not atomic - send all changes back
              sender ! StatusReply.success(Some(entityCounters.merged))
            }
          }
        //if entity counters are not fetched - fetch them and send back changes
        case None =>
          implicit val selfActor: ActorRef[Command] = context.self
          getEntityCounters.onComplete(sender ! _.map(Option(_)).fold(StatusReply.error[Option[EntityCounters]], StatusReply.success))
      }
      this
    case _ => Behaviors.unhandled
  }

}
