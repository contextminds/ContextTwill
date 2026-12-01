package org.rknown.backend.user.actor

import org.apache.pekko.actor.NotInfluenceReceiveTimeout
import org.apache.pekko.actor.typed.scaladsl.Behaviors
import org.apache.pekko.actor.typed.{ActorRef, Behavior}
import org.rknown.backend.core.pekko.actor.ActorHub
import org.rknown.backend.core.models.{Email, Id, Permissions, User}

import scala.concurrent.duration._
import scala.concurrent.{ExecutionContext, Future}
import scala.language.postfixOps
import scala.util.{Failure, Success}

/**
  * Created by Vaclav Zeman on 7. 3. 2019.
  */
object UsersCache {

  type Key = Either[Email, Id.Name]

  object UserCache {

    sealed trait Request

    object Request {

      case class GetPermissions(sender: ActorRef[Permissions]) extends Request

      case object UpdatePermissions extends Request with NotInfluenceReceiveTimeout

      private[UserCache] case class SetNewPermissions(folders: Permissions) extends Request with NotInfluenceReceiveTimeout

      case object Close extends Request

    }

    def apply(user: User, fetchPermissions: User => Future[Permissions])(implicit ec: ExecutionContext): Behavior[Request] = {
      Behaviors.setup[Request] { context =>
        def refreshPermissions() = fetchPermissions(user)

        def initialized(permissions: Permissions): Behavior[Request] = Behaviors.receiveMessage[Request] {
          case Request.GetPermissions(sender) =>
            sender ! permissions
            Behaviors.same
          case Request.UpdatePermissions =>
            Future {
              refreshPermissions().foreach(permissions => context.self ! Request.SetNewPermissions(permissions))
            }
            Behaviors.same
          case Request.SetNewPermissions(permissions) => initialized(permissions)
          case Request.Close => Behaviors.stopped
        }

        refreshPermissions().onComplete {
          case Success(permissions) => context.self ! Request.SetNewPermissions(permissions)
          case Failure(th) =>
            th.printStackTrace()
            context.self ! Request.Close
        }

        context.setReceiveTimeout(1 hour, Request.Close)

        Behaviors.withTimers[Request] { timer =>
          Behaviors.withStash[Request](100) { stashBuffer =>
            Behaviors.receiveMessage[Request] {
              case Request.SetNewPermissions(permissions) =>
                timer.startTimerWithFixedDelay(Request.UpdatePermissions, 5 minutes)
                stashBuffer.unstashAll(initialized(permissions))
              case Request.Close =>
                Behaviors.stopped
              case x =>
                if (!stashBuffer.isFull) stashBuffer.stash(x)
                Behaviors.same
            }
          }
        }
      }
    }

  }

  def apply(builder: ActorHub.Builder[User, UserCache.Request],
            fetchPermissions: User => Future[Permissions])
           (implicit ec: ExecutionContext): ActorHub[Key, User, UserCache.Request] = {
    ActorHub.create[Key, User, UserCache.Request](
      x => (Iterator(Left(x.email)) ++ x.optId1.map(Right(_))).toList,
      _.fold(x => s"e:${x.email}", x => s"i:${x.name}"),
      builder
    )(UserCache(_, fetchPermissions))
  }

}
